//! The engine against the fake JMAP server (fake.rs): after every scenario the store must EQUAL the server, mailbox by
//! mailbox, in the server's order, with the server's keywords. Plus the performance budgets of #1837 (CI asserts them):
//! a list query over 10k messages < 150 ms, the sync of 1,000 headers < 5 s.

use std::cell::Cell;
use std::collections::BTreeSet;
use std::time::{Duration, Instant};

use rusqlite::params;
use serde_json::{json, Value};

use crate::fake::{FEmail, FakeJmap};
use crate::jmap::Transport;
use crate::query::{self, ChangesArgs, Group, ListArgs};
use crate::store::{self, Store};
use crate::sync::{sync, SyncConfig};

const ACC: &str = "acc1";
const BASE: i64 = 1_700_000_000_000;
const DOMAINS: [&str; 4] = ["example.org", "mail.google.com", "news.bbc.co.uk", "sede.gob.es"];

fn cfg() -> SyncConfig {
    let mut c = SyncConfig::new(ACC, "u1");
    // Small pages, so every walk and every fetch is paged many times over.
    c.query_page = 100;
    c.get_chunk = 50;
    c.prefetch_bodies = 5;
    c.properties = vec!["attachments".into(), "messageId".into()];
    c
}

/// inbox / archive / trash / a label, [n] messages; every tenth is in the Inbox AND the label (two memberships).
fn seeded(n: usize) -> FakeJmap {
    let f = FakeJmap::new();
    f.with(|s| {
        s.add_mailbox("inbox", "Inbox", Some("inbox"), 0);
        s.add_mailbox("archive", "Archive", Some("archive"), 1);
        s.add_mailbox("trash", "Trash", Some("trash"), 2);
        s.add_mailbox("lbl", "Receipts", None, 10);
        for i in 0..n {
            let id = format!("e{:05}", i);
            let boxes: Vec<&str> = match i % 10 {
                0..=5 => vec!["inbox"],
                6 | 7 => vec!["archive"],
                8 => vec!["inbox", "lbl"],
                _ => vec!["trash"],
            };
            let from = format!("user{}@{}", i % 37, DOMAINS[i % 4]);
            s.add_email(&id, &boxes, BASE + (i as i64) * 60_000, &format!("Subject {i}"), &from, &format!("t{}", i / 3), i % 3 == 0);
        }
    });
    f
}

fn kw(e: &FEmail, k: &str) -> bool {
    e.keywords.get(k).copied().unwrap_or(false)
}

/// The store equals the server: the same mailboxes, each with the same ids in the same order, the same messages with the
/// same keywords, and every mailbox's local count equal to the server's total.
fn assert_mirrors(st: &Store, f: &FakeJmap) {
    let c = &st.conn;
    let fk = f.inner.borrow();
    let local: BTreeSet<String> = store::mailbox_ids(c, ACC).unwrap().into_iter().collect();
    let server: BTreeSet<String> = fk.mailboxes.keys().cloned().collect();
    assert_eq!(local, server, "mailboxes");
    for mb in fk.mailboxes.keys() {
        assert_eq!(store::member_ids(c, ACC, mb).unwrap(), fk.query_ids(mb), "mailbox {mb}: ids or order differ");
    }
    let n: i64 = c.query_row("SELECT COUNT(*) FROM messages WHERE account = ?1", [ACC], |r| r.get(0)).unwrap();
    assert_eq!(n as usize, fk.emails.len(), "message count");
    for e in fk.emails.values() {
        let (seen, flagged): (bool, bool) = c
            .query_row("SELECT seen, flagged FROM messages WHERE account = ?1 AND id = ?2", params![ACC, e.id], |r| {
                Ok((r.get(0)?, r.get(1)?))
            })
            .unwrap_or_else(|_| panic!("{} missing from the store", e.id));
        assert_eq!(seen, kw(e, "$seen"), "{} $seen", e.id);
        assert_eq!(flagged, kw(e, "$flagged"), "{} $flagged", e.id);
    }
    let counts = query::counts(c, ACC).unwrap();
    for (id, v) in counts.as_object().unwrap() {
        assert_eq!(v["local"], v["serverTotal"], "mailbox {id} count vs server total");
    }
}

#[test]
fn initial_sync_mirrors_every_mailbox_whole_newest_first() {
    let f = seeded(1234);
    let st = Store::open(":memory:").unwrap();
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.mode, "initial");
    assert!(r.complete);
    assert_mirrors(&st, &f);
    let inbox = r.walks.iter().find(|w| w.mailbox == "inbox").expect("the inbox was walked");
    assert_eq!(inbox.local_after, inbox.server_total);
    // #2064 step 6: the newest headers of every folder came first (breadth-first head fill, one round trip per mailbox): the
    // Inbox's newest 50, plus the label's newest (also Inbox members). The walk fetched exactly what was still missing.
    assert_eq!(r.heads, 4);
    assert!(inbox.local_before >= 50, "{}", inbox.local_before);
    assert_eq!(inbox.missing as i64, inbox.server_total - inbox.local_before);
    assert_eq!(inbox.gap_ranges.first().map(|g| g.0), Some(50));
    assert_eq!(inbox.gap_ranges.last().map(|g| g.1), Some(inbox.server_total as usize - 1));
    // The label's members came with the Inbox walk (mailboxIds carries both): nothing fetched twice.
    let lbl = r.walks.iter().find(|w| w.mailbox == "lbl").unwrap();
    assert_eq!(lbl.missing, 0);
    // A second pass is incremental and moves nothing.
    let r2 = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r2.mode, "incremental");
    assert_eq!(r2.fetched, 0);
    assert!(r2.walks.is_empty(), "{:?}", r2.walks);
    assert_mirrors(&st, &f);
}

#[test]
fn new_mail_and_keyword_changes_arrive_by_email_changes() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| {
        for i in 0..5 {
            s.add_email(&format!("n{i}"), &["inbox"], BASE + 1_000_000_000 + i * 1000, "New", "x@new.org", "tn", false);
        }
        s.set_keyword("e00001", "$flagged", true);
    });
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.mode, "incremental");
    assert_eq!((r.email_created, r.email_updated), (5, 1));
    assert_eq!(r.fetched, 6);
    assert!(r.walks.is_empty(), "no gap, no walk: {:?}", r.walks);
    assert_mirrors(&st, &f);
    // The newest is first in the list.
    let l = query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: Group::None, offset: 0, limit: 3, unread_only: false })
        .unwrap();
    assert_eq!(l["rows"][0]["id"], "n4");
}

#[test]
fn deletes_and_moves_are_applied_and_fed_as_removals() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let before = store::current_seq(&st.conn).unwrap();
    f.with(|s| {
        s.destroy_email("e00000");
        s.destroy_email("e00010");
        s.destroy_email("e00009");
        s.move_email("e00002", "inbox", "archive");
        s.move_email("e00008", "lbl", "trash");
    });
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.email_destroyed, 3);
    assert_mirrors(&st, &f);
    let ch = query::changes_since(
        &st.conn,
        &ChangesArgs { account: ACC.into(), mailbox: "inbox".into(), since_seq: before, since_id: String::new(), limit: 500 },
    )
    .unwrap();
    let removed: BTreeSet<String> = ch["removed"].as_array().unwrap().iter().map(|v| v.as_str().unwrap().to_string()).collect();
    for id in ["e00000", "e00010", "e00002"] {
        assert!(removed.contains(id), "{id} not fed as removed from the inbox: {removed:?}");
    }
    let lbl = query::changes_since(
        &st.conn,
        &ChangesArgs { account: ACC.into(), mailbox: "lbl".into(), since_seq: before, since_id: String::new(), limit: 500 },
    )
    .unwrap();
    assert!(lbl["removed"].as_array().unwrap().contains(&json!("e00008")));
}

#[test]
fn a_change_the_server_never_reported_is_found_by_gap_detection() {
    let f = seeded(1000);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    // Seven messages in the MIDDLE of the inbox's history that Email/changes never mentions (the counters do move).
    f.with(|s| {
        s.silent = true;
        for i in 0..7 {
            s.add_email(&format!("g{i}"), &["inbox"], BASE + 500 * 60_000 + 7 + i, "Gap", "g@gap.org", "tg", false);
        }
        s.silent = false;
    });
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.email_created, 0, "the change log said nothing");
    let w = r.walks.iter().find(|w| w.mailbox == "inbox").expect("the inbox gap triggered a walk");
    assert_eq!(w.reason, "gap");
    assert_eq!(w.missing, 7);
    assert_eq!(w.gap_ranges.len(), 1, "{:?}", w.gap_ranges);
    assert_mirrors(&st, &f);
}

#[test]
fn rows_lost_locally_are_refetched() {
    let f = seeded(1000);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    st.conn
        .execute(
            "DELETE FROM membership WHERE account = ?1 AND mailbox_id = 'inbox' AND email_id IN
               (SELECT email_id FROM membership WHERE account = ?1 AND mailbox_id = 'inbox' ORDER BY received_ms DESC LIMIT 10 OFFSET 300)",
            [ACC],
        )
        .unwrap();
    let r = sync(&st, &f, &cfg()).unwrap();
    let w = r.walks.iter().find(|w| w.mailbox == "inbox").unwrap();
    assert_eq!((w.reason.as_str(), w.missing), ("gap", 10));
    assert_eq!(w.gap_ranges, vec![(300, 309)]);
    assert_mirrors(&st, &f);
}

#[test]
fn a_lost_history_rereads_every_mailbox() {
    let f = seeded(400);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| {
        s.silent = true;
        s.set_keyword("e00004", "$flagged", true);
        s.set_keyword("e00005", "$seen", true);
        s.silent = false;
        s.forget_history();
    });
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.mode, "resync");
    assert!(r.walks.iter().all(|w| w.reason == "refresh"), "{:?}", r.walks);
    assert_mirrors(&st, &f);
    let r2 = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r2.mode, "incremental");
    assert!(r2.walks.is_empty());
}

/// Fails every request after the first [left].
struct Flaky<'a> {
    inner: &'a FakeJmap,
    left: Cell<usize>,
}

impl Transport for Flaky<'_> {
    fn post(&self, body: &str) -> Result<String, String> {
        if self.left.get() == 0 {
            return Err("network down".into());
        }
        self.left.set(self.left.get() - 1);
        self.inner.post(body)
    }
}

#[test]
fn an_interrupted_sync_keeps_every_finished_page_and_resumes() {
    let f = seeded(1500);
    let st = Store::open(":memory:").unwrap();
    let flaky = Flaky { inner: &f, left: Cell::new(12) };
    let e = sync(&st, &flaky, &cfg()).unwrap_err();
    assert!(e.contains("network down"), "{e}");
    let kept = store::local_count(&st.conn, ACC, "inbox").unwrap();
    assert!(kept > 0, "the pages that landed are kept");
    // A second interruption NEVER blanks what is there.
    let flaky = Flaky { inner: &f, left: Cell::new(3) };
    let _ = sync(&st, &flaky, &cfg());
    assert!(store::local_count(&st.conn, ACC, "inbox").unwrap() >= kept);
    let r = sync(&st, &f, &cfg()).unwrap();
    assert!(r.complete);
    assert_mirrors(&st, &f);
}

#[test]
fn a_budget_stops_the_walks_and_the_next_pass_resumes() {
    let f = seeded(500);
    let st = Store::open(":memory:").unwrap();
    let mut c = cfg();
    c.budget_ms = Some(0);
    let r = sync(&st, &f, &c).unwrap();
    assert!(!r.complete);
    let r = sync(&st, &f, &cfg()).unwrap();
    assert!(r.complete);
    assert!(r.walks.iter().any(|w| w.reason == "resume" || w.reason == "initial"), "{:?}", r.walks);
    assert_mirrors(&st, &f);
}

#[test]
fn the_server_get_limit_is_respected() {
    let f = seeded(200);
    f.with(|s| s.max_get = 50);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    assert_mirrors(&st, &f);
    let f2 = seeded(200);
    f2.with(|s| s.max_get = 40);
    let e = sync(&Store::open(":memory:").unwrap(), &f2, &cfg()).unwrap_err();
    assert!(e.contains("requestTooLarge"), "{e}");
}

#[test]
fn a_destroyed_mailbox_leaves_the_store() {
    let f = seeded(200);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| {
        for id in s.query_ids("lbl") {
            s.move_email(&id, "lbl", "archive");
        }
        s.destroy_mailbox("lbl");
    });
    sync(&st, &f, &cfg()).unwrap();
    assert_mirrors(&st, &f);
}

#[test]
fn newest_bodies_are_prefetched_per_mailbox() {
    let f = seeded(200);
    let st = Store::open(":memory:").unwrap();
    let r = sync(&st, &f, &cfg()).unwrap();
    assert!(r.bodies >= 5, "{}", r.bodies);
    let newest = f.inner.borrow().query_ids("inbox").into_iter().take(5).collect::<Vec<_>>();
    for id in &newest {
        let b = query::body(&st.conn, ACC, id).unwrap();
        assert_eq!(b["fetched"], true, "{id}");
        assert_eq!(b["text"], format!("Body of {id}"));
        assert_eq!(b["html"], format!("<p>Body of {id}</p>"));
    }
    let older = f.inner.borrow().query_ids("inbox")[50].clone();
    assert_eq!(query::body(&st.conn, ACC, &older).unwrap()["fetched"], false);
}

#[test]
fn grouped_lists_follow_the_server_order_and_count_unread() {
    let f = seeded(600);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let fk = f.inner.borrow();
    let inbox = fk.query_ids("inbox");
    for g in [Group::Thread, Group::Sender, Group::Domain] {
        let l = query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: g, offset: 0, limit: 10_000, unread_only: false })
            .unwrap();
        let groups = l["groups"].as_array().unwrap();
        let count: i64 = groups.iter().map(|x| x["count"].as_i64().unwrap()).sum();
        assert_eq!(count as usize, inbox.len(), "{g:?}: every inbox message in exactly one group");
        let latest: Vec<i64> = groups.iter().map(|x| x["latestMs"].as_i64().unwrap()).collect();
        assert!(latest.windows(2).all(|w| w[0] >= w[1]), "{g:?}: groups in server date order");
        assert_eq!(groups[0]["latest"]["id"], json!(inbox[0]), "{g:?}: the newest message heads the first group");
        let unread: i64 = groups.iter().map(|x| x["unread"].as_i64().unwrap()).sum();
        let server_unread = inbox.iter().filter(|id| !kw(&fk.emails[*id], "$seen")).count();
        assert_eq!(unread as usize, server_unread, "{g:?}: unread");
    }
    let d = query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: Group::Domain, offset: 0, limit: 100, unread_only: false })
        .unwrap();
    let keys: BTreeSet<String> = d["groups"].as_array().unwrap().iter().map(|g| g["key"].as_str().unwrap().to_string()).collect();
    let want: BTreeSet<String> = ["example.org", "google.com", "bbc.co.uk", "gob.es"].iter().map(|s| s.to_string()).collect();
    assert_eq!(keys, want);
    let unread = query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: Group::None, offset: 0, limit: 10_000, unread_only: true })
        .unwrap();
    assert!(unread["rows"].as_array().unwrap().iter().all(|r| r["seen"] == false));
}

#[test]
fn the_projection_feed_pages_by_cursor_and_ends_at_the_store_seq() {
    let f = seeded(700);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let mut seen = BTreeSet::new();
    let (mut seq, mut id) = (0i64, String::new());
    loop {
        let ch = query::changes_since(&st.conn, &ChangesArgs { account: ACC.into(), mailbox: "inbox".into(), since_seq: seq, since_id: id.clone(), limit: 97 })
            .unwrap();
        for e in ch["emails"].as_array().unwrap() {
            assert!(seen.insert(e["id"].as_str().unwrap().to_string()), "a row fed twice");
            assert!(e.get("attachments").is_some(), "the app's list properties ride along");
        }
        seq = ch["nextSeq"].as_i64().unwrap();
        id = ch["nextId"].as_str().unwrap().to_string();
        if !ch["more"].as_bool().unwrap() {
            break;
        }
    }
    assert_eq!(seen.len(), f.inner.borrow().query_ids("inbox").len());
    assert_eq!(seq, store::current_seq(&st.conn).unwrap());
    // Nothing changed: the next round is empty.
    let ch = query::changes_since(&st.conn, &ChangesArgs { account: ACC.into(), mailbox: "inbox".into(), since_seq: seq, since_id: String::new(), limit: 97 })
        .unwrap();
    assert_eq!(ch["emails"].as_array().unwrap().len(), 0);
    assert_eq!(ch["removed"].as_array().unwrap().len(), 0);
}

#[test]
fn fts_search_finds_subject_and_sender() {
    let f = seeded(120);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let r = query::search(&st.conn, ACC, "Subject 42", 10).unwrap();
    assert!(r["rows"].as_array().unwrap().iter().any(|x| x["id"] == "e00042"), "{r}");
    let r = query::search(&st.conn, ACC, "user5 \"odd", 500).unwrap();
    assert!(r["rows"].is_array());
}

// ── performance budgets (#1837) ─────────────────────────────────────────────────────────────────────────────────────

fn ten_k_store() -> Store {
    let st = Store::open(":memory:").unwrap();
    store::ensure_account(&st.conn, ACC, "u1").unwrap();
    let tx = st.conn.unchecked_transaction().unwrap();
    let seq = store::next_seq(&tx).unwrap();
    for i in 0..10_000i64 {
        let v: Value = json!({
            "id": format!("m{i:05}"), "threadId": format!("t{}", i / 4), "mailboxIds": {"inbox": true},
            "keywords": if i % 3 == 0 { json!({"$seen": true}) } else { json!({}) },
            "receivedAt": crate::fake::iso(BASE + i * 60_000), "size": 2000,
            "from": [{"name": format!("Sender {}", i % 400), "email": format!("s{}@d{}.example.org", i % 400, i % 90)}],
            "to": [{"email": "me@example.org"}], "subject": format!("Message {i}"), "preview": "Lorem ipsum dolor sit amet",
            "hasAttachment": i % 7 == 0,
        });
        store::upsert_email(&tx, ACC, &v, seq).unwrap();
    }
    tx.commit().unwrap();
    st
}

fn budget<T>(what: &str, max: Duration, f: impl FnOnce() -> T) -> T {
    let t = Instant::now();
    let out = f();
    let took = t.elapsed();
    println!("BUDGET {what}: {} ms (max {} ms)", took.as_millis(), max.as_millis());
    assert!(took < max, "{what} took {took:?}, budget {max:?}");
    out
}

#[test]
fn budget_list_query_over_10k_messages_under_150_ms() {
    let st = ten_k_store();
    let max = Duration::from_millis(150);
    for g in [Group::None, Group::Thread, Group::Sender, Group::Domain] {
        let l = budget(&format!("list {g:?} first page of 10k"), max, || {
            query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: g, offset: 0, limit: 100, unread_only: false })
                .unwrap()
        });
        assert!(l["total"].as_i64().unwrap() > 0);
        budget(&format!("list {g:?} deep page of 10k"), max, || {
            query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: g, offset: 2000, limit: 100, unread_only: true })
                .unwrap()
        });
    }
    let l = query::list(&st.conn, &ListArgs { account: ACC.into(), mailbox: "inbox".into(), group: Group::None, offset: 0, limit: 1, unread_only: false })
        .unwrap();
    assert_eq!(l["rows"][0]["id"], "m09999");
    assert_eq!(l["total"], 10_000);
    budget("unread counts over 10k", max, || query::counts(&st.conn, ACC).unwrap());
    budget("projection feed page of 500 over 10k", max, || {
        query::changes_since(&st.conn, &ChangesArgs { account: ACC.into(), mailbox: "inbox".into(), since_seq: 0, since_id: String::new(), limit: 500 })
            .unwrap()
    });
}

#[test]
fn budget_sync_of_1000_headers_under_5_s() {
    let f = FakeJmap::new();
    f.with(|s| {
        s.add_mailbox("inbox", "Inbox", Some("inbox"), 0);
        for i in 0..1000i64 {
            s.add_email(&format!("h{i:04}"), &["inbox"], BASE + i * 1000, &format!("Header {i}"), "a@example.org", &format!("t{i}"), false);
        }
    });
    let st = Store::open(":memory:").unwrap();
    let mut c = SyncConfig::new(ACC, "u1");
    c.prefetch_bodies = 0;
    let r = budget("sync of 1,000 headers", Duration::from_secs(5), || sync(&st, &f, &c).unwrap());
    assert_eq!(store::local_count(&st.conn, ACC, "inbox").unwrap(), 1000);
    println!("sync report: {}", serde_json::to_string(&r).unwrap());
    // 1000 new headers arriving incrementally also fit.
    f.with(|s| {
        for i in 0..1000i64 {
            s.add_email(&format!("k{i:04}"), &["inbox"], BASE + 10_000_000 + i * 1000, "Later", "b@example.org", "tk", false);
        }
    });
    budget("incremental sync of 1,000 new headers", Duration::from_secs(5), || sync(&st, &f, &c).unwrap());
    assert_eq!(store::local_count(&st.conn, ACC, "inbox").unwrap(), 2000);
}

// ── phase 2: the reader (raw message prefetch, offline open, budgets) ────────────────────────────────────────────────

/// A Latin-1 message ("España" as byte 0xF1), served as the blob of every email of the fake server.
fn latin1_raw(id: &str) -> Vec<u8> {
    let mut v = format!(
        "From: Ana <ana@example.es>\r\nTo: me@example.org\r\nSubject: =?ISO-8859-1?Q?Espa=F1a?=\r\nDate: Fri, 14 Nov 2025 10:00:00 +0000\r\n\
         Message-ID: <{id}@example.es>\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=ISO-8859-1\r\nContent-Transfer-Encoding: 8bit\r\n\r\n"
    )
    .into_bytes();
    v.extend_from_slice(b"Hola desde Espa\xf1a, ma\xf1ana.\r\n");
    v
}

fn serve_raw(f: &FakeJmap) {
    f.with(|s| {
        let ids: Vec<String> = s.emails.keys().cloned().collect();
        for id in ids {
            s.raw.insert(id.clone(), latin1_raw(&id));
        }
    });
}

#[test]
fn raw_messages_are_prefetched_and_open_offline_without_replacement_characters() {
    let f = seeded(200);
    serve_raw(&f);
    let st = Store::open(":memory:").unwrap();
    let mut c = cfg();
    c.prefetch_raw = 5;
    let r = sync(&st, &f, &c).unwrap();
    assert!(r.raw >= 5 && r.raw_failed == 0, "raw={} failed={} {}", r.raw, r.raw_failed, r.raw_error);
    assert_eq!(f.inner.borrow().downloads, r.raw);
    let newest = f.inner.borrow().query_ids("inbox").into_iter().take(5).collect::<Vec<_>>();
    // No transport from here on: the store alone answers.
    for id in &newest {
        let a = query::reader(&st.conn, ACC, id).unwrap();
        assert_eq!(a["available"], true, "{id}");
        assert_eq!(a["kind"], "text");
        let frag = a["fragment"].as_str().unwrap();
        assert!(frag.contains("Hola desde España, mañana."), "{frag}");
        assert!(!frag.contains('\u{FFFD}'));
    }
    // A message beyond the prefetch is not available offline; the on-demand fetch brings it.
    let older = f.inner.borrow().query_ids("inbox")[60].clone();
    assert_eq!(query::reader(&st.conn, ACC, &older).unwrap()["available"], false);
    let rep = crate::sync::fetch_raw(&st, &f, &crate::sync::FetchArgs { account: ACC.into(), jmap_account_id: "u1".into(), ids: vec![older.clone()] }).unwrap();
    assert_eq!((rep.fetched, rep.failed), (1, 0), "{}", rep.error);
    assert_eq!(query::reader(&st.conn, ACC, &older).unwrap()["available"], true);
    // A second pass downloads nothing again.
    let before = f.inner.borrow().downloads;
    sync(&st, &f, &c).unwrap();
    assert_eq!(f.inner.borrow().downloads, before);
    // A deleted message takes its raw bytes and its document with it.
    f.with(|s| s.destroy_email(&newest[0]));
    sync(&st, &f, &c).unwrap();
    assert_eq!(query::reader(&st.conn, ACC, &newest[0]).unwrap()["available"], false);
    assert!(!store::has_raw(&st.conn, ACC, &newest[0]).unwrap());
}

#[test]
fn a_failing_download_never_fails_the_sync() {
    let f = seeded(100);
    // No raw messages served: every download errs.
    let st = Store::open(":memory:").unwrap();
    let r = sync(&st, &f, &cfg()).unwrap();
    assert_eq!(r.raw, 0);
    assert!(r.raw_failed > 0 && !r.raw_error.is_empty());
    assert_mirrors(&st, &f);
}

#[test]
fn an_old_reader_version_is_re_parsed_from_the_stored_raw_message() {
    let st = Store::open(":memory:").unwrap();
    let raw = latin1_raw("x1");
    store::put_raw(&st.conn, ACC, "x1", &raw, None, 1).unwrap();
    let a = query::reader(&st.conn, ACC, "x1").unwrap();
    assert_eq!((a["available"].clone(), a["reparsed"].clone()), (json!(true), json!(true)));
    // #2078 the read never writes: it answers a re-parse every time until the writer-class write-back stores the document.
    assert_eq!(query::reader(&st.conn, ACC, "x1").unwrap()["reparsed"], true);
    assert_eq!(query::store_reader(&st.conn, ACC, "x1").unwrap()["stored"], true);
    assert_eq!(query::reader(&st.conn, ACC, "x1").unwrap()["reparsed"], false);
    st.conn.execute("UPDATE reader_docs SET version = 0", []).unwrap();
    assert_eq!(query::reader(&st.conn, ACC, "x1").unwrap()["reparsed"], true);
}

fn big_marketing_raw() -> Vec<u8> {
    let row = r##"<tr><td style="font-family:Arial,sans-serif;font-size:14px;padding:8px 12px;color:#333333;background-color:#f4f4f4" width="300" align="left">Espa&ntilde;a &mdash; oferta <a href="https://shop.example.com/p?id=1&amp;utm_source=mail" style="color:#1a73e8;text-decoration:none">ver m&aacute;s</a></td><td width="300" bgcolor="#ffffff" style="padding:8px"><img src="https://img.example.com/p.jpg" width="280" height="120" alt="p" style="display:block"></td></tr>"##;
    let html = format!("<html><head><style>p{{color:red}}</style></head><body><table width=\"600\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\">{}</table></body></html>", row.repeat(300));
    let mut v = b"From: News <news@example.com>\r\nTo: me@example.org\r\nSubject: Offers\r\nMIME-Version: 1.0\r\nContent-Type: text/html; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\n\r\n".to_vec();
    v.extend_from_slice(html.as_bytes());
    v
}

#[test]
fn budget_message_open_from_the_store_under_100_ms() {
    let st = Store::open(":memory:").unwrap();
    let raw = big_marketing_raw();
    println!("fixture: {} KB of raw message", raw.len() / 1024);
    assert!(raw.len() > 100 * 1024);
    let parsed = budget("parse + sanitise of a 100 KB marketing email (prefetch-time cost)", Duration::from_millis(1500), || crate::reader::parse(&raw).unwrap());
    assert!(parsed.remote_images && parsed.fragment.contains("España — oferta"));
    store::put_raw(&st.conn, ACC, "m1", &raw, Some(&parsed), 1).unwrap();
    let opts = crate::reader::Opts { top: "10vh".into(), bottom: "8vh".into(), images: true, ..Default::default() };
    let max = Duration::from_millis(100);
    let doc = budget("open: reader document from the store (read + wrap)", max, || {
        let a = query::reader(&st.conn, ACC, "m1").unwrap();
        assert_eq!(a["available"], true);
        crate::reader::wrap(a["kind"].as_str().unwrap(), a["fragment"].as_str().unwrap(), &opts)
    });
    assert!(doc.contains("font:14px/1.5 Roboto") && doc.contains("España — oferta"));
    // The same through the JNI query boundary (JSON in, JSON out).
    budget("open through the JNI query boundary", max, || {
        let a = crate::jni_api::guard(|| crate::jni_api::do_query(":memory:", r#"{"op":"wrap","kind":"html","fragment":"<p>x</p>","top":"10vh"}"#));
        assert!(a.starts_with("OK\n{\"doc\":\"<!DOCTYPE html>"), "{a}");
    });
    // A message whose document must be re-parsed from the raw bytes (older version) is bounded too.
    st.conn.execute("DELETE FROM reader_docs", []).unwrap();
    budget("open with a re-parse of a 100 KB message", Duration::from_millis(1500), || query::reader(&st.conn, ACC, "m1").unwrap());
}

// ── #1837 phase 3: every mailbox projected, one filing per message ──────────────────────────────────────────────────────

fn mb(id: &str, role: Option<&str>) -> (String, Option<String>) {
    (id.to_string(), role.map(str::to_string))
}

#[test]
fn the_filing_rule_is_a_pure_function_of_the_memberships() {
    // Trash and Junk beat everything, then Drafts, Inbox, Sent, a label, then the view-only roles.
    assert_eq!(query::pick_primary(&[mb("inbox", Some("inbox")), mb("lbl", None)]), Some("inbox".into()));
    assert_eq!(query::pick_primary(&[mb("lbl", None), mb("inbox", Some("inbox"))]), Some("inbox".into()), "order of the members is irrelevant");
    assert_eq!(query::pick_primary(&[mb("inbox", Some("inbox")), mb("trash", Some("trash"))]), Some("trash".into()));
    assert_eq!(query::pick_primary(&[mb("lbl", None), mb("archive", Some("archive"))]), Some("lbl".into()));
    assert_eq!(query::pick_primary(&[mb("b", None), mb("a", None)]), Some("a".into()), "a tie takes the smaller id");
    assert_eq!(query::pick_primary(&[mb("sent", Some("sent")), mb("inbox", Some("inbox"))]), Some("inbox".into()));
    assert_eq!(query::pick_primary(&[]), None);
}

#[test]
fn a_message_in_the_inbox_and_a_label_is_filed_once_and_a_move_refiles_it() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let c = &st.conn;
    // e00008 is in the Inbox AND the label: filed under the Inbox, from either mailbox's feed.
    assert_eq!(query::primary_mailbox(c, ACC, "e00008").unwrap(), Some("inbox".into()));
    let feed = |m: &str, since: i64| {
        query::changes_since(c, &ChangesArgs { account: ACC.into(), mailbox: m.into(), since_seq: since, since_id: String::new(), limit: 500 }).unwrap()
    };
    assert_eq!(feed("lbl", 0)["primary"]["e00008"], "inbox");
    // #1837: the app's window sync asks the same filing for the messages it fetched ("primaries" op = primary_of).
    let asked = query::primary_of(c, ACC, &["e00008", "nope"]).unwrap();
    assert_eq!(asked.get("e00008").map(String::as_str), Some("inbox"));
    assert!(!asked.contains_key("nope"), "a message the store does not know is left to the app's own rule");
    assert_eq!(feed("inbox", 0)["primary"]["e00008"], "inbox");
    // Per mailbox, the ids filed there: the label holds only what is filed nowhere else, and the filings partition the store.
    let lbl = query::member_ids(c, ACC, "lbl").unwrap();
    assert_eq!(lbl["ids"].as_array().unwrap().len(), 30);
    assert_eq!(lbl["primaryIds"].as_array().unwrap().len(), 0);
    let counts = query::counts(c, ACC).unwrap();
    let filed: i64 = counts.as_object().unwrap().values().map(|v| v["primaryLocal"].as_i64().unwrap()).sum();
    assert_eq!(filed as usize, f.inner.borrow().emails.len(), "every message is filed under exactly one mailbox");
    assert_eq!(counts["lbl"]["primaryLocal"], 0);
    assert_eq!(counts["inbox"]["local"].as_i64().unwrap() - counts["inbox"]["primaryLocal"].as_i64().unwrap(), 0);

    // Out of the Inbox into Trash while the label stays: the Inbox feed removes it, `moved` re-files it (Trash wins the label).
    let before = store::current_seq(c).unwrap();
    f.with(|s| s.move_email("e00008", "inbox", "trash"));
    sync(&st, &f, &cfg()).unwrap();
    let inbox = feed("inbox", before);
    assert!(inbox["removed"].as_array().unwrap().contains(&json!("e00008")));
    let moved = inbox["moved"].as_array().unwrap();
    assert_eq!(moved.len(), 1);
    assert_eq!(moved[0]["id"], "e00008");
    assert_eq!(inbox["primary"]["e00008"], "trash");
    // A message that left the server is removed and NOT moved.
    f.with(|s| s.destroy_email("e00001"));
    let before = store::current_seq(c).unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let gone = feed("inbox", before);
    assert!(gone["removed"].as_array().unwrap().contains(&json!("e00001")));
    assert!(gone["moved"].as_array().unwrap().iter().all(|m| m["id"] != "e00001"));
    assert!(gone["primary"].get("e00001").is_none());
}

// ── #2064 step 5: the core's migration ladder (T22) and its content for the app's ledger (T19) ──────────────────────────

fn tmp_db(name: &str) -> String {
    let dir = std::env::temp_dir().join(format!("mail-core-2064-{}-{}", name, std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    dir.join("mail.db").to_string_lossy().into_owned()
}

/// T22: a v1 file (the schema before the ladder, `user_version` 1, a sync_state row) opens as v2 with the new columns
/// and its data. Planted defect that turns it red: the version written before the step.
#[test]
fn a_v1_store_opens_as_v2_with_its_data_and_the_new_columns() {
    let path = tmp_db("v1");
    {
        let c = rusqlite::Connection::open(&path).unwrap();
        c.execute_batch(
            "CREATE TABLE sync_state(account TEXT NOT NULL, mailbox_id TEXT NOT NULL, query_state TEXT, server_total INTEGER, \
             local_count INTEGER, complete INTEGER NOT NULL DEFAULT 0, gaps_found INTEGER NOT NULL DEFAULT 0, \
             refresh_pending INTEGER NOT NULL DEFAULT 0, last_walk_ms INTEGER, last_sync_ms INTEGER, PRIMARY KEY(account, mailbox_id)); \
             INSERT INTO sync_state(account, mailbox_id, query_state, complete) VALUES ('a', 'inbox', 'q7', 1); \
             PRAGMA user_version=1;",
        )
        .unwrap();
    }
    let st = Store::open(&path).unwrap();
    let v: i64 = st.conn.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, store::SCHEMA_VERSION);
    assert_eq!(v, 3);
    let (q, walk): (String, Option<i64>) = st
        .conn
        .query_row("SELECT query_state, walk_position FROM sync_state WHERE account = 'a'", [], |r| Ok((r.get(0)?, r.get(1)?)))
        .unwrap();
    assert_eq!(q, "q7");
    assert_eq!(walk, None);
    st.conn.execute("UPDATE sync_state SET walk_query_state = 'q7', verified_ms = 5 WHERE account = 'a'", []).unwrap();
    drop(st);
    // Opening again is a no-op (no duplicate column), the data stays.
    let st = Store::open(&path).unwrap();
    let vq: String = st.conn.query_row("SELECT walk_query_state FROM sync_state", [], |r| r.get(0)).unwrap();
    assert_eq!(vq, "q7");
}

#[test]
fn a_failed_step_leaves_the_version_where_it_was() {
    let c = rusqlite::Connection::open_in_memory().unwrap();
    c.execute_batch("CREATE TABLE t(a INTEGER); PRAGMA user_version=1;").unwrap();
    let steps: &[(i64, &[&str])] = &[(2, &["ALTER TABLE t ADD COLUMN b INTEGER", "ALTER TABLE missing ADD COLUMN x INTEGER"])];
    assert!(store::migrate(&c, 1, steps).is_err());
    let v: i64 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, 1, "the version moved past a step that did not commit");
    let cols: i64 = c.query_row("SELECT COUNT(*) FROM pragma_table_info('t') WHERE name = 'b'", [], |r| r.get(0)).unwrap();
    assert_eq!(cols, 0, "half a step committed");
}

/// T19: the core's content is reported per message in real bytes, and an eviction removes it and shrinks the file.
#[test]
fn content_rows_count_real_bytes_and_eviction_shrinks_the_store() {
    let path = tmp_db("content");
    let st = Store::open(&path).unwrap();
    let auto: i64 = st.conn.query_row("PRAGMA auto_vacuum", [], |r| r.get(0)).unwrap();
    assert_eq!(auto, 2, "a new store takes incremental auto-vacuum");
    for i in 0..6 {
        let id = format!("m{i}");
        st.conn
            .execute(
                "INSERT INTO messages(account, id, received_ms, json, seq) VALUES ('a', ?1, ?2, '{}', ?2)",
                params![id, 1_000 + i as i64],
            )
            .unwrap();
        st.conn
            .execute(
                "INSERT INTO raw_messages(account, email_id, raw, size, fetched_at) VALUES ('a', ?1, ?2, ?3, 1)",
                params![id, vec![7u8; 400_000], 400_000],
            )
            .unwrap();
        st.conn
            .execute("INSERT INTO bodies(account, email_id, text_body, fetched) VALUES ('a', ?1, ?2, 1)", params![id, "é".repeat(1000)])
            .unwrap();
    }
    let rows = store::content_rows(&st.conn, "a").unwrap();
    let rows = rows["rows"].as_array().unwrap();
    assert_eq!(rows.len(), 6);
    let m0 = rows.iter().find(|r| r["id"] == "m0").unwrap();
    assert_eq!(m0["raw"], 400_000);
    assert_eq!(m0["body"], 2000, "UTF-8 bytes, not characters");
    assert_eq!(m0["receivedMs"], 1000);
    st.conn.execute_batch("PRAGMA wal_checkpoint(TRUNCATE);").unwrap();
    let before: i64 = st.conn.query_row("PRAGMA page_count", [], |r| r.get(0)).unwrap();
    let items: Vec<(String, Vec<String>)> = (0..5).map(|i| (format!("m{i}"), vec!["CORE_RAW".to_string(), "CORE_BODY".to_string()])).collect();
    let out = store::evict_content(&st.conn, "a", &items).unwrap();
    assert_eq!(out["deleted"], 10);
    let after: i64 = st.conn.query_row("PRAGMA page_count", [], |r| r.get(0)).unwrap();
    assert!(after < before / 2, "the freed pages went back: {before} -> {after}");
    let left = store::content_rows(&st.conn, "a").unwrap();
    assert_eq!(left["rows"].as_array().unwrap().len(), 1);
    let headers: i64 = st.conn.query_row("SELECT COUNT(*) FROM messages", [], |r| r.get(0)).unwrap();
    assert_eq!(headers, 6, "headers are never evicted");
}

// ── #2064 step 6: one-round-trip delta, breadth-first first fill, resumable walks, the queryChanges verifier ───────────────
// Each test names the planted defect (test/mutations-2064.json) that must turn it red.

fn posts(f: &FakeJmap) -> usize {
    f.inner.borrow().posts
}

fn calls_since(f: &FakeJmap, from: usize) -> Vec<(String, Value)> {
    f.inner.borrow().calls[from..].to_vec()
}

/// T10 (design B.5.2). Mutation `delta-updated-whole`: the updated ids are re-read with every list property.
#[test]
fn t2064_delta_is_one_round_trip_and_updated_asks_two_properties() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| {
        for i in 0..5 {
            s.add_email(&format!("d{i}"), &["inbox"], BASE + 2_000_000_000 + i * 1000, "Delta", "x@new.org", "td", false);
        }
        s.set_keyword("e00001", "$flagged", true);
        s.move_email("e00002", "inbox", "archive");
    });
    let before_posts = posts(&f);
    let before_calls = f.inner.borrow().calls.len();
    let mut c = cfg();
    c.mode = "delta".into();
    let r = sync(&st, &f, &c).unwrap();
    assert_eq!(posts(&f) - before_posts, 1, "a delta is exactly one HTTP request");
    assert_eq!(r.requests, 1);
    let calls = calls_since(&f, before_calls);
    let names: Vec<&str> = calls.iter().map(|(m, _)| m.as_str()).collect();
    assert_eq!(names, ["Mailbox/changes", "Mailbox/get", "Mailbox/get", "Email/changes", "Email/get", "Email/get"]);
    let updated_props = calls[5].1["properties"].as_array().unwrap().iter().map(|p| p.as_str().unwrap().to_string()).collect::<BTreeSet<_>>();
    assert_eq!(updated_props, ["id", "keywords", "mailboxIds"].iter().map(|s| s.to_string()).collect::<BTreeSet<_>>());
    assert_eq!(calls[5].1["ids"], json!(["e00001", "e00002"]), "the updated ids came by reference");
    assert_eq!(calls[4].1["ids"].as_array().unwrap().len(), 5, "the created ids came by reference");
    // The patch merged the two properties: every other stored field is kept.
    let (subject, flagged): (String, bool) = st
        .conn
        .query_row("SELECT subject, flagged FROM messages WHERE account = ?1 AND id = 'e00001'", [ACC], |r| Ok((r.get(0)?, r.get(1)?)))
        .unwrap();
    assert_eq!((subject.as_str(), flagged), ("Subject 1", true));
    let json: String = st.conn.query_row("SELECT json FROM messages WHERE account = ?1 AND id = 'e00001'", [ACC], |r| r.get(0)).unwrap();
    assert!(json.contains("\"preview\""), "the stored object keeps its other properties: {json}");
    assert_mirrors(&st, &f);
}

/// Corrupts the first created message of the next Email/get-by-reference answer (no id), once: the delta's write fails.
struct BreakOnce<'a> {
    inner: &'a FakeJmap,
    armed: Cell<bool>,
}

impl Transport for BreakOnce<'_> {
    fn post(&self, body: &str) -> Result<String, String> {
        let out = self.inner.post(body)?;
        if !self.armed.get() || !body.contains("Email/changes") {
            return Ok(out);
        }
        self.armed.set(false);
        let mut v: Value = serde_json::from_str(&out).unwrap();
        for r in v["methodResponses"].as_array_mut().unwrap() {
            if r[0] == "Email/get" {
                if let Some(first) = r[1]["list"].as_array_mut().and_then(|l| l.first_mut()) {
                    first.as_object_mut().unwrap().remove("id");
                    break;
                }
            }
        }
        Ok(v.to_string())
    }
}

/// T10 (design B.5.2). Mutation `delta-token-first`: the Email state is committed before the rows, so a failed write
/// loses the change for good.
#[test]
fn t2064_delta_writes_the_state_token_with_the_rows_so_a_failed_write_replays() {
    let f = seeded(200);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let before = store::ensure_account(&st.conn, ACC, "u1").unwrap().email_state;
    f.with(|s| s.add_email("late", &["inbox"], BASE + 3_000_000_000, "Late", "x@new.org", "tl", false));
    let broken = BreakOnce { inner: &f, armed: Cell::new(true) };
    let mut c = cfg();
    c.mode = "delta".into();
    assert!(sync(&st, &broken, &c).is_err(), "the write of the broken answer fails");
    assert_eq!(store::ensure_account(&st.conn, ACC, "u1").unwrap().email_state, before, "the token did not move");
    sync(&st, &f, &c).unwrap();
    assert!(store::has_message(&st.conn, ACC, "late").unwrap(), "the replayed delta brought the change");
    assert_mirrors(&st, &f);
}

/// T12 (design B.5.4). Mutations `fill-depth-first` (no head fill) and `fill-bodies-after-headers` (no Inbox bodies in the
/// head fill): after six round trips on a fresh account the folder tree, the newest Inbox headers AND their bodies and the
/// newest headers of every other folder are on the phone, while the Inbox walk is still far from its end.
#[test]
fn t2064_first_fill_is_breadth_first_inbox_bodies_before_the_header_walk() {
    let f = seeded(3000);
    let st = Store::open(":memory:").unwrap();
    // 1 delta (tree + baseline), 1 Inbox head, 1 Inbox bodies, 3 heads (archive, trash, label): then the link drops.
    let flaky = Flaky { inner: &f, left: Cell::new(6) };
    let _ = sync(&st, &flaky, &cfg());
    assert_eq!(store::mailbox_ids(&st.conn, ACC).unwrap().len(), 4, "the folder tree is first");
    let inbox = f.inner.borrow().query_ids("inbox");
    let held = store::local_count(&st.conn, ACC, "inbox").unwrap();
    assert!((50..=100).contains(&held), "the newest Inbox headers (and the label's newest, also Inbox members) only: {held}");
    for id in inbox.iter().take(25) {
        assert_eq!(query::body(&st.conn, ACC, id).unwrap()["fetched"], true, "Inbox body {id} stored before the header walk");
    }
    for mb in ["archive", "trash", "lbl"] {
        assert!(store::local_count(&st.conn, ACC, mb).unwrap() > 0, "{mb} opens non-empty");
    }
    assert!(store::local_count(&st.conn, ACC, "inbox").unwrap() < inbox.len() as i64 / 2, "the Inbox walk has not ended");
    let r = sync(&st, &f, &cfg()).unwrap();
    assert!(r.complete);
    assert_mirrors(&st, &f);
}

/// T16 (design B.5.6). Mutation `walk-resume-ignores-query-state`: a stopped walk resumes at its stored position even when
/// the server's list changed (it must start again from 0). Mutation `walk-never-resumes`: it always starts from 0.
#[test]
fn t2064_walk_resumes_at_its_position_while_the_query_state_holds() {
    for changed in [false, true] {
        let f = seeded(1000);
        let st = Store::open(":memory:").unwrap();
        let mut c = cfg();
        c.head_newest = 0;
        c.walk_pages = Some(2);
        let r = sync(&st, &f, &c).unwrap();
        assert!(!r.complete);
        assert_eq!(store::walk_position(&st.conn, ACC, "inbox").unwrap().map(|p| p.0), Some(200));
        if changed {
            f.with(|s| s.add_email("moved-the-list", &["archive"], BASE - 1, "Old", "x@new.org", "tm", true));
        }
        c.walk_pages = None;
        let r = sync(&st, &f, &c).unwrap();
        let w = r.walks.iter().find(|w| w.mailbox == "inbox").expect("the inbox walk ended");
        assert_eq!(w.resumed_from, if changed { 0 } else { 200 }, "changed={changed}");
        assert_eq!(store::walk_position(&st.conn, ACC, "inbox").unwrap(), None, "an ended walk clears its position");
        assert_mirrors(&st, &f);
    }
}

/// T11 (design B.5.3). Mutation `verify-always-walks`: the verifier is skipped and every mailbox is re-walked.
#[test]
fn t2064_verifier_costs_one_small_request_per_mailbox_when_nothing_changed() {
    let f = seeded(500);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let mut c = cfg();
    c.verify_after_ms = 0;
    let before = f.inner.borrow().calls.len();
    let p0 = posts(&f);
    let r = sync(&st, &f, &c).unwrap();
    assert!(r.walks.is_empty(), "nothing changed, nothing walked: {:?}", r.walks);
    assert_eq!(r.verified, 4);
    assert_eq!(posts(&f) - p0, 1 + 4, "one delta, one queryChanges per mailbox");
    assert!(!calls_since(&f, before).iter().any(|(m, _)| m == "Email/query"), "no id was re-walked");
    assert_mirrors(&st, &f);
}

/// T11. A silent swap keeps both counts equal; the verifier finds it by queryChanges and reconciles it without a walk.
#[test]
fn t2064_verifier_reconciles_what_queryChanges_names() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| {
        s.silent = true;
        s.move_email("e00001", "inbox", "archive");
        s.move_email("e00006", "archive", "inbox");
    });
    let mut c = cfg();
    c.verify_after_ms = 0;
    let r = sync(&st, &f, &c).unwrap();
    assert!(r.walks.is_empty(), "{:?}", r.walks);
    assert!(r.verified >= 2, "{}", r.verified);
    assert_mirrors(&st, &f);
}

/// T11. A server without query history (`cannotCalculateChanges`): the verifier falls back to a walk of that mailbox.
#[test]
fn t2064_verifier_walks_when_the_server_cannot_calculate_changes() {
    let f = seeded(300);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    f.with(|s| s.no_query_changes = true);
    let mut c = cfg();
    c.verify_after_ms = 0;
    let r = sync(&st, &f, &c).unwrap();
    assert_eq!(r.verified, 0);
    assert_eq!(r.walks.iter().filter(|w| w.reason == "verify").count(), 4, "{:?}", r.walks);
    assert_mirrors(&st, &f);
    // A trickle link runs no verifier at all.
    c.verify = false;
    let r = sync(&st, &f, &c).unwrap();
    assert!(r.walks.is_empty() && r.verified == 0);
}

/// #2077 the Sync monitor's per-folder body counts: only messages with a downloaded body count, per mailbox.
#[test]
fn t2077_body_counts_count_downloaded_bodies_per_mailbox() {
    let f = seeded(200);
    let st = Store::open(":memory:").unwrap();
    sync(&st, &f, &cfg()).unwrap();
    let bc = query::body_counts(&st.conn, ACC).unwrap();
    let total: i64 = bc.as_object().unwrap().values().map(|v| v.as_i64().unwrap()).sum();
    assert!(total > 0, "the prefetch stored bodies: {bc}");
    st.conn.execute("DELETE FROM bodies", []).unwrap();
    st.conn.execute("DELETE FROM raw_messages", []).unwrap();
    st.conn.execute("DELETE FROM reader_docs", []).unwrap();
    let none = query::body_counts(&st.conn, ACC).unwrap();
    assert!(none.as_object().unwrap().is_empty(), "no body, no count: {none}");
}

// ── #2078: the open path never waits for bulk work, never writes; the cheap change reads ───────────────────────────────────

use crate::jni_api::{self, Conn};

fn feed_rows(st: &Store, mailbox: &str, since_seq: i64, since_id: &str, sql: &str) -> Vec<(i64, String)> {
    let a = ChangesArgs { account: ACC.into(), mailbox: mailbox.into(), since_seq, since_id: since_id.into(), limit: 500 };
    query::changes_rows(&st.conn, &a, sql).unwrap().into_iter().map(|(s, id, _)| (s, id)).collect()
}

/// A store with history: many batches (distinct seqs), moves, deletes and keyword flips, two syncs apart.
fn store_with_history() -> (Store, FakeJmap, Vec<i64>) {
    let f = seeded(240);
    let st = Store::open(":memory:").unwrap();
    let mut seqs = vec![0];
    sync(&st, &f, &cfg()).unwrap();
    seqs.push(store::current_seq(&st.conn).unwrap());
    for round in 0..4 {
        f.with(|s| {
            for i in 0..3 {
                s.add_email(&format!("h{round}-{i}"), &["inbox"], BASE + 2_000_000_000 + (round * 10 + i) * 1000, "New", "x@new.org", "th", false);
            }
            s.set_keyword(&format!("e{:05}", 20 + round), "$flagged", true);
            s.move_email(&format!("e{:05}", 30 + round * 10), "inbox", "archive");
            s.destroy_email(&format!("e{:05}", 31 + round * 10));
            // A mailbox whose ONLY change is a removal (the trash): dirty through its tombstone alone.
            if round == 2 {
                s.destroy_email("e00099");
            }
        });
        sync(&st, &f, &cfg()).unwrap();
        seqs.push(store::current_seq(&st.conn).unwrap());
    }
    (st, f, seqs)
}

/// T2078-5: the cursor feed is driven by `messages_seq` (no temp B-tree) and answers the same rows as the membership-driven
/// statement, for every mailbox and every cursor (the store's own seqs and a stride of ids). Planted defect: the old SQL restored.
#[test]
fn changes_since_uses_seq_index() {
    let (st, _f, seqs) = store_with_history();
    let plan: Vec<String> = {
        let mut p = st.conn.prepare(&format!("EXPLAIN QUERY PLAN {}", query::changes_sql_for(5))).unwrap();
        p.query_map(rusqlite::params![ACC, "inbox", 5i64, "", 500i64], |r| r.get::<_, String>(3)).unwrap().map(Result::unwrap).collect()
    };
    let text = plan.join(" | ");
    assert!(text.contains("messages_seq"), "the cursor feed must search messages_seq: {text}");
    assert!(!text.contains("TEMP B-TREE"), "no temp B-tree: {text}");
    // The function itself takes the seq statement from a cursor (the old one only for the first feed).
    assert_eq!(query::changes_sql_for(0), query::CHANGES_SQL_MEMBERSHIP);
    assert_eq!(query::changes_sql_for(5), query::CHANGES_SQL_SEQ);
    let mut lcg = 12345u64;
    for mb in ["inbox", "archive", "trash", "lbl"] {
        for &sq in &seqs {
            for _ in 0..3 {
                lcg = lcg.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
                let id = if sq == 0 || (lcg >> 33) % 3 == 0 { String::new() } else { format!("e{:05}", (lcg >> 40) % 240) };
                let old = feed_rows(&st, mb, sq, &id, query::CHANGES_SQL_MEMBERSHIP);
                let new = feed_rows(&st, mb, sq, &id, query::CHANGES_SQL_SEQ);
                assert_eq!(old, new, "{mb} since ({sq}, {id:?})");
            }
        }
    }
    // changes_since uses the seq statement from a cursor and still ends at the store seq.
    let a = ChangesArgs { account: ACC.into(), mailbox: "inbox".into(), since_seq: seqs[1], since_id: String::new(), limit: 500 };
    let ch = query::changes_since(&st.conn, &a).unwrap();
    assert_eq!(ch["emails"].as_array().unwrap().len(), feed_rows(&st, "inbox", seqs[1], "", query::CHANGES_SQL_SEQ).len());
    assert_eq!(ch["nextSeq"], store::current_seq(&st.conn).unwrap());
}

/// T2078-6: a mailbox is dirty from a cursor exactly when [query::changes_since] has rows or removals for it. Planted defect: the
/// tombstone arm dropped from the dirty query.
#[test]
fn dirty_mailboxes_matches_changes() {
    let (st, _f, seqs) = store_with_history();
    for &sq in &seqs {
        let d = query::dirty_mailboxes(&st.conn, ACC, sq).unwrap();
        let dirty: BTreeSet<String> = d["mailboxes"].as_array().unwrap().iter().map(|v| v.as_str().unwrap().to_string()).collect();
        assert_eq!(d["seq"], store::current_seq(&st.conn).unwrap());
        for mb in store::mailbox_ids(&st.conn, ACC).unwrap() {
            let a = ChangesArgs { account: ACC.into(), mailbox: mb.clone(), since_seq: sq, since_id: String::new(), limit: 500 };
            let ch = query::changes_since(&st.conn, &a).unwrap();
            let has = !ch["emails"].as_array().unwrap().is_empty() || !ch["removed"].as_array().unwrap().is_empty();
            assert_eq!(dirty.contains(&mb), has, "mailbox {mb} since {sq}: dirty {dirty:?}");
        }
    }
    // Something that changed nowhere since the last seq is dirty nowhere.
    let last = *seqs.last().unwrap();
    assert!(query::dirty_mailboxes(&st.conn, ACC, last).unwrap()["mailboxes"].as_array().unwrap().is_empty());
    assert_eq!(query::change_token(&st.conn).unwrap()["seq"], last);
}

fn file_store_with_raw(name: &str) -> String {
    let path = tmp_db(name);
    let st = Store::open(&path).unwrap();
    store::put_raw(&st.conn, ACC, "x1", &latin1_raw("x1"), None, 1).unwrap();
    path
}

fn reader_q() -> String {
    json!({"op": "reader", "account": ACC, "id": "x1"}).to_string()
}

/// T2078-3: the open path's `reader` answers while the bulk connection is held for seconds. Planted defect: `reader` routed to the
/// bulk class.
#[test]
fn open_reads_do_not_wait_for_bulk() {
    let path = file_store_with_raw("open-bulk");
    // Warm the connections, then hold the bulk one.
    jni_api::do_query(&path, &json!({"op": "counts", "account": ACC}).to_string()).unwrap();
    jni_api::do_query(&path, &reader_q()).unwrap();
    let bulk = jni_api::store_for(&path, Conn::Bulk).unwrap();
    let held = std::sync::Arc::new(std::sync::Barrier::new(2));
    let h2 = held.clone();
    let t = std::thread::spawn(move || {
        let _g = bulk.lock().unwrap();
        h2.wait();
        std::thread::sleep(Duration::from_millis(1500));
    });
    held.wait();
    let t0 = Instant::now();
    let out = jni_api::do_query(&path, &reader_q()).unwrap();
    assert!(t0.elapsed() < Duration::from_millis(100), "the open waited {:?} behind a bulk read", t0.elapsed());
    let v: Value = serde_json::from_str(&out).unwrap();
    assert_eq!(v["available"], true);
    assert!(v["waitMs"].as_u64().unwrap() < 100, "waitMs rides on every answer");
    // The bulk class itself does queue behind its own guard (the probe is real).
    t.join().unwrap();
}

/// T2078-4: a re-parse on the open connection returns with a writer transaction open, writes nothing, and the connection is
/// `query_only`. Planted defect: `put_reader` restored in `query::reader`.
#[test]
fn reader_never_writes() {
    let path = file_store_with_raw("never-writes");
    let writer = Store::open(&path).unwrap();
    writer.conn.execute_batch("BEGIN IMMEDIATE").unwrap();
    writer.conn.execute("UPDATE meta SET value = value + 1 WHERE key = 'seq'", []).unwrap();
    let t0 = Instant::now();
    let out = jni_api::do_query(&path, &reader_q()).unwrap();
    assert!(t0.elapsed() < Duration::from_millis(100), "the open waited {:?} behind a writer transaction", t0.elapsed());
    let v: Value = serde_json::from_str(&out).unwrap();
    assert_eq!((v["available"].clone(), v["reparsed"].clone()), (json!(true), json!(true)));
    writer.conn.execute_batch("COMMIT").unwrap();
    let n: i64 = writer.conn.query_row("SELECT COUNT(*) FROM reader_docs", [], |r| r.get(0)).unwrap();
    assert_eq!(n, 0, "the read wrote a document");
    let open = jni_api::store_for(&path, Conn::Open).unwrap();
    let qo: i64 = open.lock().unwrap().conn.query_row("PRAGMA query_only", [], |r| r.get(0)).unwrap();
    assert_eq!(qo, 1, "the open-path connection must be query_only");
    // The write-back is a writer-class op.
    let w = jni_api::do_query(&path, &json!({"op": "storeReader", "account": ACC, "id": "x1"}).to_string()).unwrap();
    assert_eq!(serde_json::from_str::<Value>(&w).unwrap()["stored"], true);
    let n: i64 = writer.conn.query_row("SELECT COUNT(*) FROM reader_docs", [], |r| r.get(0)).unwrap();
    assert_eq!(n, 1);
}

/// T2078: the ops of the open path (token, raw) and the connection classes.
#[test]
fn raw_round_trips_and_the_classes_are_assigned() {
    let path = file_store_with_raw("raw");
    let out: Value = serde_json::from_str(&jni_api::do_query(&path, &json!({"op": "raw", "account": ACC, "id": "x1"}).to_string()).unwrap()).unwrap();
    assert_eq!(out["available"], true);
    let b64 = out["raw"].as_str().unwrap();
    assert_eq!(b64.len() % 4, 0);
    assert_eq!(out["size"].as_u64().unwrap() as usize, latin1_raw("x1").len());
    let counts: Value = serde_json::from_str(&jni_api::do_query(&path, &json!({"op": "counts", "account": ACC}).to_string()).unwrap()).unwrap();
    assert!(counts.get("waitMs").is_none(), "counts is keyed by mailbox id");
    let tok: Value = serde_json::from_str(&jni_api::do_query(&path, &json!({"op": "changeToken"}).to_string()).unwrap()).unwrap();
    assert!(tok["seq"].is_i64() && tok["waitMs"].is_u64());
    for op in ["reader", "body", "primaries", "accounts", "changeToken", "dirtyMailboxes", "raw"] {
        assert_eq!(jni_api::class_of(op), Conn::Open, "{op}");
    }
    for op in ["changes", "counts", "bodyCounts", "members", "contentRows", "search", "list", "stats"] {
        assert_eq!(jni_api::class_of(op), Conn::Bulk, "{op}");
    }
    for op in ["evictContent", "dropAccount", "storeReader"] {
        assert_eq!(jni_api::class_of(op), Conn::Writer, "{op}");
    }
}
