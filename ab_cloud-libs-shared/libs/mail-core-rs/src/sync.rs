//! The JMAP sync engine: the store mirrors the server, every mailbox and every message.
//!
//! One `full` pass ([sync]), breadth-first by value (#2064 step 6, design B.5.4):
//!   1. delta       ONE round trip: Mailbox/changes + Mailbox/get of what it named, Email/changes + Email/get of the created
//!                  (list properties) and of the updated (`mailboxIds` and `keywords` only, merged into the stored object), by
//!                  JMAP result references; rows and both state tokens in one transaction, tokens last. No Mailbox state:
//!                  Mailbox/get of all (a local mailbox the server no longer has is removed). No Email state (first sync):
//!                  the baseline state is read in the same round trip and stored FIRST, so anything that changes while the
//!                  fill runs is caught by the next delta. `cannotCalculateChanges`: a new baseline, every mailbox re-read
//!   2. heads       every never-walked mailbox gets its newest headers (query + get, one round trip), the Inbox first and its
//!                  newest bodies right after, so a slow first fill shows a list and the mail opened first long before
//!                  any walk ends
//!   3. walks       a mailbox is walked when it was never completed, when it must be re-read, or when the server's total and
//!                  the local count differ (GAP DETECTION). A walk is Email/query (ids only, the server's order: receivedAt
//!                  newest first) paged by position; per page the ids the store lacks are fetched and committed, and the
//!                  position is stored, so an interrupted walk keeps every page and RESUMES there while the query state is
//!                  the same. At the end of a whole walk, a local member the server did not list is re-read. A delta runs
//!                  between pages when a minute passed, so new mail never waits behind a fill
//!   4. verifier    a mailbox whose counts agree and whose last check is older than `verifyAfterMs`: one Email/queryChanges
//!                  from the stored query state instead of a re-walk of every id; only a mismatch walks
//!   5. bodies      the newest `prefetchBodies` messages of each mailbox without a fetched body; then raw messages
//!
//! Mode `delta`: step 1 only (pull-to-refresh on a weak link).
//!
//! Every write batch is one transaction carrying one `seq` (store.rs), which is what the projection feed reads.

use std::collections::HashSet;
use std::time::Instant;

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::jmap::{changes_result, get_result, reference, Changes, GetResult, JResult, Jmap, JmapError, Transport};
use crate::store::{self, err, Store};

fn d_query_page() -> usize {
    500
}
fn d_get_chunk() -> usize {
    200
}
fn d_max_changes() -> usize {
    500
}
fn d_prefetch() -> usize {
    20
}
fn d_raw_max() -> i64 {
    8 * 1024 * 1024
}
fn d_prefetch_raw() -> usize {
    30
}
fn d_body_bytes() -> usize {
    256 * 1024
}
fn d_verify_after() -> i64 {
    6 * 3600 * 1000
}
fn d_mode() -> String {
    "full".into()
}
fn d_head_newest() -> usize {
    50
}
fn d_head_bodies() -> usize {
    25
}
fn d_body_chunk() -> usize {
    50
}
fn d_true() -> bool {
    true
}
fn d_delta_every() -> Option<u64> {
    Some(60_000)
}

/// #2064 step 6 (design B.5.2): what an `updated` message is re-read with. Only these two change on a JMAP Email.
pub const MUTABLE_PROPERTIES: [&str; 3] = ["id", "mailboxIds", "keywords"];

/// The properties every message is fetched with: what the store's columns need. The app adds its own list properties.
pub const BASE_PROPERTIES: [&str; 15] = [
    "id",
    "blobId",
    "threadId",
    "mailboxIds",
    "keywords",
    "size",
    "receivedAt",
    "from",
    "to",
    "cc",
    "subject",
    "preview",
    "hasAttachment",
    "replyTo",
    "bcc",
];

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncConfig {
    /// The app's local account id (rows are keyed by it).
    pub account: String,
    /// The JMAP accountId on the server.
    pub jmap_account_id: String,
    /// Extra Email properties (the app's list property set), added to [BASE_PROPERTIES].
    #[serde(default)]
    pub properties: Vec<String>,
    #[serde(default = "d_query_page")]
    pub query_page: usize,
    #[serde(default = "d_get_chunk")]
    pub get_chunk: usize,
    #[serde(default = "d_max_changes")]
    pub max_changes: usize,
    #[serde(default = "d_prefetch")]
    pub prefetch_bodies: usize,
    #[serde(default = "d_body_bytes")]
    pub max_body_bytes: usize,
    /// The newest N messages of each mailbox (except Trash and Junk) whose RAW message is downloaded and parsed, so the reader
    /// opens them offline; 0 = none. Messages larger than [raw_max_bytes] are left to the on-demand fetch.
    #[serde(default = "d_prefetch_raw")]
    pub prefetch_raw: usize,
    #[serde(default = "d_raw_max")]
    pub raw_max_bytes: i64,
    /// A mailbox whose counts agree is still re-walked (ids only) when its last walk is older than this.
    #[serde(default = "d_verify_after")]
    pub verify_after_ms: i64,
    /// Stop walking after this long (the rest continues on the next pass); None = no limit.
    #[serde(default)]
    pub budget_ms: Option<u64>,
    /// #2064 step 6: `full` (the breadth-first pass of the module doc) or `delta` (one round trip: Mailbox and Email
    /// changes, nothing else; pull-to-refresh on a weak link).
    #[serde(default = "d_mode")]
    pub mode: String,
    /// The newest N headers of every never-walked mailbox, fetched before any walk (query + get in one round trip).
    #[serde(default = "d_head_newest")]
    pub head_newest: usize,
    /// The Inbox bodies fetched right after the Inbox's newest headers, before any other mailbox (0 = none).
    #[serde(default = "d_head_bodies")]
    pub head_bodies: usize,
    /// Bodies per Email/get (the app sizes it by the measured link: 1 to 3 on a trickle).
    #[serde(default = "d_body_chunk")]
    pub body_chunk: usize,
    /// At most this many query pages per walk in one pass (the rest resumes at the stored position); None = no limit.
    #[serde(default)]
    pub walk_pages: Option<usize>,
    /// Run the Email/queryChanges verifier (false on a trickle link: no idle work).
    #[serde(default = "d_true")]
    pub verify: bool,
    /// During long walks, a delta every this many ms so new mail is never held behind a fill; None = never.
    #[serde(default = "d_delta_every")]
    pub delta_every_ms: Option<u64>,
}

impl SyncConfig {
    pub fn new(account: &str, jmap_account_id: &str) -> Self {
        SyncConfig {
            account: account.into(),
            jmap_account_id: jmap_account_id.into(),
            properties: vec![],
            query_page: d_query_page(),
            get_chunk: d_get_chunk(),
            max_changes: d_max_changes(),
            prefetch_bodies: d_prefetch(),
            max_body_bytes: d_body_bytes(),
            prefetch_raw: d_prefetch_raw(),
            raw_max_bytes: d_raw_max(),
            verify_after_ms: d_verify_after(),
            budget_ms: None,
            mode: d_mode(),
            head_newest: d_head_newest(),
            head_bodies: d_head_bodies(),
            body_chunk: d_body_chunk(),
            walk_pages: None,
            verify: true,
            delta_every_ms: d_delta_every(),
        }
    }

    pub fn all_properties(&self) -> Vec<String> {
        let mut out: Vec<String> = BASE_PROPERTIES.iter().map(|s| s.to_string()).collect();
        for p in &self.properties {
            if !out.contains(p) {
                out.push(p.clone());
            }
        }
        out
    }
}

#[derive(Debug, Default, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Walk {
    pub mailbox: String,
    pub reason: String,
    pub server_total: i64,
    pub local_before: i64,
    pub local_after: i64,
    pub missing: usize,
    pub extra: usize,
    /// Position ranges [first, last] of the server's list where the store lacked messages (the gaps that were filled).
    pub gap_ranges: Vec<(usize, usize)>,
    pub complete: bool,
    /// #2064 step 6: the position this walk resumed at (0 = from the top).
    pub resumed_from: usize,
}

#[derive(Debug, Default, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncReport {
    pub account: String,
    /// initial (no Email state yet), incremental, or resync (cannotCalculateChanges).
    pub mode: String,
    pub mailboxes: usize,
    pub mailboxes_changed: usize,
    pub mailboxes_removed: usize,
    pub email_created: usize,
    pub email_updated: usize,
    pub email_destroyed: usize,
    pub fetched: usize,
    pub removed: usize,
    pub walks: Vec<Walk>,
    pub bodies: usize,
    /// Raw messages downloaded and parsed for the reader in this pass.
    pub raw: usize,
    /// Raw downloads that failed in this pass (the first reason is in [raw_error]); a failed download never fails the sync.
    pub raw_failed: usize,
    pub raw_error: String,
    pub requests: usize,
    /// #2064 step 6: never-walked mailboxes whose newest headers were fetched first (breadth-first first fill).
    pub heads: usize,
    /// Mailboxes the Email/queryChanges verifier confirmed without a walk.
    pub verified: usize,
    /// Deltas run during the walks (new mail never waits for a fill).
    pub interleaved_deltas: usize,
    pub ms: u64,
    pub email_state: String,
    /// False when the budget ran out before every walk finished (the next pass continues).
    pub complete: bool,
    pub seq: i64,
}

struct Ctx<'a, 'b> {
    c: &'a rusqlite::Connection,
    j: &'a Jmap<'b>,
    cfg: &'a SyncConfig,
    props: Vec<String>,
    started: Instant,
    last_delta: std::cell::Cell<Instant>,
}

impl Ctx<'_, '_> {
    fn over_budget(&self) -> bool {
        self.cfg.budget_ms.map(|b| self.started.elapsed().as_millis() as u64 >= b).unwrap_or(false)
    }
    fn acct(&self) -> &str {
        &self.cfg.account
    }
}

fn jerr(e: JmapError) -> String {
    e.to_string()
}

/// Email/get [ids] in chunks and store them; notFound ids are deleted. Answers (stored, deleted).
fn fetch_and_store(x: &Ctx, ids: &[String]) -> Result<(usize, usize), String> {
    let mut stored = 0;
    let mut deleted = 0;
    for chunk in ids.chunks(x.cfg.get_chunk.max(1)) {
        let got = x.j.email_get(chunk, &x.props).map_err(jerr)?;
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let seq = store::next_seq(&tx)?;
        for v in &got.list {
            store::upsert_email(&tx, x.acct(), v, seq)?;
            stored += 1;
        }
        for id in &got.not_found {
            store::delete_email(&tx, x.acct(), id, seq)?;
            deleted += 1;
        }
        tx.commit().map_err(err)?;
    }
    Ok((stored, deleted))
}

fn sync_mailboxes(x: &Ctx, state: Option<&str>, rep: &mut SyncReport) -> Result<(), String> {
    if let Some(mut since) = state.map(str::to_string) {
        let mut ok = true;
        loop {
            match x.j.mailbox_changes(&since, 500) {
                Ok(ch) => {
                    let ids: Vec<String> = ch.created.iter().chain(ch.updated.iter()).cloned().collect();
                    let got = if ids.is_empty() { None } else { Some(x.j.mailbox_get(Some(ids.as_slice())).map_err(jerr)?) };
                    let tx = x.c.unchecked_transaction().map_err(err)?;
                    let seq = store::next_seq(&tx)?;
                    if let Some(g) = &got {
                        for v in &g.list {
                            store::upsert_mailbox(&tx, x.acct(), v)?;
                            rep.mailboxes_changed += 1;
                        }
                        for id in &g.not_found {
                            store::delete_mailbox(&tx, x.acct(), id, seq)?;
                            rep.mailboxes_removed += 1;
                        }
                    }
                    for id in &ch.destroyed {
                        store::delete_mailbox(&tx, x.acct(), id, seq)?;
                        rep.mailboxes_removed += 1;
                    }
                    store::set_mailbox_state(&tx, x.acct(), Some(ch.new_state.as_str()))?;
                    tx.commit().map_err(err)?;
                    since = ch.new_state.clone();
                    if !ch.has_more {
                        break;
                    }
                }
                Err(e) if e.is_kind("cannotCalculateChanges") => {
                    ok = false;
                    break;
                }
                Err(e) => return Err(jerr(e)),
            }
        }
        if ok {
            return Ok(());
        }
    }
    let all = x.j.mailbox_get(None).map_err(jerr)?;
    apply_mailbox_all(x, &all, rep)
}

/// Every mailbox the server listed in [all] stored, a local one it no longer lists removed, the Mailbox state stored.
fn apply_mailbox_all(x: &Ctx, all: &crate::jmap::GetResult, rep: &mut SyncReport) -> Result<(), String> {
    let tx = x.c.unchecked_transaction().map_err(err)?;
    let seq = store::next_seq(&tx)?;
    let server: HashSet<String> =
        all.list.iter().filter_map(|v| v.get("id").and_then(Value::as_str).map(str::to_string)).collect();
    for v in &all.list {
        store::upsert_mailbox(&tx, x.acct(), v)?;
        rep.mailboxes_changed += 1;
    }
    for id in store::mailbox_ids(&tx, x.acct())? {
        if !server.contains(&id) {
            store::delete_mailbox(&tx, x.acct(), &id, seq)?;
            rep.mailboxes_removed += 1;
        }
    }
    store::set_mailbox_state(&tx, x.acct(), Some(all.state.as_str()))?;
    tx.commit().map_err(err)?;
    Ok(())
}

/// #2064 step 6 (design B.5.2): the steady-state delta in ONE round trip.
///
///   Mailbox/changes, Mailbox/get #created, Mailbox/get #updated   (no Mailbox state yet: Mailbox/get of all)
///   Email/changes,   Email/get #created (list properties), Email/get #updated (mailboxIds + keywords only)
///                                                                  (no Email state yet: the baseline state, ids [])
///
/// An `updated` message is patched (its two mutable properties merged into the stored object), never re-read whole; one
/// the store lacks is fetched whole first. The rows and BOTH state tokens are written in ONE transaction, tokens last, so a
/// kill replays the same delta (idempotent upserts) and never skips a change. `maxChanges` follows the get chunk, so the
/// back-referenced Email/get never asks more than the server takes. `hasMoreChanges` loops (one round trip per round).
/// Answers the Email state the store now follows.
fn delta(x: &Ctx, rep: &mut SyncReport) -> Result<String, String> {
    x.last_delta.set(Instant::now());
    let acct = store::ensure_account(x.c, x.acct(), &x.cfg.jmap_account_id)?;
    let a = x.cfg.jmap_account_id.as_str();
    let max = x.cfg.max_changes.min(x.cfg.get_chunk.max(1)).max(1);
    let mut calls: Vec<(&str, Value)> = Vec::new();
    match acct.mailbox_state.as_deref() {
        Some(since) => {
            calls.push(("Mailbox/changes", serde_json::json!({ "accountId": a, "sinceState": since, "maxChanges": 500 })));
            calls.push(("Mailbox/get", serde_json::json!({ "accountId": a, "#ids": reference("c0", "Mailbox/changes", "/created") })));
            calls.push(("Mailbox/get", serde_json::json!({ "accountId": a, "#ids": reference("c0", "Mailbox/changes", "/updated") })));
        }
        None => calls.push(("Mailbox/get", serde_json::json!({ "accountId": a, "ids": Value::Null }))),
    }
    let e0 = calls.len();
    let tag = format!("c{e0}");
    match acct.email_state.as_deref() {
        Some(since) => {
            calls.push(("Email/changes", serde_json::json!({ "accountId": a, "sinceState": since, "maxChanges": max })));
            calls.push((
                "Email/get",
                serde_json::json!({ "accountId": a, "#ids": reference(&tag, "Email/changes", "/created"), "properties": x.props }),
            ));
            calls.push((
                "Email/get",
                serde_json::json!({ "accountId": a, "#ids": reference(&tag, "Email/changes", "/updated"), "properties": MUTABLE_PROPERTIES }),
            ));
        }
        None => calls.push(("Email/get", serde_json::json!({ "accountId": a, "ids": [], "properties": ["id"] }))),
    }
    let mut answers = x.j.call_many(&calls).map_err(jerr)?.into_iter();
    // Mailboxes.
    match acct.mailbox_state.as_deref() {
        Some(since) => {
            let ch = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Mailbox/changes answer".into())));
            let created = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Mailbox/get answer".into())));
            let updated = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Mailbox/get answer".into())));
            match (ch, created, updated) {
                (Ok(ch), Ok(c), Ok(u)) => {
                    let ch = changes_result(&ch);
                    let tx = x.c.unchecked_transaction().map_err(err)?;
                    let seq = store::next_seq(&tx)?;
                    for g in [get_result(&c), get_result(&u)] {
                        for v in &g.list {
                            store::upsert_mailbox(&tx, x.acct(), v)?;
                            rep.mailboxes_changed += 1;
                        }
                        for id in &g.not_found {
                            store::delete_mailbox(&tx, x.acct(), id, seq)?;
                            rep.mailboxes_removed += 1;
                        }
                    }
                    for id in &ch.destroyed {
                        store::delete_mailbox(&tx, x.acct(), id, seq)?;
                        rep.mailboxes_removed += 1;
                    }
                    store::set_mailbox_state(&tx, x.acct(), Some(ch.new_state.as_str()))?;
                    tx.commit().map_err(err)?;
                    if ch.has_more {
                        sync_mailboxes(x, Some(ch.new_state.as_str()), rep)?;
                    }
                }
                (Err(e), _, _) if e.is_kind("cannotCalculateChanges") => sync_mailboxes(x, None, rep)?,
                (Err(e), _, _) => return Err(jerr(e)),
                // The changes answered but a get did not: the per-call path from the same state.
                _ => sync_mailboxes(x, Some(since), rep)?,
            }
        }
        None => {
            let all = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Mailbox/get answer".into()))).map_err(jerr)?;
            apply_mailbox_all(x, &get_result(&all), rep)?;
        }
    }
    // Messages.
    let since = match acct.email_state.as_deref() {
        None => {
            rep.mode = "initial".into();
            let g = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Email/get answer".into()))).map_err(jerr)?;
            let s = get_result(&g).state;
            store::set_email_state(x.c, x.acct(), Some(s.as_str()))?;
            return Ok(s);
        }
        Some(s) => s.to_string(),
    };
    let mut since = since;
    let ch = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Email/changes answer".into())));
    let created = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Email/get answer".into())));
    let updated = answers.next().unwrap_or_else(|| Err(JmapError::Protocol("no Email/get answer".into())));
    let mut round = (ch, created, updated);
    loop {
        match round {
            (Ok(ch), Ok(c), Ok(u)) => {
                rep.mode = "incremental".into();
                let ch = changes_result(&ch);
                apply_email_round(x, &ch, &get_result(&c), &get_result(&u), rep)?;
                since = ch.new_state.clone();
                if !ch.has_more {
                    return Ok(ch.new_state);
                }
                round = email_round(x, &ch.new_state, max)?;
            }
            (Err(e), _, _) if e.is_kind("cannotCalculateChanges") => {
                rep.mode = "resync".into();
                let s = x.j.email_state().map_err(jerr)?;
                store::mark_refresh_all(x.c, x.acct(), store::now_ms())?;
                store::set_email_state(x.c, x.acct(), Some(s.as_str()))?;
                return Ok(s);
            }
            (Err(e), _, _) => return Err(jerr(e)),
            // Email/changes answered but a back-referenced get did not (a server limit): the per-call path from the same state.
            _ => {
                return match apply_email_changes(x, &since, rep) {
                    Ok(s) => {
                        rep.mode = "incremental".into();
                        Ok(s)
                    }
                    Err(e) => Err(jerr(e)),
                };
            }
        }
    }
}

type Round = (JResult<Value>, JResult<Value>, JResult<Value>);

/// The next `hasMoreChanges` round of the delta: Email/changes and its two gets, one round trip.
fn email_round(x: &Ctx, since: &str, max: usize) -> Result<Round, String> {
    let a = x.cfg.jmap_account_id.as_str();
    let calls = [
        ("Email/changes", serde_json::json!({ "accountId": a, "sinceState": since, "maxChanges": max })),
        ("Email/get", serde_json::json!({ "accountId": a, "#ids": reference("c0", "Email/changes", "/created"), "properties": x.props })),
        ("Email/get", serde_json::json!({ "accountId": a, "#ids": reference("c0", "Email/changes", "/updated"), "properties": MUTABLE_PROPERTIES })),
    ];
    let mut it = x.j.call_many(&calls).map_err(jerr)?.into_iter();
    let mut next = || it.next().unwrap_or_else(|| Err(JmapError::Protocol("missing answer".into())));
    Ok((next(), next(), next()))
}

/// One delta round written: created upserted, updated patched (a message the store lacks fetched whole FIRST, in its own
/// commit), notFound and destroyed deleted, then the Email state, in ONE transaction with the rows, LAST.
fn apply_email_round(x: &Ctx, ch: &Changes, created: &GetResult, updated: &GetResult, rep: &mut SyncReport) -> Result<(), String> {
    rep.email_created += ch.created.len();
    rep.email_updated += ch.updated.len();
    rep.email_destroyed += ch.destroyed.len();
    let mut lacking: Vec<String> = Vec::new();
    for v in &updated.list {
        if let Some(id) = v.get("id").and_then(Value::as_str) {
            if !store::has_message(x.c, x.acct(), id)? {
                lacking.push(id.to_string());
            }
        }
    }
    if !lacking.is_empty() {
        let (s, d) = fetch_and_store(x, &lacking)?;
        rep.fetched += s;
        rep.removed += d;
    }
    let tx = x.c.unchecked_transaction().map_err(err)?;
    let seq = store::next_seq(&tx)?;
    for v in &created.list {
        store::upsert_email(&tx, x.acct(), v, seq)?;
        rep.fetched += 1;
    }
    for v in &updated.list {
        let id = v.get("id").and_then(Value::as_str).unwrap_or("");
        if lacking.iter().any(|l| l == id) {
            continue;
        }
        if store::patch_email(&tx, x.acct(), v, seq)? {
            rep.fetched += 1;
        }
    }
    for id in created.not_found.iter().chain(updated.not_found.iter()).chain(ch.destroyed.iter()) {
        store::delete_email(&tx, x.acct(), id, seq)?;
        rep.removed += 1;
    }
    store::set_email_state(&tx, x.acct(), Some(ch.new_state.as_str()))?;
    tx.commit().map_err(err)
}

/// A delta between two fill steps when [SyncConfig::delta_every_ms] has passed since the last one (design B.5.4).
fn maybe_delta(x: &Ctx, rep: &mut SyncReport) -> Result<(), String> {
    if let Some(every) = x.cfg.delta_every_ms {
        if x.last_delta.get().elapsed().as_millis() as u64 >= every {
            let mode = rep.mode.clone();
            delta(x, rep)?;
            rep.mode = mode;
            rep.interleaved_deltas += 1;
        }
    }
    Ok(())
}

/// Follow Email/changes from [since]; answers the state it reached.
fn apply_email_changes(x: &Ctx, since: &str, rep: &mut SyncReport) -> JResult<String> {
    let mut state = since.to_string();
    loop {
        let ch = x.j.email_changes(&state, x.cfg.max_changes)?;
        let mut seen = HashSet::new();
        let ids: Vec<String> =
            ch.created.iter().chain(ch.updated.iter()).filter(|id| seen.insert((*id).clone())).cloned().collect();
        rep.email_created += ch.created.len();
        rep.email_updated += ch.updated.len();
        rep.email_destroyed += ch.destroyed.len();
        let (s, d) = fetch_and_store(x, &ids).map_err(JmapError::Protocol)?;
        rep.fetched += s;
        rep.removed += d;
        let wrote: Result<(), String> = (|| {
            let tx = x.c.unchecked_transaction().map_err(err)?;
            let seq = store::next_seq(&tx)?;
            for id in &ch.destroyed {
                store::delete_email(&tx, x.acct(), id, seq)?;
            }
            store::set_email_state(&tx, x.acct(), Some(ch.new_state.as_str()))?;
            tx.commit().map_err(err)
        })();
        wrote.map_err(JmapError::Protocol)?;
        rep.removed += ch.destroyed.len();
        state = ch.new_state;
        if !ch.has_more {
            return Ok(state);
        }
    }
}

/// Walk one mailbox (see the module doc). Answers None when the budget (or [SyncConfig::walk_pages]) ran out mid-walk.
///
/// #2064 step 6 (design B.5.6): resumable. After every committed page the position and the query state of the walk are
/// stored; the next walk asks that position first and goes on from there when the server's query state is the same, else
/// starts again from 0 (what is stored is kept either way). A resumed walk saw only part of the list, so its end skips the
/// "local member the server did not list" pass; the counts comparison (gap) or the verifier catches those next.
fn walk_mailbox(x: &Ctx, mb: &store::MailboxRow, reason: &str, refresh: bool, rep: &mut SyncReport) -> Result<Option<Walk>, String> {
    let acct = x.acct();
    let page = x.cfg.query_page.max(1);
    let mut w = Walk {
        mailbox: mb.id.clone(),
        reason: reason.to_string(),
        local_before: store::local_count(x.c, acct, &mb.id)?,
        ..Default::default()
    };
    let mut server_ids: Vec<String> = Vec::new();
    let mut position = 0usize;
    let mut total: Option<usize> = None;
    let mut query_state = String::new();
    let mut gap: Option<(usize, usize)> = None;
    let mut first: Option<crate::jmap::QueryResult> = None;
    if let Some((at, state)) = store::walk_position(x.c, acct, &mb.id)? {
        let q = x.j.email_query(&mb.id, at, page).map_err(jerr)?;
        if q.query_state == state {
            position = at;
            w.resumed_from = at;
            query_state = state;
            total = q.total;
            first = Some(q);
        }
    }
    let mut pages = 0usize;
    loop {
        if x.over_budget() || x.cfg.walk_pages.map(|n| pages >= n).unwrap_or(false) {
            if let Some(g) = gap.take() {
                w.gap_ranges.push(g);
            }
            return Ok(None);
        }
        if pages > 0 {
            maybe_delta(x, rep)?;
        }
        let q = match first.take() {
            Some(q) => q,
            None => x.j.email_query(&mb.id, position, page).map_err(jerr)?,
        };
        if query_state.is_empty() {
            query_state = q.query_state.clone();
            total = q.total;
        }
        if q.ids.is_empty() {
            break;
        }
        let mut missing = Vec::new();
        for (i, id) in q.ids.iter().enumerate() {
            let have = !refresh && store::has_membership(x.c, acct, &mb.id, id)?;
            if have {
                if let Some(g) = gap.take() {
                    w.gap_ranges.push(g);
                }
            } else {
                missing.push(id.clone());
                let at = position + i;
                gap = Some(match gap {
                    Some((a, _)) => (a, at),
                    None => (at, at),
                });
            }
        }
        if !missing.is_empty() {
            fetch_and_store(x, &missing)?;
            w.missing += missing.len();
        }
        position += q.ids.len();
        pages += 1;
        server_ids.extend(q.ids);
        store::set_walk_position(x.c, acct, &mb.id, Some((position, query_state.as_str())))?;
        if total.map(|t| position >= t).unwrap_or(false) {
            break;
        }
    }
    if let Some(g) = gap.take() {
        w.gap_ranges.push(g);
    }
    // Local members the server did not list: moved elsewhere, or gone. Re-read them; Email/get decides. Only a walk that
    // saw the whole list (from position 0) can tell.
    let listed: HashSet<&String> = server_ids.iter().collect();
    let extras: Vec<String> = if w.resumed_from == 0 {
        store::member_ids(x.c, acct, &mb.id)?.into_iter().filter(|id| !listed.contains(id)).collect()
    } else {
        Vec::new()
    };
    if !extras.is_empty() {
        fetch_and_store(x, &extras)?;
        // Still claimed by the store as a member after the re-read (the server's Email/get and Email/query disagree):
        // the query is the list the user sees, so the membership in THIS mailbox ends.
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let seq = store::next_seq(&tx)?;
        for id in &extras {
            if store::has_membership(&tx, acct, &mb.id, id)? {
                let now: Vec<String> = store::memberships_of(&tx, acct, id)?.into_iter().filter(|m| m != &mb.id).collect();
                store::set_membership(&tx, acct, id, &now, 0, seq)?;
            }
        }
        store::delete_orphans(&tx, acct, seq)?;
        tx.commit().map_err(err)?;
        w.extra = extras.len();
    }
    w.server_total = total.map(|t| t as i64).unwrap_or(server_ids.len() as i64);
    w.local_after = store::local_count(x.c, acct, &mb.id)?;
    w.complete = true;
    let st = store::SyncStateRow {
        query_state: Some(query_state),
        server_total: w.server_total,
        local_count: w.local_after,
        complete: true,
        gaps_found: w.missing as i64,
        refresh_pending: false,
        last_walk_ms: None,
    };
    store::put_sync_state(x.c, acct, &mb.id, &st, true, store::now_ms())?;
    store::set_walk_position(x.c, acct, &mb.id, None)?;
    Ok(Some(w))
}

/// #2064 step 6 (design B.5.3): the verifier of a mailbox whose counts agree, instead of re-walking every id. One
/// Email/queryChanges from the stored query state: nothing added or removed and the server's total equal to the local count
/// = verified (the new query state and the time stored), a few hundred bytes. Ids it names are reconciled (an added id the
/// store lacks is fetched; a removed one still held is re-read with its two mutable properties, the server decides).
/// Answers false when only a walk can tell: no stored query state, `cannotCalculateChanges` (or any method error: a server
/// without queryChanges), or a total that still differs after the reconcile.
fn verify_mailbox(x: &Ctx, mb: &store::MailboxRow, rep: &mut SyncReport) -> Result<bool, String> {
    let acct = x.acct();
    let Some(q) = store::sync_state(x.c, acct, &mb.id)?.and_then(|p| p.query_state).filter(|q| !q.is_empty()) else {
        return Ok(false);
    };
    let qc = match x.j.email_query_changes(&mb.id, &q, 500) {
        Ok(qc) => qc,
        Err(JmapError::Method { .. }) => return Ok(false),
        Err(e) => return Err(jerr(e)),
    };
    let added: HashSet<&String> = qc.added.iter().collect();
    let mut fetch: Vec<String> = Vec::new();
    for id in &qc.added {
        if !store::has_membership(x.c, acct, &mb.id, id)? {
            fetch.push(id.clone());
        }
    }
    if !fetch.is_empty() {
        let (s, d) = fetch_and_store(x, &fetch)?;
        rep.fetched += s;
        rep.removed += d;
    }
    let mut reread: Vec<String> = Vec::new();
    for id in qc.removed.iter().filter(|id| !added.contains(id)) {
        if store::has_membership(x.c, acct, &mb.id, id)? {
            reread.push(id.clone());
        }
    }
    let props: Vec<String> = MUTABLE_PROPERTIES.iter().map(|p| p.to_string()).collect();
    for chunk in reread.chunks(x.cfg.get_chunk.max(1)) {
        let got = x.j.email_get(chunk, &props).map_err(jerr)?;
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let seq = store::next_seq(&tx)?;
        for v in &got.list {
            store::patch_email(&tx, acct, v, seq)?;
        }
        for id in &got.not_found {
            store::delete_email(&tx, acct, id, seq)?;
            rep.removed += 1;
        }
        tx.commit().map_err(err)?;
    }
    let local = store::local_count(x.c, acct, &mb.id)?;
    if qc.total.map(|t| t as i64 == local).unwrap_or(false) {
        store::set_verified(x.c, acct, &mb.id, &qc.new_query_state, local, store::now_ms())?;
        rep.verified += 1;
        return Ok(true);
    }
    Ok(false)
}

/// #2064 step 6 (design B.5.4): the breadth-first first fill. Before any walk, every mailbox that was never walked gets
/// its newest [SyncConfig::head_newest] headers (query + get, one round trip), the Inbox first and its newest
/// [SyncConfig::head_bodies] bodies right after it, so on a slow link a list and the mail opened first are on the phone
/// long before the Inbox's full header walk ends. Order: the store's (Inbox, then the role folders, then the rest).
fn head_fill(x: &Ctx, boxes: &[store::MailboxRow], rep: &mut SyncReport) -> Result<(), String> {
    let n = x.cfg.head_newest.min(x.cfg.get_chunk.max(1));
    if n == 0 {
        return Ok(());
    }
    for mb in boxes {
        if x.over_budget() {
            break;
        }
        if store::sync_state(x.c, x.acct(), &mb.id)?.is_some() {
            continue;
        }
        let local = store::local_count(x.c, x.acct(), &mb.id)?;
        if mb.total_emails <= 0 || local >= (n as i64).min(mb.total_emails) {
            continue;
        }
        let (_, got) = x.j.email_head(&mb.id, n, &x.props).map_err(jerr)?;
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let seq = store::next_seq(&tx)?;
        for v in &got.list {
            store::upsert_email(&tx, x.acct(), v, seq)?;
            rep.fetched += 1;
        }
        tx.commit().map_err(err)?;
        rep.heads += 1;
        if mb.role.as_deref() == Some("inbox") && x.cfg.prefetch_bodies > 0 && x.cfg.head_bodies > 0 {
            rep.bodies += bodies_of(x, &mb.id, x.cfg.head_bodies)?;
        }
    }
    Ok(())
}

/// The newest [n] bodies of [mailbox] the store lacks, [SyncConfig::body_chunk] per Email/get, each chunk its own commit.
fn bodies_of(x: &Ctx, mailbox: &str, n: usize) -> Result<usize, String> {
    let mut got_n = 0;
    let ids = store::unfetched_newest(x.c, x.acct(), mailbox, n)?;
    for chunk in ids.chunks(x.cfg.body_chunk.clamp(1, 50).min(x.cfg.get_chunk.max(1))) {
        let got = x.j.email_get_bodies(chunk, x.cfg.max_body_bytes).map_err(jerr)?;
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let now = store::now_ms();
        for v in &got.list {
            store::put_body(&tx, x.acct(), v, now)?;
            got_n += 1;
        }
        tx.commit().map_err(err)?;
    }
    Ok(got_n)
}

fn prefetch_bodies(x: &Ctx) -> Result<usize, String> {
    if x.cfg.prefetch_bodies == 0 {
        return Ok(0);
    }
    let mut n = 0;
    for mb in store::mailboxes(x.c, x.acct())? {
        if x.over_budget() {
            break;
        }
        n += bodies_of(x, &mb.id, x.cfg.prefetch_bodies)?;
    }
    Ok(n)
}

/// The blobId of each message: from the stored Email object, else asked of the server (Email/get, blobId only).
fn blob_ids(x: &Ctx, ids: &[String]) -> Result<Vec<(String, String)>, String> {
    let mut out: Vec<(String, String)> = Vec::new();
    let mut ask: Vec<String> = Vec::new();
    for id in ids {
        match store::blob_id(x.c, x.acct(), id)? {
            Some(b) => out.push((id.clone(), b)),
            None => ask.push(id.clone()),
        }
    }
    for chunk in ask.chunks(x.cfg.get_chunk.clamp(1, 50)) {
        let props = vec!["id".to_string(), "blobId".to_string()];
        let got = x.j.email_get(chunk, &props).map_err(jerr)?;
        for v in &got.list {
            if let (Some(id), Some(b)) = (v.get("id").and_then(Value::as_str), v.get("blobId").and_then(Value::as_str)) {
                out.push((id.to_string(), b.to_string()));
            }
        }
    }
    Ok(out)
}

/// Download one message's raw bytes through the transport, parse them for the reader and store both. A message the parser
/// rejects keeps its raw bytes (the reader answers unavailable and the app falls back to its own path).
fn download_and_store(c: &rusqlite::Connection, account: &str, t: &dyn Transport, id: &str, blob: &str) -> Result<(), String> {
    let raw = t.download(blob)?;
    let parsed = crate::reader::parse(&raw).ok();
    store::put_raw(c, account, id, &raw, parsed.as_ref(), store::now_ms())
}

/// The reader prefetch: the newest `prefetch_raw` messages of each mailbox (not Trash, not Junk) that have no stored raw message
/// are downloaded and parsed, so opening them needs no network. Failures are counted, never raised; three in a row stop the pass.
fn prefetch_raw(x: &Ctx, rep: &mut SyncReport) {
    if x.cfg.prefetch_raw == 0 {
        return;
    }
    let boxes = match store::mailboxes(x.c, x.acct()) {
        Ok(b) => b,
        Err(_) => return,
    };
    let mut failures = 0;
    for mb in boxes {
        if matches!(mb.role.as_deref(), Some("trash") | Some("junk")) {
            continue;
        }
        if x.over_budget() || failures >= 3 {
            break;
        }
        let ids = match store::unraw_newest(x.c, x.acct(), &mb.id, x.cfg.prefetch_raw, x.cfg.raw_max_bytes) {
            Ok(i) => i,
            Err(_) => continue,
        };
        let pairs = match blob_ids(x, &ids) {
            Ok(p) => p,
            Err(e) => {
                failures += 1;
                rep.raw_failed += 1;
                if rep.raw_error.is_empty() {
                    rep.raw_error = e;
                }
                continue;
            }
        };
        for (id, blob) in pairs {
            if x.over_budget() || failures >= 3 {
                break;
            }
            match download_and_store(x.c, x.acct(), x.j.transport, &id, &blob) {
                Ok(()) => {
                    rep.raw += 1;
                    failures = 0;
                }
                Err(e) => {
                    failures += 1;
                    rep.raw_failed += 1;
                    if rep.raw_error.is_empty() {
                        rep.raw_error = e;
                    }
                }
            }
        }
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FetchArgs {
    pub account: String,
    pub jmap_account_id: String,
    pub ids: Vec<String>,
}

#[derive(Debug, Default, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct FetchReport {
    pub fetched: usize,
    pub failed: usize,
    pub error: String,
    pub ms: u64,
}

/// The on-demand fetch: the raw message of each of [FetchArgs::ids] downloaded, parsed and stored (a message opened before the
/// prefetch reached it).
pub fn fetch_raw(st: &Store, t: &dyn Transport, a: &FetchArgs) -> Result<FetchReport, String> {
    let started = Instant::now();
    let cfg = SyncConfig::new(&a.account, &a.jmap_account_id);
    let j = Jmap::new(t, &a.jmap_account_id);
    let x = Ctx { c: &st.conn, j: &j, cfg: &cfg, props: Vec::new(), started, last_delta: std::cell::Cell::new(started) };
    let mut rep = FetchReport::default();
    for (id, blob) in blob_ids(&x, &a.ids)? {
        match download_and_store(x.c, x.acct(), t, &id, &blob) {
            Ok(()) => rep.fetched += 1,
            Err(e) => {
                rep.failed += 1;
                if rep.error.is_empty() {
                    rep.error = e;
                }
            }
        }
    }
    rep.ms = started.elapsed().as_millis() as u64;
    Ok(rep)
}

/// One sync pass of [cfg]'s account into [st] over [t]. See the module doc.
pub fn sync(st: &Store, t: &dyn Transport, cfg: &SyncConfig) -> Result<SyncReport, String> {
    let started = Instant::now();
    let j = Jmap::new(t, &cfg.jmap_account_id);
    let x = Ctx { c: &st.conn, j: &j, cfg, props: cfg.all_properties(), started, last_delta: std::cell::Cell::new(started) };
    let mut rep = SyncReport { account: cfg.account.clone(), complete: true, ..Default::default() };
    let result = match cfg.mode.as_str() {
        "full" | "" => run(&x, &mut rep),
        "delta" => match delta(&x, &mut rep) {
            Ok(s) => {
                rep.email_state = s;
                Ok(())
            }
            Err(e) => Err(e),
        },
        other => Err(format!("unknown sync mode {other}")),
    };
    rep.requests = j.requests.get();
    rep.ms = started.elapsed().as_millis() as u64;
    rep.seq = store::current_seq(x.c).unwrap_or(0);
    match result {
        Ok(()) => {
            store::set_last_sync(x.c, &cfg.account, store::now_ms(), None)?;
            Ok(rep)
        }
        Err(e) => {
            let _ = store::set_last_sync(x.c, &cfg.account, store::now_ms(), Some(e.as_str()));
            Err(e)
        }
    }
}

/// The `full` pass, breadth-first by value (design B.5.4): the delta (tree + changes, one round trip), the newest headers
/// of every never-walked mailbox with the Inbox's newest bodies, then the walks (resumable; a delta between pages when a
/// minute passed), the verifier instead of a re-walk where the counts agree, then bodies and raw messages.
fn run(x: &Ctx, rep: &mut SyncReport) -> Result<(), String> {
    let state = delta(x, rep)?;
    let now = store::now_ms();
    let boxes = store::mailboxes(x.c, x.acct())?;
    rep.mailboxes = boxes.len();
    head_fill(x, &boxes, rep)?;
    for mb in &boxes {
        let local = store::local_count(x.c, x.acct(), &mb.id)?;
        let prev = store::sync_state(x.c, x.acct(), &mb.id)?;
        let last_checked = prev
            .as_ref()
            .and_then(|p| p.last_walk_ms)
            .max(store::verified_ms(x.c, x.acct(), &mb.id)?);
        let reason = match &prev {
            None => Some("initial"),
            Some(p) if p.refresh_pending => Some("refresh"),
            Some(p) if !p.complete => Some("resume"),
            _ if local != mb.total_emails => Some("gap"),
            Some(_) if x.cfg.verify && last_checked.map(|w| now - w >= x.cfg.verify_after_ms).unwrap_or(true) => Some("verify"),
            _ => None,
        };
        if reason == Some("verify") && verify_mailbox(x, mb, rep)? {
            continue;
        }
        match reason {
            Some(r) => match walk_mailbox(x, mb, r, prev.as_ref().map(|p| p.refresh_pending).unwrap_or(false), rep)? {
                Some(w) => rep.walks.push(w),
                None => {
                    rep.complete = false;
                    // Progress is kept (every finished page is committed, its position stored); the walk resumes next pass.
                    let mut p = prev.unwrap_or_default();
                    p.complete = false;
                    p.local_count = store::local_count(x.c, x.acct(), &mb.id)?;
                    p.server_total = mb.total_emails;
                    store::put_sync_state(x.c, x.acct(), &mb.id, &p, false, now)?;
                    // Out of time: stop. Out of pages ([SyncConfig::walk_pages]): the next mailbox gets its turn (round robin).
                    if x.over_budget() || x.cfg.walk_pages.is_none() {
                        break;
                    }
                }
            },
            None => {
                let mut p = prev.unwrap_or_default();
                p.local_count = local;
                p.server_total = mb.total_emails;
                store::put_sync_state(x.c, x.acct(), &mb.id, &p, false, now)?;
            }
        }
    }
    {
        let tx = x.c.unchecked_transaction().map_err(err)?;
        let seq = store::next_seq(&tx)?;
        rep.removed += store::delete_orphans(&tx, x.acct(), seq)?;
        tx.commit().map_err(err)?;
    }
    rep.bodies += prefetch_bodies(x)?;
    prefetch_raw(x, rep);
    // The state the store now follows (a walk does not move it; an interleaved delta does).
    rep.email_state = store::ensure_account(x.c, x.acct(), &x.cfg.jmap_account_id)?.email_state.unwrap_or(state);
    Ok(())
}
