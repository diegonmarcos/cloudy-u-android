//! #2156 EXPOSURE MODE: how each service is reachable right now, read from the REAL listeners, and a changer that rebinds.
//!
//! Five modes, from the narrowest: `local` (127.0.0.1, this device only), `mesh_open` (the phone's mesh addresses, mesh peers only, no
//! bearer: the owner's mesh default, see meshlogs.rs), `mesh_auth` (same, and the fleet bearer is required), `web_auth` (also the phone's
//! non-mesh addresses, bearer required) and `web_open` (also the non-mesh addresses, no auth; needs the explicit confirm string and is
//! never a default). A service is exposed by an EXTRA listener beside its loopback one, on specific addresses of the phone (never
//! 0.0.0.0, so the loopback listener stays untouched): the API's is the mesh listener (meshlogs.rs, port runtime.mesh.port), Server's and
//! Pages' are [`start`]'s supervisor on runtime.exposure_server / exposure_pages, SSHd is the embedded sshd whose source gate follows
//! the mode (sshd.rs, door.rs). ADB Shell belongs to the SuperApp's ADB server: read only here.
//!
//! WHAT is shown never comes from the setting: [`detect`] connects to every address of the phone and to the port, so the mode it reports
//! is the one a peer would meet; auth is probed with a request that carries no Authorization header. The setting is only what the owner
//! asked for; it is persisted per service in `exposure.json` beside the power store and re-applied by the supervisors after a restart.
//! Safety: Server's admin surface and SSHd refuse the no-auth modes (admin writes / key-only sshd), a bearer mode refuses to apply
//! while no fleet token is known (it would reject everything), and `web_open` needs `confirm == "web-without-auth"`.

use crate::meshlogs::{self, Mesh};
use crate::{apis, power};
use fleet_webserver::http::{self, Handler, Req, Resp};
use serde_json::{json, Value};
use std::io::{Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

pub const CONFIRM_WEB_OPEN: &str = "web-without-auth";

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Mode {
    Local,
    MeshOpen,
    MeshAuth,
    WebAuth,
    WebOpen,
}

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Scope {
    Local,
    Mesh,
    Web,
}

pub const MODES: [Mode; 5] = [Mode::Local, Mode::MeshOpen, Mode::MeshAuth, Mode::WebAuth, Mode::WebOpen];

impl Mode {
    pub fn id(self) -> &'static str {
        match self {
            Mode::Local => "local",
            Mode::MeshOpen => "mesh_open",
            Mode::MeshAuth => "mesh_auth",
            Mode::WebAuth => "web_auth",
            Mode::WebOpen => "web_open",
        }
    }
    pub fn label(self) -> &'static str {
        match self {
            Mode::Local => "Local only (127.0.0.1, this device)",
            Mode::MeshOpen => "Mesh only, no auth",
            Mode::MeshAuth => "Mesh only, with auth (bearer)",
            Mode::WebAuth => "Web (public), with auth",
            Mode::WebOpen => "Web (public), NO auth",
        }
    }
    pub fn parse(s: &str) -> Option<Mode> {
        MODES.iter().copied().find(|m| m.id() == s)
    }
    pub fn scope(self) -> Scope {
        match self {
            Mode::Local => Scope::Local,
            Mode::MeshOpen | Mode::MeshAuth => Scope::Mesh,
            Mode::WebAuth | Mode::WebOpen => Scope::Web,
        }
    }
    pub fn auth(self) -> bool {
        matches!(self, Mode::MeshAuth | Mode::WebAuth)
    }
    /// The mode a peer meets: the widest scope that answers and whether that listener asks for a bearer.
    pub fn from_real(scope: Scope, auth: bool) -> Mode {
        match (scope, auth) {
            (Scope::Local, _) => Mode::Local,
            (Scope::Mesh, false) => Mode::MeshOpen,
            (Scope::Mesh, true) => Mode::MeshAuth,
            (Scope::Web, true) => Mode::WebAuth,
            (Scope::Web, false) => Mode::WebOpen,
        }
    }
}

/// How the surface of a service answers a probe.
#[derive(Clone, Copy, PartialEq, Eq)]
enum Kind {
    Http,
    Ssh,
}

/// One service's surface. `loop_port` answers on 127.0.0.1; `extra_port` is where the mesh / web listeners sit (None = cannot be exposed).
pub struct Spec {
    pub id: &'static str,
    pub label: &'static str,
    kind: Kind,
    /// The request the probe sends (a path that exists on the surface).
    probe_path: &'static str,
    pub allowed: &'static [Mode],
    pub default: Mode,
    pub note: &'static str,
}

const ALL5: &[Mode] = &MODES;
const AUTHED: &[Mode] = &[Mode::Local, Mode::MeshAuth, Mode::WebAuth];

pub const SPECS: &[Spec] = &[
    Spec { id: "server", label: "Server", kind: Kind::Http, probe_path: "/__app__/api/power", allowed: AUTHED, default: Mode::Local,
        note: "The admin surface (/__app__: the switches, the config). It can write, so it is never offered without a bearer." },
    Spec { id: "pages", label: "Pages", kind: Kind::Http, probe_path: "/", allowed: ALL5, default: Mode::Local,
        note: "The served drive (the shared file view) on its own exposure port; the admin surface is never part of it." },
    Spec { id: "api", label: "API", kind: Kind::Http, probe_path: "/logs", allowed: ALL5, default: Mode::MeshOpen,
        note: "The mesh API (logs, ipc, endpoints and the MCP with the 4 mesh tools plus the 15 peers.* phone tools the router sends): mesh without auth is the current mesh default (owner decision 2026-12-16); public routes keep the bearer." },
    Spec { id: "sshd", label: "SSHd", kind: Kind::Ssh, probe_path: "", allowed: AUTHED, default: Mode::MeshAuth,
        note: "The embedded sshd: public key only, so it is always with auth; the mode is who may connect (this device, the mesh, anyone)." },
    Spec { id: "adb_shell", label: "ADB Shell", kind: Kind::Http, probe_path: "", allowed: &[Mode::Local], default: Mode::Local,
        note: "The ADB server belongs to the Cloud SuperApp and listens on loopback only; it cannot be exposed from here." },
];

pub fn spec(id: &str) -> Option<&'static Spec> {
    SPECS.iter().find(|s| s.id == id)
}

fn rt_port(path: &[&str]) -> Option<u16> {
    let mut v = &apis::build()["runtime"];
    for k in path {
        v = &v[*k];
    }
    v.as_u64().and_then(|p| u16::try_from(p).ok())
}

/// (loopback port, extra port) of a service, from build.json::runtime.
fn ports(id: &str) -> (Option<u16>, Option<u16>) {
    match id {
        "server" => (rt_port(&["port"]), rt_port(&["exposure_server", "port"])),
        "pages" => (rt_port(&["port"]), rt_port(&["exposure_pages", "port"])),
        "api" => (rt_port(&["diag", "port"]), rt_port(&["mesh", "port"])),
        "sshd" => (rt_port(&["sshd", "port"]), rt_port(&["sshd", "port"])),
        "adb_shell" => (apis::build()["shizuku_diagnostics"]["local_server"]["port"].as_u64().and_then(|p| u16::try_from(p).ok()), None),
        _ => (None, None),
    }
}

// ── the owner's choice (private store) ─────────────────────────────────────

fn store_path() -> Option<PathBuf> {
    power::cfg().store.parent().map(|p| p.join("exposure.json"))
}

fn load() -> Value {
    store_path().and_then(|p| std::fs::read_to_string(p).ok()).and_then(|t| serde_json::from_str::<Value>(&t).ok()).filter(|v| v["modes"].is_object()).unwrap_or_else(|| json!({"modes": {}}))
}

fn save(v: &Value) -> Result<(), String> {
    let p = store_path().ok_or("no private store path")?;
    let tmp = p.with_extension("json.tmp");
    std::fs::write(&tmp, v.to_string()).map_err(|e| format!("cannot write {}: {}", tmp.display(), e))?;
    std::fs::rename(&tmp, &p).map_err(|e| format!("cannot replace {}: {}", p.display(), e))
}

/// The mode the owner asked for (the declared default until they choose). A stored mode the service no longer allows falls back.
pub fn configured(id: &str) -> Mode {
    let s = match spec(id) {
        Some(s) => s,
        None => return Mode::Local,
    };
    configured_in(&load(), s)
}

fn configured_in(store: &Value, s: &Spec) -> Mode {
    store["modes"][s.id].as_str().and_then(Mode::parse).filter(|m| s.allowed.contains(m)).unwrap_or(s.default)
}

/// Bumped by every change so the supervisors re-plan at once instead of at their next pass.
static EPOCH: AtomicU64 = AtomicU64::new(0);

pub fn epoch() -> u64 {
    EPOCH.load(Ordering::SeqCst)
}

/// Sleep up to `total`, ending early when a mode changed.
pub fn nap(total: Duration) {
    let e = epoch();
    let mut left = total;
    let step = Duration::from_millis(100);
    while left > Duration::ZERO && epoch() == e {
        std::thread::sleep(step.min(left));
        left = left.saturating_sub(step);
    }
}

// ── which addresses a mode binds ────────────────────────────────────────────

fn mesh() -> Option<&'static Mesh> {
    static M: OnceLock<Option<Mesh>> = OnceLock::new();
    M.get_or_init(|| Mesh::from_build(apis::build()).ok()).as_ref()
}

/// The phone's addresses a web mode adds: every IPv4 that is not loopback, not unspecified, not multicast, not link-local and not mesh.
pub fn web_addrs() -> Vec<Ipv4Addr> {
    let m = mesh();
    let mut out: Vec<Ipv4Addr> = Vec::new();
    for ip in meshlogs::local_ipv4() {
        let is_mesh = m.map(|m| m.is_mesh(IpAddr::V4(ip))).unwrap_or(false);
        if !ip.is_loopback() && !ip.is_unspecified() && !ip.is_multicast() && !ip.is_link_local() && !is_mesh && !out.contains(&ip) {
            out.push(ip);
        }
    }
    out
}

/// Pure: the addresses to hold for a mode, from the mesh addresses and the web addresses of the phone now.
pub fn want_for(mode: Mode, mesh_addrs: &[Ipv4Addr], web: &[Ipv4Addr]) -> Vec<Ipv4Addr> {
    match mode.scope() {
        Scope::Local => vec![],
        Scope::Mesh => mesh_addrs.to_vec(),
        Scope::Web => mesh_addrs.iter().chain(web.iter()).copied().collect(),
    }
}

/// The API's mesh listener asks this each pass: which addresses to hold for the configured mode.
pub fn api_want(m: &Mesh) -> Vec<Ipv4Addr> {
    want_for(configured("api"), &m.live_binds(), &web_addrs())
}

/// Is `peer` allowed on a socket bound to `addr`? Mesh sockets: mesh peers only. Web sockets: anyone (auth is the bearer).
pub fn peer_ok(addr: Ipv4Addr, peer: IpAddr) -> bool {
    let on_mesh = mesh().map(|m| m.is_mesh(IpAddr::V4(addr))).unwrap_or(false);
    if on_mesh {
        mesh().map(|m| m.is_mesh(peer)).unwrap_or(false) && crate::auth::ip_permitted("api", peer)
    } else {
        true
    }
}

/// The sshd's source gate: with `local` configured only loopback sources pass (the mesh / web part stays the Mesh-only switch).
pub fn sshd_refuses(peer: IpAddr) -> bool {
    configured("sshd") == Mode::Local && !peer.is_loopback()
}

// ── the auth guard of every extra listener ──────────────────────────────────

fn ct_eq(a: &[u8], b: &[u8]) -> bool {
    let mut d = (a.len() ^ b.len()) as u8;
    for i in 0..a.len().max(b.len()) {
        d |= a.get(i).copied().unwrap_or(0) ^ b.get(i).copied().unwrap_or(0);
    }
    d == 0
}

/// Pure: None = let through. A bearer mode needs `Authorization: Bearer <token>`; with no token known it refuses everything (fail closed).
pub fn check_auth(mode: Mode, header: Option<&str>, token: Option<&str>) -> Option<Resp> {
    if !mode.auth() {
        return None;
    }
    let token = match token.filter(|t| !t.is_empty()) {
        Some(t) => t,
        None => return Some(Resp::json(503, "{\"error\":\"auth is required here but no fleet token is set (Configs > Fleet token): refused\"}".to_string())),
    };
    let given = header.and_then(|h| h.strip_prefix("Bearer ").or_else(|| h.strip_prefix("bearer "))).unwrap_or("");
    if ct_eq(given.as_bytes(), token.as_bytes()) {
        None
    } else {
        Some(Resp::json(401, "{\"error\":\"bearer token required\"}".to_string()).with("www-authenticate", "Bearer"))
    }
}

/// The guard an extra listener of `svc` runs first on every request.
pub fn guard(svc: &str, req: &Req) -> Option<Resp> {
    check_auth(configured(svc), req.header("authorization"), meshlogs::current_token().as_deref())
}

// ── the extra listeners of Server and Pages ─────────────────────────────────

static DRIVE: Mutex<Option<Arc<Handler>>> = Mutex::new(None);

/// start_admin hands over the composed drive handler (the admin shell + the shared file view) the extra listeners wrap.
pub fn set_drive(h: Arc<Handler>) {
    if let Ok(mut d) = DRIVE.lock() {
        *d = Some(h);
    }
}

/// Pure: which paths each exposed surface answers. Server: the admin shell only; Pages: everything but the admin shell.
pub fn surface_allows(svc: &str, path: &str) -> bool {
    let p = path.trim_end_matches('/');
    let admin = p == "/__app__" || p.starts_with("/__app__/");
    match svc {
        "server" => admin,
        "pages" => !admin,
        _ => false,
    }
}

fn surface_handler(svc: &'static str, drive: Arc<Handler>) -> Arc<Handler> {
    Arc::new(move |req: &Req| {
        if let Some(r) = guard(svc, req) {
            return r;
        }
        if !surface_allows(svc, &req.path) {
            return Resp::text(404, "Not found");
        }
        if svc == "pages" {
            if let Some(r) = crate::gate(power::Service::Pages, &power::enabled_pair()) {
                return r;
            }
        }
        // The shell and the shared server judge the Host header against loopback and the private names: this listener has been
        // authorised above (peer filter + bearer), so the request is handed on as the loopback one it stands for.
        let headers = req.headers.iter().map(|(k, v)| if k == "host" { (k.clone(), "127.0.0.1".to_string()) } else { (k.clone(), v.clone()) }).collect();
        drive(&Req { method: req.method.clone(), path: req.path.clone(), query: req.query.clone(), headers, body: req.body.clone() })
    })
}

/// The supervisor of the Server and Pages extra listeners: one socket per wanted address, re-planned every few seconds and at once on a change.
pub fn start(stop: Arc<AtomicBool>) {
    for id in ["server", "pages"] {
        let stop = stop.clone();
        std::thread::spawn(move || {
            let mut held: Vec<(Ipv4Addr, Arc<AtomicBool>)> = Vec::new();
            loop {
                let drive = DRIVE.lock().ok().and_then(|d| d.clone());
                let port = ports(id).1;
                if stop.load(Ordering::SeqCst) || drive.is_none() || port.is_none() {
                    for (_, f) in &held {
                        f.store(true, Ordering::SeqCst);
                    }
                    held.clear();
                    if stop.load(Ordering::SeqCst) {
                        return;
                    }
                    nap(Duration::from_secs(3));
                    continue;
                }
                let (drive, port) = (drive.unwrap(), port.unwrap());
                let want = match mesh() {
                    Some(m) => want_for(configured(id), &m.live_binds(), &web_addrs()),
                    None => want_for(configured(id), &[], &web_addrs()),
                };
                let have: Vec<Ipv4Addr> = held.iter().map(|(a, _)| *a).collect();
                let (add, drop) = meshlogs::plan_binds(&want, &have);
                held.retain(|(a, f)| {
                    if drop.contains(a) {
                        f.store(true, Ordering::SeqCst);
                        println!("c3-webserver exposure {} released {}:{}", id, a, port);
                        false
                    } else {
                        true
                    }
                });
                for addr in add {
                    if let Ok(l) = TcpListener::bind((addr, port)) {
                        println!("c3-webserver exposure {} on {}:{}", id, addr, port);
                        let flag = Arc::new(AtomicBool::new(false));
                        http::listen_with(l, surface_handler(id, drive.clone()), Arc::new(move |ip| peer_ok(addr, ip)), Some(flag.clone()));
                        held.push((addr, flag));
                    }
                }
                nap(Duration::from_secs(3));
            }
        });
    }
}

// ── reading the real state ──────────────────────────────────────────────────

/// One probe of `addr:port`: None = nothing accepts; Some(status) for an http surface (0 = no HTTP answer), Some(0)/Some(1) for ssh
/// (1 = the SSH banner came, 0 = accepted and dropped).
fn probe(kind: Kind, path: &str, addr: Ipv4Addr, port: u16) -> Option<u16> {
    let sa = SocketAddr::from((addr, port));
    let mut s = TcpStream::connect_timeout(&sa, Duration::from_millis(500)).ok()?;
    let _ = s.set_read_timeout(Some(Duration::from_millis(1200)));
    let _ = s.set_write_timeout(Some(Duration::from_millis(800)));
    match kind {
        Kind::Ssh => {
            let mut b = [0u8; 4];
            Some(if s.read_exact(&mut b).is_ok() && &b == b"SSH-" { 1 } else { 0 })
        }
        Kind::Http => {
            let req = format!("GET {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n\r\n", path, addr);
            if s.write_all(req.as_bytes()).is_err() {
                return Some(0);
            }
            let mut head = [0u8; 16];
            let n = s.read(&mut head).unwrap_or(0);
            let t = String::from_utf8_lossy(&head[..n]).to_string();
            Some(t.split_whitespace().nth(1).and_then(|c| c.parse::<u16>().ok()).unwrap_or(0))
        }
    }
}

/// Does a probe answer count as "the listener asks for auth"? 401 / 403. `None` = cannot tell (a stopped service answers 503 before auth).
pub fn auth_of(status: u16) -> Option<bool> {
    match status {
        401 | 403 => Some(true),
        503 => None,
        0 => None,
        _ => Some(false),
    }
}

/// A listener that answers a probe as a peer would meet it: for ssh the banner must have come, for http any HTTP status.
fn answered(kind: Kind, r: Option<u16>) -> bool {
    match (kind, r) {
        (_, None) => false,
        (Kind::Ssh, Some(v)) => v == 1,
        (Kind::Http, Some(v)) => v != 0,
    }
}

/// The REAL exposure of one service now: connects to loopback and to every other address of the phone, and reads what answers.
pub fn detect(s: &Spec) -> Value {
    let (loop_port, extra_port) = ports(s.id);
    let m = mesh();
    let loop_r = loop_port.and_then(|p| probe(s.kind, s.probe_path, Ipv4Addr::LOCALHOST, p));
    let local_up = answered(s.kind, loop_r) || (s.id == "adb_shell" && loop_r.is_some());
    let mut listeners = vec![];
    if let Some(p) = loop_port {
        listeners.push(json!({"addr": "127.0.0.1", "port": p, "scope": "local", "up": local_up, "status": loop_r}));
    }
    let mut mesh_hit: Option<u16> = None;
    let mut web_hit: Option<u16> = None;
    if let (Some(p), true) = (extra_port, s.allowed.len() > 1) {
        for ip in meshlogs::local_ipv4() {
            if ip.is_loopback() || ip.is_unspecified() || ip.is_multicast() || ip.is_link_local() {
                continue;
            }
            let on_mesh = m.map(|m| m.is_mesh(IpAddr::V4(ip))).unwrap_or(false);
            let r = probe(s.kind, s.probe_path, ip, p);
            let up = answered(s.kind, r);
            if up {
                if on_mesh { mesh_hit = mesh_hit.or(r) } else { web_hit = web_hit.or(r) }
            }
            if r.is_some() {
                listeners.push(json!({"addr": ip.to_string(), "port": p, "scope": if on_mesh { "mesh" } else { "web" }, "up": up, "status": r}));
            }
        }
    }
    let scope = if web_hit.is_some() { Some(Scope::Web) } else if mesh_hit.is_some() { Some(Scope::Mesh) } else if local_up { Some(Scope::Local) } else { None };
    // auth: ssh is public-key only (always with auth); http reads the answer to a request with no Authorization header
    let auth: Option<bool> = match (scope, s.kind) {
        (None, _) => None,
        (Some(Scope::Local), _) => Some(false),
        (Some(_), Kind::Ssh) => Some(true),
        (Some(Scope::Web), Kind::Http) => web_hit.and_then(auth_of),
        (Some(Scope::Mesh), Kind::Http) => mesh_hit.and_then(auth_of),
    };
    let real = scope.and_then(|sc| match (sc, auth) {
        (Scope::Local, _) => Some(Mode::Local),
        (_, Some(a)) => Some(Mode::from_real(sc, a)),
        _ => None,
    });
    let want = configured(s.id);
    let reason = match (scope, real) {
        (None, _) => "nothing answers on this service's port (Server OFF or the service is stopped)".to_string(),
        (Some(_), None) => "the listener answered but its auth could not be read (the service is stopped: it answers 503 before auth)".to_string(),
        (Some(_), Some(r)) if r == want => String::new(),
        (Some(_), Some(r)) => format!("asked for {}, the real listeners are {}", want.label(), r.label()),
    };
    json!({
        "id": s.id, "label": s.label, "note": s.note,
        "mode": real.map(|m| m.id()), "mode_label": real.map(|m| m.label()).unwrap_or("not listening"),
        "scope": scope.map(|c| match c { Scope::Local => "local", Scope::Mesh => "mesh", Scope::Web => "web" }), "auth": auth,
        "configured": want.id(), "configured_label": want.label(), "default": s.default.id(), "matches": real == Some(want),
        "reason": reason, "changeable": s.allowed.len() > 1,
        "allowed": s.allowed.iter().map(|m| json!({"id": m.id(), "label": m.label(), "needs_confirm": *m == Mode::WebOpen})).collect::<Vec<_>>(),
        "listeners": listeners,
        "port": extra_port.or(loop_port),
        "tools": if s.id == "api" { json!(crate::meshmcp::tool_names().len()) } else { Value::Null },
    })
}

pub fn all_json() -> Value {
    let rows: Vec<Value> = SPECS.iter().map(detect).collect();
    json!({
        "services": rows,
        "modes": MODES.iter().map(|m| json!({"id": m.id(), "label": m.label(), "auth": m.auth(), "needs_confirm": *m == Mode::WebOpen})).collect::<Vec<_>>(),
        "mesh_cidrs": mesh().map(|m| m.cidr_text()).unwrap_or_default(),
        "web_addrs": web_addrs().iter().map(|a| a.to_string()).collect::<Vec<_>>(),
        "confirm": CONFIRM_WEB_OPEN,
    })
}

// ── the changer ─────────────────────────────────────────────────────────────

/// Pure: may `mode` be applied to `s`? Err((status, reason)).
pub fn validate(s: &Spec, mode: Mode, confirm: Option<&str>, token_known: bool) -> Result<(), (u16, String)> {
    if s.allowed.len() <= 1 {
        return Err((409, format!("{}: {}", s.label, s.note)));
    }
    if !s.allowed.contains(&mode) {
        return Err((409, format!("{} is never offered as \"{}\": {}", s.label, mode.label(), s.note)));
    }
    if mode == Mode::WebOpen && confirm != Some(CONFIRM_WEB_OPEN) {
        return Err((409, format!("web without auth needs an explicit confirmation (confirm: \"{}\")", CONFIRM_WEB_OPEN)));
    }
    if mode.auth() && s.kind == Kind::Http && !token_known {
        return Err((409, "this mode asks for the fleet bearer but no fleet token is set (Configs > Fleet token): it would refuse every request".to_string()));
    }
    Ok(())
}

/// Persist `mode` for `id`, rebind, wait (up to ~8 s) for the real listeners to follow and answer the re-read.
pub fn apply(id: &str, mode_id: &str, confirm: Option<&str>) -> Result<Value, (u16, String)> {
    let s = spec(id).ok_or((404, format!("no service named {}", id)))?;
    let mode = Mode::parse(mode_id).ok_or((400, format!("{} is not one of local, mesh_open, mesh_auth, web_auth, web_open", mode_id)))?;
    validate(s, mode, confirm, meshlogs::current_token().filter(|t| !t.is_empty()).is_some())?;
    let _ = power::current();
    let mut store = load();
    store["modes"][s.id] = json!(mode.id());
    save(&store).map_err(|e| (500, e))?;
    if s.id == "sshd" {
        // the source gate: Mesh-only ON for local and mesh, OFF for web (public key still required either way)
        if let Some(d) = crate::door::cfg().doors.iter().find(|d| d.hosted) {
            let _ = crate::door::set_door_mesh_only(&d.id, Some(mode != Mode::WebAuth));
        }
    }
    EPOCH.fetch_add(1, Ordering::SeqCst);
    let mut out = detect(s);
    for _ in 0..16 {
        if out["matches"] == true {
            break;
        }
        std::thread::sleep(Duration::from_millis(500));
        out = detect(s);
    }
    out["requested"] = json!(mode.id());
    out["applied"] = json!(out["matches"] == true);
    Ok(out)
}

/// GET: every service's real exposure. POST {service, mode, confirm?}: apply one and answer its re-read.
pub fn api_exposure(_c: &crate::Ctx, req: &Req) -> Resp {
    if req.method == "POST" {
        let body: Value = match serde_json::from_slice(&req.body) {
            Ok(v) => v,
            Err(_) => return Resp::json(400, "{\"error\":\"the body must be JSON\"}".to_string()),
        };
        return match apply(body["service"].as_str().unwrap_or(""), body["mode"].as_str().unwrap_or(""), body["confirm"].as_str()) {
            Ok(v) => Resp::json(200, v.to_string()),
            Err((st, e)) => Resp::json(st, json!({"error": e}).to_string()),
        };
    }
    Resp::json(200, all_json().to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ip(s: &str) -> Ipv4Addr {
        s.parse().unwrap()
    }

    #[test]
    fn the_modes_round_trip_and_name_their_scope_and_auth() {
        for m in MODES {
            assert_eq!(Mode::parse(m.id()), Some(m));
        }
        assert_eq!(Mode::from_real(Scope::Mesh, false), Mode::MeshOpen);
        assert_eq!(Mode::from_real(Scope::Mesh, true), Mode::MeshAuth);
        assert_eq!(Mode::from_real(Scope::Web, true), Mode::WebAuth);
        assert_eq!(Mode::from_real(Scope::Web, false), Mode::WebOpen);
        assert_eq!(Mode::from_real(Scope::Local, true), Mode::Local);
        assert!(Mode::MeshAuth.auth() && Mode::WebAuth.auth() && !Mode::MeshOpen.auth() && !Mode::WebOpen.auth() && !Mode::Local.auth());
    }

    #[test]
    fn web_without_auth_is_never_a_default_and_needs_the_confirm_string() {
        for s in SPECS {
            assert_ne!(s.default, Mode::WebOpen, "{}", s.id);
            assert!(s.allowed.contains(&s.default), "{}", s.id);
        }
        let pages = spec("pages").unwrap();
        assert_eq!(validate(pages, Mode::WebOpen, None, true).unwrap_err().0, 409);
        assert_eq!(validate(pages, Mode::WebOpen, Some("yes"), true).unwrap_err().0, 409);
        assert!(validate(pages, Mode::WebOpen, Some(CONFIRM_WEB_OPEN), true).is_ok());
    }

    #[test]
    fn admin_sshd_and_adb_never_offer_a_no_auth_mode() {
        for id in ["server", "sshd"] {
            let s = spec(id).unwrap();
            assert!(validate(s, Mode::MeshOpen, None, true).is_err() && validate(s, Mode::WebOpen, Some(CONFIRM_WEB_OPEN), true).is_err(), "{}", id);
            assert!(validate(s, Mode::MeshAuth, None, true).is_ok() && validate(s, Mode::Local, None, true).is_ok());
        }
        assert!(validate(spec("adb_shell").unwrap(), Mode::MeshAuth, None, true).is_err(), "ADB is read only");
    }

    #[test]
    fn a_bearer_mode_refuses_to_apply_without_a_token_and_fails_closed_on_the_wire() {
        assert!(validate(spec("pages").unwrap(), Mode::MeshAuth, None, false).is_err());
        assert!(validate(spec("sshd").unwrap(), Mode::MeshAuth, None, false).is_ok(), "sshd authenticates by key, not by bearer");
        assert_eq!(check_auth(Mode::MeshAuth, Some("Bearer t"), None).unwrap().status, 503);
        assert_eq!(check_auth(Mode::MeshAuth, None, Some("t")).unwrap().status, 401);
        assert_eq!(check_auth(Mode::WebAuth, Some("Bearer wrong"), Some("t")).unwrap().status, 401);
        assert_eq!(check_auth(Mode::WebAuth, Some("t"), Some("t")).unwrap().status, 401, "scheme required");
        assert!(check_auth(Mode::WebAuth, Some("Bearer t"), Some("t")).is_none());
        for m in [Mode::Local, Mode::MeshOpen, Mode::WebOpen] {
            assert!(check_auth(m, None, None).is_none(), "{:?} asks for nothing", m);
        }
    }

    #[test]
    fn each_mode_binds_exactly_its_addresses() {
        let (mesh, web) = ([ip("10.0.0.9"), ip("10.1.0.9")], [ip("192.168.1.4")]);
        assert!(want_for(Mode::Local, &mesh, &web).is_empty());
        assert_eq!(want_for(Mode::MeshOpen, &mesh, &web), mesh.to_vec());
        assert_eq!(want_for(Mode::MeshAuth, &mesh, &web), mesh.to_vec(), "mesh modes never bind a web address");
        let w = want_for(Mode::WebAuth, &mesh, &web);
        assert!(w.contains(&ip("192.168.1.4")) && w.contains(&ip("10.0.0.9")));
        assert!(!w.iter().any(|a| a.is_unspecified() || a.is_loopback()), "never 0.0.0.0, never loopback");
    }

    #[test]
    fn the_server_surface_is_the_shell_only_and_pages_never_carry_it() {
        assert!(surface_allows("server", "/__app__/api/power") && !surface_allows("server", "/") && !surface_allows("server", "/__api__/ls"));
        assert!(surface_allows("pages", "/") && surface_allows("pages", "/__api__/ls") && !surface_allows("pages", "/__app__/api/power") && !surface_allows("pages", "/__app__"));
    }

    #[test]
    fn auth_is_read_from_the_answer_to_an_unauthenticated_request() {
        assert_eq!(auth_of(401), Some(true));
        assert_eq!(auth_of(403), Some(true));
        assert_eq!(auth_of(200), Some(false));
        assert_eq!(auth_of(404), Some(false));
        assert_eq!(auth_of(503), None, "a stopped service answers 503 before auth: not readable");
    }

    #[test]
    fn a_non_mesh_peer_is_refused_on_a_mesh_socket_and_only_the_two_mesh_subnets_pass() {
        let mesh_addr = ip("10.0.0.10");
        for ok in ["10.0.0.7", "10.1.0.12"] {
            assert!(peer_ok(mesh_addr, ok.parse().unwrap()), "{} is a mesh peer", ok);
        }
        for bad in ["192.168.1.9", "203.0.113.9", "10.0.1.5", "10.2.0.1", "127.0.0.1", "172.16.0.3"] {
            assert!(!peer_ok(mesh_addr, bad.parse().unwrap()), "{} must be refused on the mesh listener", bad);
        }
    }

    #[test]
    fn the_declared_ports_resolve_and_do_not_collide() {
        let mut seen = vec![];
        for s in SPECS {
            let (l, e) = ports(s.id);
            assert!(l.is_some(), "{} has a loopback port", s.id);
            if s.allowed.len() > 1 {
                assert!(e.is_some(), "{} has an exposure port", s.id);
            }
            if let (Some(e), true) = (e, s.id != "sshd") {
                assert!(!seen.contains(&e), "port {} is shared", e);
                seen.push(e);
            }
        }
    }

    #[test]
    fn a_real_listener_is_read_back_as_local_with_no_auth() {
        // a loopback-only http listener on a free port: the probe reads "answers on loopback", never a wider scope
        let l = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
        let port = l.local_addr().unwrap().port();
        let stop = Arc::new(AtomicBool::new(false));
        http::listen_with(l, Arc::new(|_r: &Req| Resp::text(200, "ok")), Arc::new(|ip: IpAddr| ip.is_loopback()), Some(stop.clone()));
        assert_eq!(probe(Kind::Http, "/", Ipv4Addr::LOCALHOST, port), Some(200));
        assert!(answered(Kind::Http, Some(200)));
        stop.store(true, Ordering::SeqCst);
    }
}
