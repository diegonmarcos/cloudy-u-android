//! #2001 the Auth subpages of the API and SSHD pages, and the connected-users lists.
//!
//! WHAT is declared lives in data/auth-layers.json (services, layers, settings; extensible by adding an object). WHAT the owner chose
//! (a layer on/off, its settings, the secrets the server does not own) lives in `auth.json` beside the power store, in the app's private
//! files. HOW a layer is doing is never read from either: [`state_of`] derives it at request time from the server's real state
//! ([`Real`]: the fleet token held by the owner provider, the sshd's offered methods and authorized keys, the Mesh-only switch, the
//! service switches) through the layer's named probe. A layer whose probe is `none`, or names a method the server does not offer, can only
//! read "declared (not yet enforced)". Defaults keep what the server enforces today; a layer the server cannot relax stays enforced and
//! cannot be switched off here, and every weakening needs an explicit `confirm` string.
//!
//! The list JSON carries no secret value, only set / not set and a fingerprint. A value is returned only by the confirmed
//! `POST /__app__/api/auth/reveal`, from the live server (the fleet token) or the private store, to the owner's running UI.

use crate::Ctx;
use fleet_webserver::http::{Req, Resp};
use fleet_webserver::render::jstr;
use serde_json::{json, Value};
use std::net::IpAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

pub const DECL: &str = include_str!("../../data/auth-layers.json");

pub fn parse_decl(text: &str) -> Result<Value, String> {
    let v: Value = serde_json::from_str(text).map_err(|e| format!("auth-layers.json: {}", e))?;
    let svcs = v["services"].as_array().filter(|a| !a.is_empty()).ok_or("auth-layers.json: services must be a non-empty array")?;
    for s in svcs {
        let sid = s["id"].as_str().filter(|x| !x.is_empty()).ok_or("auth-layers.json: a service has no id")?;
        let layers = s["layers"].as_array().filter(|a| !a.is_empty()).ok_or(format!("auth-layers.json: service {} has no layers", sid))?;
        let mut seen: Vec<&str> = vec![];
        for l in layers {
            let lid = l["id"].as_str().filter(|x| !x.is_empty()).ok_or(format!("auth-layers.json: a layer of {} has no id", sid))?;
            if seen.contains(&lid) {
                return Err(format!("auth-layers.json: {}.{} is declared twice", sid, lid));
            }
            seen.push(lid);
            for k in ["label", "probe", "note"] {
                if l[k].as_str().map(|x| x.is_empty()).unwrap_or(true) {
                    return Err(format!("auth-layers.json: {}.{} has no {}", sid, lid, k));
                }
            }
            for k in ["default_on", "protective", "relaxable"] {
                if !l[k].is_boolean() {
                    return Err(format!("auth-layers.json: {}.{}.{} must be a boolean", sid, lid, k));
                }
            }
            for st in l["settings"].as_array().ok_or(format!("auth-layers.json: {}.{} settings must be an array", sid, lid))? {
                let kind = st["kind"].as_str().unwrap_or("");
                if st["id"].as_str().map(|x| x.is_empty()).unwrap_or(true) || !["cidr_list", "text", "secret", "info"].contains(&kind) {
                    return Err(format!("auth-layers.json: {}.{} has a setting with no id or an unknown kind", sid, lid));
                }
            }
        }
    }
    Ok(v)
}

pub fn decl() -> Result<&'static Value, String> {
    static D: OnceLock<Result<Value, String>> = OnceLock::new();
    D.get_or_init(|| parse_decl(DECL)).as_ref().map_err(|e| e.clone())
}

fn service<'a>(d: &'a Value, id: &str) -> Option<&'a Value> {
    d["services"].as_array()?.iter().find(|s| s["id"] == id)
}
fn layer_of<'a>(d: &'a Value, svc: &str, id: &str) -> Option<&'a Value> {
    service(d, svc)?["layers"].as_array()?.iter().find(|l| l["id"] == id)
}

// ── the owner's choices (private store) ─────────────────────────────────────

pub fn store_path() -> Option<PathBuf> {
    crate::power::cfg().store.parent().map(|p| p.join("auth.json"))
}
pub fn load(path: &Path) -> Value {
    std::fs::read_to_string(path).ok().and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(|v| v["layers"].is_object()).unwrap_or_else(|| json!({"layers": {}}))
}
pub fn save(path: &Path, v: &Value) -> Result<(), String> {
    let tmp = path.with_extension("json.tmp");
    std::fs::write(&tmp, v.to_string()).map_err(|e| format!("cannot write {}: {}", tmp.display(), e))?;
    std::fs::rename(&tmp, path).map_err(|e| format!("cannot replace {}: {}", path.display(), e))
}
pub fn declared_on(store: &Value, svc: &str, layer: &Value) -> bool {
    let key = format!("{}.{}", svc, layer["id"].as_str().unwrap_or(""));
    store["layers"][&key]["on"].as_bool().unwrap_or_else(|| layer["default_on"].as_bool().unwrap_or(false))
}
fn setting_value(store: &Value, svc: &str, layer: &str, id: &str) -> Value {
    store["layers"][&format!("{}.{}", svc, layer)]["settings"][id].clone()
}
fn cidrs_of(v: &Value) -> Vec<String> {
    v.as_array().map(|a| a.iter().filter_map(|x| x.as_str().map(str::to_string)).collect()).unwrap_or_default()
}

pub fn valid_cidr(c: &str) -> bool {
    let (net, bits) = match c.split_once('/') {
        Some(x) => x,
        None => return false,
    };
    let max = match net.parse::<IpAddr>() {
        Ok(IpAddr::V4(_)) => 32,
        Ok(IpAddr::V6(_)) => 128,
        Err(_) => return false,
    };
    bits.parse::<u8>().map(|b| b <= max).unwrap_or(false)
}

/// The IP restriction, pure: loopback is never refused (the local hops dial it); a deny hit refuses; a non-empty allow list admits only
/// its CIDRs. Switched off (declared) the extra lists are ignored, the fixed mesh gate of the listener / sshd stays.
pub fn ip_permits(store: &Value, svc: &str, ip: IpAddr) -> bool {
    if ip.is_loopback() {
        return true;
    }
    let on = store["layers"][&format!("{}.ip", svc)]["on"].as_bool().unwrap_or(true);
    if !on {
        return true;
    }
    let allow = cidrs_of(&setting_value(store, svc, "ip", "allow"));
    let deny = cidrs_of(&setting_value(store, svc, "ip", "deny"));
    if deny.iter().any(|c| crate::door::in_cidr(&ip, c)) {
        return false;
    }
    allow.is_empty() || allow.iter().any(|c| crate::door::in_cidr(&ip, c))
}
/// The live check the sshd accept loop and the mesh listener call per connection.
pub fn ip_permitted(svc: &str, ip: IpAddr) -> bool {
    match store_path() {
        Some(p) => ip_permits(&load(&p), svc, ip),
        None => true,
    }
}

// ── the real server state and the probes ────────────────────────────────────

#[derive(Clone, Debug, Default)]
pub struct Real {
    pub api_on: bool,
    pub token_present: bool,
    pub token_fp: Option<String>,
    pub sshd_running: bool,
    pub sshd_keys: usize,
    /// The auth methods the sshd really offers (sshd::Facts::methods).
    pub sshd_methods: Vec<String>,
    pub sshd_mesh_only: bool,
    pub mesh_cidrs: Vec<String>,
}

impl Real {
    pub fn gather() -> Real {
        let token = crate::meshlogs::current_token().filter(|t| !t.is_empty());
        let f = crate::sshd::facts();
        let st = crate::power::current();
        let door = crate::door::cfg();
        Real {
            api_on: crate::gate(crate::power::Service::Api, &crate::power::enabled_pair()).is_none(),
            token_present: token.is_some(),
            token_fp: token.as_deref().map(fingerprint),
            sshd_running: crate::sshd::running(),
            sshd_keys: f.authorized_keys,
            sshd_methods: f.methods.clone(),
            sshd_mesh_only: door.doors.iter().find(|d| d.hosted).map(|d| crate::door::door_mesh_only(&st, d)).unwrap_or(false),
            mesh_cidrs: door.mesh.cidrs.clone(),
        }
    }
}

/// A short non-reversible tag of a secret (FNV-1a 64, first 8 hex): enough to tell two values apart, never the value.
pub fn fingerprint(s: &str) -> String {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    format!("fp:{:08x}", (h >> 32) as u32)
}

#[derive(Clone, Debug, PartialEq)]
pub enum Probe {
    /// The server enforces it right now.
    Active(String),
    /// Wired in the server but not enforcing right now (service off, door closed).
    Idle(String),
    /// No code in the server checks it.
    Absent,
}

pub fn probe(id: &str, svc: &str, real: &Real, store: &Value) -> Probe {
    let ip_on = store["layers"][&format!("{}.ip", svc)]["on"].as_bool().unwrap_or(true);
    let (na, nd) = if ip_on {
        (cidrs_of(&setting_value(store, svc, "ip", "allow")).len(), cidrs_of(&setting_value(store, svc, "ip", "deny")).len())
    } else {
        (0, 0)
    };
    let extras = format!("{} allow and {} deny CIDRs enforced per connection", na, nd);
    match id {
        "api_bearer" if !real.api_on => Probe::Idle("the API service is OFF: the :8004 listener answers 503".into()),
        "api_bearer" if !real.token_present => Probe::Active("fail-closed: no fleet token is set, every path answers 503".into()),
        "api_bearer" => Probe::Active(format!("bearer required on every path (constant-time compare), token {}", real.token_fp.clone().unwrap_or_default())),
        "api_ip" if !real.api_on => Probe::Idle("the API service is OFF: nothing is listening".into()),
        "api_ip" => Probe::Active(format!("mesh peers only ({}); {}", real.mesh_cidrs.join(", "), extras)),
        "sshd_pubkey" if !real.sshd_running => Probe::Idle("the hosted sshd is not running".into()),
        "sshd_pubkey" if real.sshd_methods.iter().any(|m| m == "publickey") => {
            Probe::Active(format!("public key only, {} authorized key(s){}", real.sshd_keys, if real.sshd_keys == 0 { ": every login is refused" } else { "" }))
        }
        "sshd_pubkey" => Probe::Absent,
        "sshd_ip" if !real.sshd_running => Probe::Idle("the hosted sshd is not running".into()),
        "sshd_ip" if real.sshd_mesh_only || na + nd > 0 => Probe::Active(format!(
            "{}; {}",
            if real.sshd_mesh_only { format!("Mesh-only ON: sources outside loopback and {} are dropped before any SSH byte", real.mesh_cidrs.join(", ")) } else { "Mesh-only OFF".to_string() },
            extras
        )),
        "sshd_ip" => Probe::Idle("Mesh-only is OFF and no CIDR is configured: any source address reaches the door (still key-only)".into()),
        p if p.starts_with("sshd_method:") => {
            let m = &p["sshd_method:".len()..];
            if real.sshd_running && real.sshd_methods.iter().any(|x| x == m) {
                Probe::Active(format!("the sshd offers the {} method", m))
            } else {
                Probe::Absent
            }
        }
        _ => Probe::Absent,
    }
}

/// (state, detail): enforced | idle | declared-only | off.
pub fn state_of(declared_on: bool, p: &Probe) -> (&'static str, String) {
    match p {
        Probe::Active(d) => ("enforced", d.clone()),
        Probe::Idle(d) => ("idle", d.clone()),
        Probe::Absent if declared_on => ("declared-only", "declared, but no code in the server checks it yet".to_string()),
        Probe::Absent => ("off", "not declared and nothing enforces it".to_string()),
    }
}
pub fn state_label(s: &str) -> &'static str {
    match s {
        "enforced" => "ENFORCED",
        "idle" => "wired, not enforcing now",
        "declared-only" => "declared (not yet enforced)",
        _ => "off",
    }
}

/// One layer's full view for the JSON route and the page: declared on/off, real state, settings (secrets as set / fingerprint only).
pub fn layer_json(svc: &str, l: &Value, store: &Value, real: &Real) -> Value {
    let lid = l["id"].as_str().unwrap_or("");
    let on = declared_on(store, svc, l);
    let (state, detail) = state_of(on, &probe(l["probe"].as_str().unwrap_or("none"), svc, real, store));
    let mut settings = vec![];
    let mut secrets = vec![];
    for s in l["settings"].as_array().map(|a| a.as_slice()).unwrap_or(&[]) {
        let sid = s["id"].as_str().unwrap_or("");
        if s["kind"] == "secret" {
            let (set, fp) = if s["source"] == "live:fleet_token" {
                (real.token_present, real.token_fp.clone())
            } else {
                let v = setting_value(store, svc, lid, sid);
                (v.as_str().map(|x| !x.is_empty()).unwrap_or(false), v.as_str().filter(|x| !x.is_empty()).map(fingerprint))
            };
            secrets.push(json!({"setting": sid, "label": s["label"], "set": set, "fp": fp, "live": s["source"] == "live:fleet_token"}));
        } else {
            let v = if s["kind"] == "info" { s["value"].clone() } else { setting_value(store, svc, lid, sid) };
            settings.push(json!({"id": sid, "label": s["label"], "kind": s["kind"], "value": v}));
        }
    }
    json!({"service": svc, "id": lid, "label": l["label"], "note": l["note"], "declared_on": on, "protective": l["protective"], "relaxable": l["relaxable"],
           "state": state, "state_label": state_label(state), "detail": detail, "settings": settings, "secrets": secrets})
}

pub fn services_json(d: &Value, store: &Value, real: &Real) -> Value {
    let svcs: Vec<Value> = d["services"].as_array().map(|a| a.iter().map(|s| {
        let id = s["id"].as_str().unwrap_or("");
        let layers: Vec<Value> = s["layers"].as_array().map(|a| a.iter().map(|l| layer_json(id, l, store, real)).collect()).unwrap_or_default();
        json!({"id": id, "label": s["label"], "layers": layers})
    }).collect()).unwrap_or_default();
    json!({"services": svcs})
}

// ── changing the declaration (gated) ────────────────────────────────────────

pub type Refusal = (u16, String);

fn weakens(old: &[String], new: &[String], deny: bool) -> bool {
    if deny {
        old.iter().any(|o| !new.contains(o))
    } else {
        !old.is_empty() && (new.is_empty() || new.iter().any(|n| !old.contains(n)))
    }
}

fn parse_list(v: &Value) -> Vec<String> {
    match v {
        Value::Array(_) => cidrs_of(v),
        Value::String(s) => s.split(|c: char| c == ',' || c.is_whitespace()).filter(|x| !x.is_empty()).map(str::to_string).collect(),
        _ => vec![],
    }
}

/// Apply one change to the store. `{service, layer, on?: bool, setting?: id, value?, confirm?}`. Turning a protective layer OFF needs
/// `confirm == "disable <service>.<layer>"`; a layer the server cannot relax cannot be turned off at all; shrinking a deny list or
/// widening / emptying an allow list needs `confirm == "weaken <service>.<layer>.<setting>"`.
pub fn apply(d: &Value, store: &mut Value, body: &Value) -> Result<Value, Refusal> {
    let svc = body["service"].as_str().unwrap_or("");
    let lid = body["layer"].as_str().unwrap_or("");
    let l = layer_of(d, svc, lid).ok_or((404, format!("no layer {}.{} is declared", svc, lid)))?;
    let confirm = body["confirm"].as_str().unwrap_or("");
    let key = format!("{}.{}", svc, lid);
    let mut touched = false;
    if let Some(on) = body["on"].as_bool() {
        if !on && declared_on(store, svc, l) {
            if !l["relaxable"].as_bool().unwrap_or(false) {
                return Err((409, format!("{} is enforced by the server and cannot be switched off here (fail-closed)", key)));
            }
            if l["protective"].as_bool().unwrap_or(true) && confirm != format!("disable {}", key) {
                return Err((403, format!("turning {} off weakens security: send confirm \"disable {}\"", key, key)));
            }
        }
        store["layers"][&key]["on"] = json!(on);
        touched = true;
    }
    if let Some(sid) = body["setting"].as_str() {
        let s = l["settings"].as_array().and_then(|a| a.iter().find(|s| s["id"] == sid)).ok_or((404, format!("{} has no setting {}", key, sid)))?;
        let kind = s["kind"].as_str().unwrap_or("");
        if kind == "info" || s["source"].as_str().map(|x| x.starts_with("live:")).unwrap_or(false) {
            return Err((400, format!("{}.{} is read-only: it is the server's own live value", key, sid)));
        }
        let val = &body["value"];
        let newv = if kind == "cidr_list" {
            let list = parse_list(val);
            if let Some(bad) = list.iter().find(|c| !valid_cidr(c)) {
                return Err((400, format!("{} is not a CIDR (10.0.0.0/24, fd00::/8)", bad)));
            }
            let old = cidrs_of(&setting_value(store, svc, lid, sid));
            if weakens(&old, &list, sid == "deny") && confirm != format!("weaken {}.{}", key, sid) {
                return Err((403, format!("this change weakens {}.{}: send confirm \"weaken {}.{}\"", key, sid, key, sid)));
            }
            json!(list)
        } else {
            let t = val.as_str().ok_or((400, "value must be a string".to_string()))?;
            if t.len() > 256 {
                return Err((400, "value is longer than 256 characters".to_string()));
            }
            json!(t)
        };
        store["layers"][&key]["settings"][sid] = newv;
        touched = true;
    }
    if !touched {
        return Err((400, "send `on` and/or `setting` + `value`".to_string()));
    }
    Ok(json!({"ok": true}))
}

/// The value of one secret, for the owner's UI, after `confirm == "reveal <service>.<layer>.<setting>"`. `live_token` is the server's
/// held fleet token (passed in so the function stays pure).
pub fn reveal(d: &Value, store: &Value, live_token: Option<String>, body: &Value) -> Result<Value, Refusal> {
    let (svc, lid, sid) = (body["service"].as_str().unwrap_or(""), body["layer"].as_str().unwrap_or(""), body["setting"].as_str().unwrap_or(""));
    let l = layer_of(d, svc, lid).ok_or((404, format!("no layer {}.{} is declared", svc, lid)))?;
    let s = l["settings"].as_array().and_then(|a| a.iter().find(|s| s["id"] == sid && s["kind"] == "secret")).ok_or((404, format!("{}.{} has no secret {}", svc, lid, sid)))?;
    if body["confirm"].as_str() != Some(format!("reveal {}.{}.{}", svc, lid, sid).as_str()) {
        return Err((403, format!("revealing needs confirm \"reveal {}.{}.{}\"", svc, lid, sid)));
    }
    let v = if s["source"] == "live:fleet_token" { live_token } else { setting_value(store, svc, lid, sid).as_str().map(str::to_string) };
    match v.filter(|x| !x.is_empty()) {
        Some(x) => Ok(json!({"value": x})),
        None => Err((404, "not set".to_string())),
    }
}

// ── connected users ─────────────────────────────────────────────────────────

#[derive(Clone, Debug, PartialEq)]
pub struct Session {
    pub id: u64,
    pub service: String,
    pub who: String,
    pub layer: String,
    pub peer: String,
    pub since_ms: u64,
    pub last_ms: u64,
    pub open: bool,
}

static SESSIONS: Mutex<Vec<Session>> = Mutex::new(Vec::new());
static NEXT: AtomicU64 = AtomicU64::new(1);
/// The API is stateless: a bearer peer counts as connected while it was seen this recently.
pub const API_ACTIVE_MS: u64 = 120_000;
const KEEP: usize = 200;

fn now_ms() -> u64 {
    crate::sshd_status::now_ms()
}

/// A login on a connection-oriented service (the sshd): open until [`session_close`].
pub fn session_open(service: &str, who: &str, layer: &str, peer: &str) -> u64 {
    let id = NEXT.fetch_add(1, Ordering::SeqCst);
    let now = now_ms();
    if let Ok(mut l) = SESSIONS.lock() {
        l.push(Session { id, service: service.into(), who: who.into(), layer: layer.into(), peer: peer.into(), since_ms: now, last_ms: now, open: true });
        let n = l.len();
        if n > KEEP {
            l.drain(0..n - KEEP);
        }
    }
    id
}
pub fn session_close(id: u64) {
    if let Ok(mut l) = SESSIONS.lock() {
        if let Some(s) = l.iter_mut().find(|s| s.id == id) {
            s.open = false;
            s.last_ms = now_ms();
        }
    }
}
/// A request the API authenticated: one entry per (who, layer, peer), its `last_ms` moves on.
pub fn session_seen(service: &str, who: &str, layer: &str, peer: &str) {
    let now = now_ms();
    if let Ok(mut l) = SESSIONS.lock() {
        if let Some(s) = l.iter_mut().find(|s| s.service == service && s.who == who && s.layer == layer && s.peer == peer) {
            if now.saturating_sub(s.last_ms) > API_ACTIVE_MS {
                s.since_ms = now;
            }
            s.last_ms = now;
            s.open = true;
            return;
        }
        let id = NEXT.fetch_add(1, Ordering::SeqCst);
        l.push(Session { id, service: service.into(), who: who.into(), layer: layer.into(), peer: peer.into(), since_ms: now, last_ms: now, open: true });
        let n = l.len();
        if n > KEEP {
            l.drain(0..n - KEEP);
        }
    }
}
/// Who is connected now, pure: an sshd session while open; an API peer while seen within [`API_ACTIVE_MS`].
pub fn connected(all: &[Session], service: &str, now: u64) -> Vec<Session> {
    all.iter().filter(|s| s.service == service && s.open && (service != "api" || now.saturating_sub(s.last_ms) <= API_ACTIVE_MS)).cloned().collect()
}
pub fn live(service: &str) -> Vec<Session> {
    let all = SESSIONS.lock().map(|l| l.clone()).unwrap_or_default();
    connected(&all, service, now_ms())
}

thread_local! {
    static PEER: std::cell::Cell<Option<IpAddr>> = std::cell::Cell::new(None);
}
/// The mesh listener's peer filter runs on the connection's own thread right before the handler: it leaves the peer here.
pub fn set_peer(ip: IpAddr) {
    PEER.with(|p| p.set(Some(ip)));
}
pub fn take_peer() -> Option<IpAddr> {
    PEER.with(|p| p.take())
}

fn ago(ms: u64, now: u64) -> String {
    let s = now.saturating_sub(ms) / 1000;
    if s >= 3600 { format!("{} h {} min ago", s / 3600, s % 3600 / 60) } else if s >= 60 { format!("{} min {} s ago", s / 60, s % 60) } else { format!("{} s ago", s) }
}

pub fn users_json(list: &[Session], now: u64) -> Vec<Value> {
    list.iter().map(|s| json!({"who": s.who, "layer": s.layer, "peer": s.peer, "since_ms": s.since_ms, "since": ago(s.since_ms, now), "last_seen": ago(s.last_ms, now)})).collect()
}

// ── the pages ───────────────────────────────────────────────────────────────

pub fn page(d: &Value, svc: &str, store: &Value, real: &Real, sessions: &[Session], now: u64) -> Result<Value, Refusal> {
    let s = service(d, svc).ok_or((404, format!("no service {}", svc)))?;
    let mut rows = vec![];
    for l in s["layers"].as_array().map(|a| a.as_slice()).unwrap_or(&[]) {
        let v = layer_json(svc, l, store, real);
        let key = format!("{}.{}", svc, v["id"].as_str().unwrap_or(""));
        let mut lines = vec![v["note"].as_str().unwrap_or("").to_string(), format!("Enforcement: {}", v["detail"].as_str().unwrap_or(""))];
        for st in v["settings"].as_array().unwrap() {
            let val = match &st["value"] {
                Value::Array(a) => if a.is_empty() { "none".to_string() } else { a.iter().filter_map(|x| x.as_str()).collect::<Vec<_>>().join(", ") },
                Value::String(x) if !x.is_empty() => x.clone(),
                _ => "not set".to_string(),
            };
            lines.push(format!("{}: {}", st["label"].as_str().unwrap_or(""), val));
        }
        let mut actions = vec![];
        if v["declared_on"] == true {
            if v["relaxable"] == true {
                actions.push(json!({"label": "Turn OFF", "post": "/__app__/api/auth", "confirm": format!("Turn {} OFF? This weakens security.", key),
                                    "confirm_body": {"confirm": format!("disable {}", key)},
                                    "body": {"service": svc, "layer": v["id"], "on": false}}));
            } else {
                lines.push("Cannot be switched off here: the server enforces it with no relax path.".to_string());
            }
        } else {
            actions.push(json!({"label": "Declare ON", "post": "/__app__/api/auth", "body": {"service": svc, "layer": v["id"], "on": true}}));
        }
        let mut badges = vec![v["state_label"].clone(), json!(if v["declared_on"] == true { "declared on" } else { "declared off" })];
        if v["protective"] == true {
            badges.push(json!("protective"));
        }
        rows.push(json!({"head": v["label"], "badges": badges, "lines": lines, "links": [], "actions": actions, "state": v["state"], "secrets": v["secrets"],
                         "key": key}));
    }
    let who = users_json(&connected(sessions, svc, now), now);
    let urows: Vec<Value> = who.iter().map(|u| json!({"head": u["who"], "badges": [u["layer"], svc], "lines": [format!("from {}", u["peer"].as_str().unwrap_or("")), format!("since {}", u["since"].as_str().unwrap_or("")), format!("last seen {}", u["last_seen"].as_str().unwrap_or(""))], "links": []})).collect();
    let layers: Vec<Value> = s["layers"].as_array().unwrap().iter().map(|l| json!({"value": l["id"], "label": l["label"]})).collect();
    let n_enf = rows.iter().filter(|r| r["state"] == "enforced").count();
    Ok(json!({
        "title": format!("{} Auth", s["label"].as_str().unwrap_or(svc)),
        "note": format!("Every auth layer of {}: declared on/off and its REAL enforcement state, computed from the running server ({} of {} enforced now). Layers marked 'declared (not yet enforced)' are configuration only. Secrets are masked; reveal asks first.", s["label"].as_str().unwrap_or(svc), n_enf, rows.len()),
        "groups": [
            {"title": format!("Auth layers \u{b7} {}", rows.len()), "rows": rows},
            {"title": format!("Connected users \u{b7} {}", urows.len()), "rows": urows}
        ],
        "form": {"title": "Set a layer setting", "post": "/__app__/api/auth",
                 "fields": [{"id": "layer", "label": "Layer", "kind": "select", "options": layers}, {"id": "setting", "label": "Setting id (e.g. allow, deny, issuer, password)", "kind": "text"},
                            {"id": "value", "label": "Value (CIDR lists: comma separated)", "kind": "text"}, {"id": "confirm", "label": "Confirm, only to weaken: weaken <service>.<layer>.<setting>", "kind": "text"}],
                 "submit": {"label": "Save setting", "body": {"service": svc}}}
    }))
}

fn out(status: u16, v: Value) -> Resp {
    Resp::json(status, v.to_string())
}
fn refuse((s, m): Refusal) -> Resp {
    Resp::json(s, format!("{{\"error\":{}}}", jstr(&m)))
}
fn page_of(svc: &str) -> Resp {
    let d = match decl() {
        Ok(d) => d,
        Err(e) => return refuse((500, e)),
    };
    let store = store_path().map(|p| load(&p)).unwrap_or_else(|| json!({"layers": {}}));
    let all = SESSIONS.lock().map(|l| l.clone()).unwrap_or_default();
    match page(d, svc, &store, &Real::gather(), &all, now_ms()) {
        Ok(p) => out(200, p),
        Err(e) => refuse(e),
    }
}
pub fn api_page(_c: &Ctx, _r: &Req) -> Resp {
    page_of("api")
}
pub fn sshd_page(_c: &Ctx, _r: &Req) -> Resp {
    page_of("sshd")
}
/// GET: both services' layers as JSON (no secret value). POST: one gated change.
pub fn api_auth(_c: &Ctx, req: &Req) -> Resp {
    let d = match decl() {
        Ok(d) => d,
        Err(e) => return refuse((500, e)),
    };
    let path = match store_path() {
        Some(p) => p,
        None => return refuse((500, "no private store path".into())),
    };
    let mut store = load(&path);
    if req.method == "POST" {
        let body: Value = match serde_json::from_slice(&req.body) {
            Ok(v) => v,
            Err(_) => return refuse((400, "the body must be JSON".into())),
        };
        return match apply(d, &mut store, &body).and_then(|r| save(&path, &store).map(|_| r).map_err(|e| (500, e))) {
            Ok(r) => out(200, r),
            Err(e) => refuse(e),
        };
    }
    out(200, services_json(d, &store, &Real::gather()))
}
pub fn api_auth_reveal(_c: &Ctx, req: &Req) -> Resp {
    let d = match decl() {
        Ok(d) => d,
        Err(e) => return refuse((500, e)),
    };
    let body: Value = match serde_json::from_slice(&req.body) {
        Ok(v) => v,
        Err(_) => return refuse((400, "the body must be JSON".into())),
    };
    let store = store_path().map(|p| load(&p)).unwrap_or_else(|| json!({"layers": {}}));
    match reveal(d, &store, crate::meshlogs::current_token(), &body) {
        Ok(v) => out(200, v),
        Err(e) => refuse(e),
    }
}
pub fn api_auth_users(_c: &Ctx, req: &Req) -> Resp {
    let svc = req.q("service").unwrap_or("api");
    let now = now_ms();
    out(200, json!({"service": svc, "now_ms": now, "users": users_json(&live(svc), now)}))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn d() -> Value {
        parse_decl(DECL).expect("the declaration parses")
    }
    fn empty() -> Value {
        json!({"layers": {}})
    }
    fn real() -> Real {
        Real { api_on: true, token_present: true, token_fp: Some("fp:00000000".into()), sshd_running: true, sshd_keys: 2, sshd_methods: vec!["publickey".into()], sshd_mesh_only: true, mesh_cidrs: vec!["10.0.0.0/24".into()] }
    }
    fn state(svc: &str, layer: &str, r: &Real, store: &Value) -> String {
        let dd = d();
        layer_json(svc, layer_of(&dd, svc, layer).unwrap(), store, r)["state"].as_str().unwrap().to_string()
    }

    #[test]
    fn the_auth_declaration_parses_and_declares_every_layer_on_both_services() {
        let dd = d();
        for svc in ["api", "sshd"] {
            for l in ["geofence", "ip", "oauth", "userpass", "otp", "passkey", "onetime"] {
                assert!(layer_of(&dd, svc, l).is_some(), "{}.{} is declared", svc, l);
            }
        }
        assert!(layer_of(&dd, "api", "token").is_some() && layer_of(&dd, "sshd", "pubkey").is_some());
        // defaults keep what the server enforces today and claim nothing else
        for (svc, l) in [("api", "token"), ("api", "ip"), ("sshd", "pubkey"), ("sshd", "ip")] {
            assert!(declared_on(&empty(), svc, layer_of(&dd, svc, l).unwrap()), "{}.{} defaults ON", svc, l);
        }
        assert!(!declared_on(&empty(), "api", layer_of(&dd, "api", "passkey").unwrap()), "an unenforced layer is not declared on by default");
        // a broken declaration is refused (the parser is not a rubber stamp)
        assert!(parse_decl("{\"services\": []}").is_err());
        assert!(parse_decl(&DECL.replace("\"probe\": \"api_bearer\"", "\"probe\": \"\"")).is_err());
        assert!(parse_decl(&DECL.replace("\"kind\": \"cidr_list\"", "\"kind\": \"wat\"")).is_err());
    }

    /// The property: each wired layer's state follows the real inputs. Returns Err naming the first layer that does not.
    fn derives_from_real(f: &dyn Fn(&str, &str, &Real, &Value) -> String) -> Result<(), String> {
        let r = real();
        let mut no_token = real();
        no_token.token_present = false;
        let mut api_off = real();
        api_off.api_on = false;
        let mut sshd_down = real();
        sshd_down.sshd_running = false;
        let mut with_pw = real();
        with_pw.sshd_methods.push("password".into());
        let mut mesh_off = real();
        mesh_off.sshd_mesh_only = false;
        let cases: Vec<(&str, &str, &Real, &str)> = vec![
            ("api", "token", &r, "enforced"), ("api", "token", &api_off, "idle"), ("api", "token", &no_token, "enforced"),
            ("api", "ip", &r, "enforced"), ("api", "ip", &api_off, "idle"),
            ("sshd", "pubkey", &r, "enforced"), ("sshd", "pubkey", &sshd_down, "idle"),
            ("sshd", "ip", &r, "enforced"), ("sshd", "ip", &mesh_off, "idle"), ("sshd", "ip", &sshd_down, "idle"),
            ("sshd", "userpass", &r, "off"), ("sshd", "userpass", &with_pw, "enforced"),
            ("api", "passkey", &r, "off"), ("api", "otp", &r, "off"),
        ];
        for (svc, l, rr, want) in cases {
            let got = f(svc, l, rr, &empty());
            if got != want {
                return Err(format!("{}.{} is {} want {}", svc, l, got, want));
            }
        }
        Ok(())
    }

    #[test]
    fn each_layers_enforcement_state_is_derived_from_the_real_server_state() {
        assert_eq!(derives_from_real(&state), Ok(()));
        // the unwired layers read declared-only when declared on, never enforced
        let on = json!({"layers": {"api.passkey": {"on": true}, "sshd.otp": {"on": true}, "api.onetime": {"on": true}, "api.oauth": {"on": true}}});
        for (s, l) in [("api", "passkey"), ("sshd", "otp"), ("api", "onetime"), ("api", "oauth")] {
            assert_eq!(state(s, l, &real(), &on), "declared-only", "{}.{}", s, l);
        }
        // the extra CIDRs are counted from the store, and only while the layer is declared on
        let ip = json!({"layers": {"api.ip": {"settings": {"deny": ["192.0.2.0/24"]}}}});
        let dd = d();
        assert!(layer_json("api", layer_of(&dd, "api", "ip").unwrap(), &ip, &real())["detail"].as_str().unwrap().contains("1 deny"));
        // MUTATION: a hard-coded evaluator (the bug this test guards against) is caught
        let constant = |_: &str, _: &str, _: &Real, _: &Value| "enforced".to_string();
        assert!(derives_from_real(&constant).is_err(), "a constant enforcement state must fail the derivation property");
        let ignores_real = |s: &str, l: &str, _: &Real, st: &Value| state(s, l, &real(), st);
        assert!(derives_from_real(&ignores_real).is_err(), "an evaluator that ignores the live inputs must fail");
    }

    #[test]
    fn the_ip_filter_is_enforced_per_connection_and_only_ever_narrows() {
        let ip = |s: &str| s.parse::<IpAddr>().unwrap();
        assert!(ip_permits(&empty(), "sshd", ip("10.0.0.5")), "no extras: nothing changes");
        let deny = json!({"layers": {"sshd.ip": {"settings": {"deny": ["10.0.0.0/24"]}}}});
        assert!(!ip_permits(&deny, "sshd", ip("10.0.0.5")) && ip_permits(&deny, "api", ip("10.0.0.5")), "deny is per service");
        assert!(ip_permits(&deny, "sshd", ip("127.0.0.1")), "loopback is never refused");
        let allow = json!({"layers": {"api.ip": {"settings": {"allow": ["10.1.0.0/24"]}}}});
        assert!(ip_permits(&allow, "api", ip("10.1.0.9")) && !ip_permits(&allow, "api", ip("10.0.0.9")));
        let off = json!({"layers": {"api.ip": {"on": false, "settings": {"deny": ["10.0.0.0/24"]}}}});
        assert!(ip_permits(&off, "api", ip("10.0.0.5")), "declared off: the extras are ignored");
    }

    #[test]
    fn turning_a_layer_off_is_gated() {
        let dd = d();
        let mut st = empty();
        let off = |c: Option<&str>| json!({"service": "api", "layer": "ip", "on": false, "confirm": c});
        assert_eq!(apply(&dd, &mut st, &off(None)).unwrap_err().0, 403, "no confirm: refused");
        assert_eq!(apply(&dd, &mut st, &off(Some("disable api.token"))).unwrap_err().0, 403, "the wrong confirm: refused");
        assert!(declared_on(&st, "api", layer_of(&dd, "api", "ip").unwrap()), "a refusal changes nothing");
        assert!(apply(&dd, &mut st, &off(Some("disable api.ip"))).is_ok());
        assert!(!declared_on(&st, "api", layer_of(&dd, "api", "ip").unwrap()));
        // a layer the server cannot relax is never switched off, confirm or not
        let tok = json!({"service": "api", "layer": "token", "on": false, "confirm": "disable api.token"});
        assert_eq!(apply(&dd, &mut st, &tok).unwrap_err().0, 409);
        let pk = json!({"service": "sshd", "layer": "pubkey", "on": false, "confirm": "disable sshd.pubkey"});
        assert_eq!(apply(&dd, &mut st, &pk).unwrap_err().0, 409);
        // turning ON needs no confirmation
        assert!(apply(&dd, &mut st, &json!({"service": "api", "layer": "passkey", "on": true})).is_ok());
        // weakening a list is gated, narrowing is not; bad CIDRs are refused
        let set = |s: &str, v: Value, c: Option<&str>| json!({"service": "sshd", "layer": "ip", "setting": s, "value": v, "confirm": c});
        assert!(apply(&dd, &mut st, &set("deny", json!("10.9.0.0/16, fd00::/8"), None)).is_ok());
        assert_eq!(apply(&dd, &mut st, &set("deny", json!("10.9.0.0/16"), None)).unwrap_err().0, 403, "dropping a deny entry weakens");
        assert!(apply(&dd, &mut st, &set("deny", json!("10.9.0.0/16"), Some("weaken sshd.ip.deny"))).is_ok());
        assert_eq!(apply(&dd, &mut st, &set("deny", json!("nonsense"), None)).unwrap_err().0, 400);
        assert!(apply(&dd, &mut st, &set("allow", json!("10.1.0.0/24"), None)).is_ok(), "the first allow list only narrows");
        assert_eq!(apply(&dd, &mut st, &set("allow", json!(""), None)).unwrap_err().0, 403, "emptying an allow list widens");
        assert_eq!(apply(&dd, &mut st, &json!({"service": "api", "layer": "token", "setting": "fleet_token", "value": "x"})).unwrap_err().0, 400, "the live token is read-only here");
    }

    #[test]
    fn a_secret_is_masked_in_every_listing_and_revealed_only_after_confirmation() {
        let dd = d();
        let fake = "FAKE-PLACEHOLDER-VALUE-1";
        let mut st = empty();
        apply(&dd, &mut st, &json!({"service": "api", "layer": "userpass", "setting": "password", "value": fake})).unwrap();
        let real = real();
        let listing = services_json(&dd, &st, &real).to_string();
        assert!(!listing.contains(fake), "the list JSON never carries a secret value");
        let sessions: Vec<Session> = vec![];
        assert!(!page(&dd, "api", &st, &real, &sessions, 0).unwrap().to_string().contains(fake), "nor does the page");
        assert!(listing.contains("fp:"), "a fingerprint stands in");
        let req = |c: Option<&str>| json!({"service": "api", "layer": "userpass", "setting": "password", "confirm": c});
        assert_eq!(reveal(&dd, &st, None, &req(None)).unwrap_err().0, 403);
        assert_eq!(reveal(&dd, &st, None, &req(Some("reveal api.userpass.password"))).unwrap()["value"], fake);
        // the live fleet token comes from the server's held value, never from the store
        let t = json!({"service": "api", "layer": "token", "setting": "fleet_token", "confirm": "reveal api.token.fleet_token"});
        assert_eq!(reveal(&dd, &st, Some("FAKE-LIVE-TOKEN".into()), &t).unwrap()["value"], "FAKE-LIVE-TOKEN");
        assert_eq!(reveal(&dd, &st, None, &t).unwrap_err().0, 404, "no token held: nothing to reveal");
        assert_eq!(reveal(&dd, &st, None, &json!({"service": "api", "layer": "ip", "setting": "deny", "confirm": "reveal api.ip.deny"})).unwrap_err().0, 404, "only secrets reveal");
    }

    fn sess(id: u64, svc: &str, open: bool, last: u64) -> Session {
        Session { id, service: svc.into(), who: format!("u{}", id), layer: "publickey".into(), peer: "10.0.0.2".into(), since_ms: 1000, last_ms: last, open }
    }

    #[test]
    fn the_connected_users_list_reflects_the_real_sessions() {
        let all = vec![sess(1, "sshd", true, 5_000), sess(2, "sshd", false, 5_000), sess(3, "api", true, 100_000), sess(4, "api", true, 1_000)];
        let now = 200_000;
        let ssh = connected(&all, "sshd", now);
        assert_eq!(ssh.iter().map(|s| s.id).collect::<Vec<_>>(), vec![1], "an sshd session is listed while open, never after it closed");
        let api = connected(&all, "api", now);
        assert_eq!(api.iter().map(|s| s.id).collect::<Vec<_>>(), vec![3], "an API peer is listed while recently seen");
        // the live registry: open, list, close
        let id = session_open("test-svc", "owner (SHA256:fake)", "publickey", "10.0.0.7");
        let l = live("test-svc");
        assert!(l.len() == 1 && l[0].peer == "10.0.0.7" && l[0].layer == "publickey" && l[0].who.starts_with("owner"));
        session_close(id);
        assert!(live("test-svc").is_empty(), "a closed session leaves the list");
        session_seen("api", "test-peer", "token", "10.0.0.8");
        assert!(live("api").iter().any(|s| s.who == "test-peer" && s.peer == "10.0.0.8"));
        // the page carries who, layer, peer, since
        let p = page(&d(), "sshd", &empty(), &real(), &all, now).unwrap();
        let rows = p["groups"][1]["rows"].as_array().unwrap();
        assert_eq!(rows.len(), 1);
        let text = rows[0].to_string();
        assert!(text.contains("u1") && text.contains("publickey") && text.contains("from 10.0.0.2") && text.contains("since"));
        // MUTATION: a list that ignores the open flag / the age window is caught by the same expectations
        let ignores_open = |a: &[Session], s: &str, _n: u64| a.iter().filter(|x| x.service == s).cloned().collect::<Vec<_>>();
        assert_ne!(ignores_open(&all, "sshd", now).len(), ssh.len(), "a mutant that lists closed sessions differs");
        assert_ne!(ignores_open(&all, "api", now).len(), api.len(), "a mutant that lists stale peers differs");
    }
}
