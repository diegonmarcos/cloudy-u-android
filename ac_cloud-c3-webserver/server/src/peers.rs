//! #2156 THE PHONE TOOLS OF THE MESH MCP: every `peers.*` tool the fleet router (cloud-infra-mcp, `phone.*`) sends over the mesh, served
//! by the mesh listener's `/mcp` with NO token (the private mesh is the trust boundary: bound to the mesh addresses only, peers inside
//! `mesh.cidrs` only, see meshlogs.rs and exposure.rs). Nothing is re-implemented: each tool is a plan that is forwarded to what already
//! runs on the phone:
//!   * logs, crashes, the fleet roster and the shell broker (`/ipc/<app>/logs`, `/ipc/adb-owner/exec`) through this listener's own IPC gateway;
//!   * docs, wake, call and the adb pair / autoconnect / status / bootstrap through the SuperApp's loopback debug gateway
//!     (`127.0.0.1:38080`, `/app/<pkg>/api/<op>` and `/api/adb/<op>`), authorised with the fleet token THIS app owns (FleetToken).
//! The privileged tools keep the router's own guards (verb allowlist unless `dangerously_raw`, typed arguments), ported here because the
//! router's ssh handlers that held them are not on this path.
//! [`ROUTER_TOOLS`] is the list the router registers (mcp/tools/peers-control.ts); the tests hold every one of them to a served tool.

use crate::apis::App;
use serde_json::{json, Value};

/// The loopback port of the SuperApp's debug gateway (1_cicd/src/data/debug-ports.json::gateway.port).
pub const GATEWAY_PORT: u16 = 38080;

/// #2272 the SuperApp package: its process serves the gateway, and any provider call into it starts that process (no adb involved).
pub const GATEWAY_PKG: &str = "com.diegonmarcos.superapp";

/// #2272 what a shell-privilege tool answers when the broker cannot run it: ADB is off by design, so say so and name the no-adb tools.
pub const NEEDS_ADB: &str = "needs ADB (off by design on this phone). Without ADB: peers.logcat / peers.crashes (one app's own log), peers.docs / peers.call (its debug API), webview_screenshot (Cloud Browser pages).";

/// Every tool name the router sends (cloudy-u-containers infra-api_cloud-infra-mcp mcp/tools/peers-control.ts), with its description.
pub const TOOLS: [(&str, &str); 15] = [
    ("peers.apps", "The constellation apps of this phone (fleet manifest roster: id and applicationId)."),
    ("peers.logcat", "One app's OWN recent logcat (through the IPC gateway)."),
    ("peers.crashes", "Stored crash reports of one app, newest first."),
    ("peers.docs", "One app's debug route catalog (SuperApp gateway)."),
    ("peers.wake", "Start another member's process through its content provider (SuperApp gateway)."),
    ("peers.call", "Call any route of one app's debug API (SuperApp gateway)."),
    ("peers.shell", "Run one command at shell privilege (uid 2000) through the shell broker; allowlisted verbs unless dangerously_raw."),
    ("peers.logcat_full", "SYSTEM logcat through the shell broker, the whole device or one app's uid slice."),
    ("peers.grant", "Grant or revoke an Android permission on any app at shell privilege."),
    ("peers.force_stop", "Force-stop an app (am force-stop at shell privilege)."),
    ("peers.input", "Inject input: tap, swipe, longpress, keyevent or text. Through the Cloud C3 accessibility service (no adb; keys are BACK, HOME, APP_SWITCH), else at shell privilege when ADB is armed."),
    ("peers.screencap", "Screenshot the device: an image through the Cloud C3 accessibility service (no adb; scale, quality, format), else at shell privilege when ADB is armed (saved to /sdcard/Download)."),
    ("peers.adb_pair", "Pair the SuperApp's embedded adb client with Wireless Debugging (host, port, 6-digit code)."),
    ("peers.adb_autoconnect", "Re-arm the embedded adb channel via mDNS autoconnect."),
    ("peers.adb_status", "Health of the privileged channel behind peers.shell, plus the bootstrap command when it is down."),
];

/// The names the router registers; a tool added there without being served here fails the test below.
pub const ROUTER_TOOLS: [&str; 15] = [
    "peers.apps", "peers.logcat", "peers.crashes", "peers.docs", "peers.wake", "peers.call", "peers.shell", "peers.logcat_full",
    "peers.grant", "peers.force_stop", "peers.input", "peers.screencap", "peers.adb_pair", "peers.adb_autoconnect", "peers.adb_status",
];

pub fn names() -> Vec<&'static str> {
    TOOLS.iter().map(|t| t.0).collect()
}

pub fn schema(name: &str) -> Value {
    let app = json!({"type": "string", "description": "applicationId, an alias or a substring of it"});
    match name {
        "peers.apps" | "peers.adb_autoconnect" | "peers.adb_status" => json!({"type": "object", "properties": {"refresh": {"type": "boolean"}}}),
        "peers.logcat" => json!({"type": "object", "required": ["app"], "properties": {"app": app, "lines": {"type": "integer", "minimum": 1, "maximum": 20000}}}),
        "peers.crashes" | "peers.docs" | "peers.force_stop" => json!({"type": "object", "required": ["app"], "properties": {"app": app}}),
        "peers.wake" => json!({"type": "object", "required": ["app", "target"], "properties": {"app": app, "target": {"type": "string"}}}),
        "peers.call" => json!({"type": "object", "required": ["app", "path"], "properties": {"app": app, "path": {"type": "string"}, "params": {"type": "object"}}}),
        "peers.shell" => json!({"type": "object", "required": ["cmd"], "properties": {"cmd": {"type": "string", "maxLength": 2000}, "timeout": {"type": "integer"}, "dangerously_raw": {"type": "boolean"}}}),
        "peers.logcat_full" => json!({"type": "object", "properties": {"app": app, "lines": {"type": "integer"}, "filter": {"type": "string", "maxLength": 80}}}),
        "peers.grant" => json!({"type": "object", "required": ["app", "permission"], "properties": {"app": app, "permission": {"type": "string"}, "revoke": {"type": "boolean"}}}),
        "peers.input" => json!({"type": "object", "required": ["gesture", "args"], "properties": {"gesture": {"type": "string", "enum": ["tap", "swipe", "longpress", "keyevent", "text"]}, "args": {"type": "string", "maxLength": 120}}}),
        "peers.screencap" => json!({"type": "object", "properties": {"scale": {"type": "number", "minimum": 0.1, "maximum": 1, "description": "default 0.5"}, "quality": {"type": "integer", "minimum": 10, "maximum": 100, "description": "JPEG quality, default 70"}, "format": {"type": "string", "enum": ["jpeg", "png"]}}}),
        "peers.adb_pair" => json!({"type": "object", "required": ["host", "port", "code"], "properties": {"host": {"type": "string"}, "port": {"type": "integer"}, "code": {"type": "string"}}}),
        _ => json!({"type": "object", "properties": {}}),
    }
}

/// What a call becomes.
#[derive(Debug, PartialEq)]
pub enum Plan {
    /// The fleet manifest roster, answered in-process.
    Roster,
    /// One GET through this listener's own router (the IPC gateway).
    Ipc { path: String, query: Vec<(String, String)> },
    /// One shell-broker command (`POST /ipc/adb-owner/exec`).
    Exec { cmd: String, timeout_s: u32 },
    /// One GET on the SuperApp's loopback debug gateway, with the fleet token.
    Gateway { path: String, query: Vec<(String, String)> },
    /// Several gateway reads, answered one after the other (adb status + the bootstrap command).
    Chain(Vec<Plan>),
}

const SHELL_ALLOW: [&str; 29] = [
    "logcat", "pm", "am", "cmd", "dumpsys", "settings", "getprop", "setprop", "input", "screencap", "appops", "svc", "pidof", "ps", "top", "ls", "cat", "stat",
    "du", "df", "id", "uptime", "uname", "date", "wm", "ip", "netstat", "getenforce", "monkey",
];

/// Err unless `cmd` may run without `dangerously_raw`: an allowlisted verb and no compound shell syntax (the router's checkShell).
pub fn check_shell(cmd: &str, raw: bool) -> Result<(), String> {
    if raw {
        return Ok(());
    }
    let verb = cmd.split_whitespace().next().unwrap_or("").rsplit('/').next().unwrap_or("");
    if !SHELL_ALLOW.contains(&verb) {
        return Err(format!("verb \"{}\" is not in the shell allowlist; pass dangerously_raw:true if this is deliberate", verb));
    }
    if cmd.contains(|c| matches!(c, ';' | '&' | '|' | '<' | '>' | '`')) || cmd.contains("$(") {
        return Err("compound shell syntax needs dangerously_raw:true".to_string());
    }
    Ok(())
}

fn pkg_ok(s: &str) -> bool {
    !s.is_empty() && s.len() <= 200 && s.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '.')
}

fn route_ok(s: &str) -> bool {
    let t = s.trim_matches('/');
    !t.is_empty() && t.split('/').all(|seg| !seg.is_empty() && seg.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-')) && s.len() <= 200
}

fn plain_ok(s: &str) -> bool {
    !s.is_empty() && s.chars().all(|c| c.is_alphanumeric() || " .,:/@()[]_-".contains(c))
}

/// The manifest app a query names: an exact id or package, else a unique substring of either. Err names the live choices.
pub fn resolve_app<'a>(apps: &'a [App], q: &str) -> Result<&'a App, String> {
    let q = q.trim();
    if let Some(a) = apps.iter().find(|a| a.id == q || a.package == q) {
        return Ok(a);
    }
    let low = q.to_lowercase();
    let hits: Vec<&App> = apps.iter().filter(|a| !low.is_empty() && (a.id.to_lowercase().contains(&low) || a.package.to_lowercase().contains(&low))).collect();
    match hits.len() {
        1 => Ok(hits[0]),
        0 => Err(format!("{} is not an app of the fleet manifest", q)),
        _ => Err(format!("\"{}\" is ambiguous: {}", q, hits.iter().map(|a| a.id.as_str()).collect::<Vec<_>>().join(", "))),
    }
}

/// An applicationId for a privileged op: a full id as given, else the manifest app the query names (the app need not be alive).
pub fn pkg_of(apps: &[App], q: &str) -> Result<String, String> {
    let q = q.trim();
    if q.contains('.') && pkg_ok(q) {
        return Ok(q.to_string());
    }
    resolve_app(apps, q).map(|a| a.package.clone())
}

/// The shell command of the system logcat, whole device or one app's uid slice (the router's logcatFullCmd).
pub fn logcat_full_cmd(n: u32, pkg: Option<&str>, filter: Option<&str>) -> Result<String, String> {
    let mut cmd = match pkg {
        Some(p) => format!("u=$(cmd package list packages -U {} | head -1 | sed 's/.*uid://'); logcat -d -t {} --uid=$u", p, n),
        None => format!("logcat -d -t {}", n),
    };
    if let Some(f) = filter.filter(|f| !f.is_empty()) {
        if !plain_ok(f) {
            return Err("filter: plain text only".to_string());
        }
        cmd.push_str(&format!(" | grep -F {}", serde_json::to_string(f).unwrap_or_default()));
    }
    Ok(cmd)
}

fn input_ok(gesture: &str, args: &str) -> bool {
    match gesture {
        "keyevent" => !args.is_empty() && args.chars().all(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || c == '_'),
        "text" => !args.is_empty() && args.chars().all(|c| c.is_ascii_alphanumeric() || c == '_' || " .,:/@-".contains(c)),
        "tap" | "swipe" | "longpress" => !args.is_empty() && args.chars().all(|c| c.is_ascii_digit() || c == ' '),
        _ => false,
    }
}

fn q(k: &str, v: impl ToString) -> (String, String) {
    (k.to_string(), v.to_string())
}

/// The plan of one call, or why its arguments are refused. Pure.
pub fn plan(tool: &str, a: &Value, apps: &[App]) -> Result<Plan, String> {
    let s = |k: &str| a[k].as_str().map(str::to_string);
    let need = |k: &str| s(k).filter(|v| !v.trim().is_empty()).ok_or(format!("{} is required", k));
    let gw = |app: &str, op: &str, query: Vec<(String, String)>| -> Result<Plan, String> {
        let app = resolve_app(apps, app)?;
        Ok(Plan::Gateway { path: format!("/app/{}/api/{}", app.package, op), query })
    };
    match tool {
        "peers.apps" => Ok(Plan::Roster),
        "peers.logcat" => {
            let app = resolve_app(apps, &need("app")?)?;
            let mut query = vec![q("method", "logs")];
            if let Some(n) = a["lines"].as_f64() {
                query.push(q("n", n.clamp(1.0, 2000.0) as u32));
            }
            Ok(Plan::Ipc { path: format!("/ipc/{}/logs", app.package), query })
        }
        "peers.crashes" => Ok(Plan::Ipc { path: format!("/ipc/{}/logs", resolve_app(apps, &need("app")?)?.package), query: vec![q("method", "crashes")] }),
        "peers.docs" => gw(&need("app")?, "docs", vec![]),
        "peers.wake" => {
            let target = need("target")?;
            if !pkg_ok(&target) {
                return Err(format!("not an applicationId: {}", target));
            }
            gw(&need("app")?, "fleet/wake", vec![q("pkg", target)])
        }
        "peers.call" => {
            let path = need("path")?;
            if !route_ok(&path) {
                return Err(format!("bad route \"{}\": letters, digits, _ and - only", path));
            }
            let query = a["params"].as_object().map(|o| o.iter().filter_map(|(k, v)| v.as_str().map(|v| q(k, v))).collect()).unwrap_or_default();
            gw(&need("app")?, path.trim_matches('/'), query)
        }
        "peers.shell" => {
            let cmd = need("cmd")?;
            if cmd.len() > 2000 {
                return Err("cmd is longer than 2000 characters".to_string());
            }
            check_shell(&cmd, a["dangerously_raw"].as_bool() == Some(true))?;
            Ok(Plan::Exec { cmd, timeout_s: a["timeout"].as_u64().unwrap_or(30).clamp(5, 120) as u32 })
        }
        "peers.logcat_full" => {
            let n = a["lines"].as_u64().unwrap_or(500).clamp(1, 20000) as u32;
            let pkg = match s("app").filter(|v| !v.is_empty()) { Some(v) => Some(pkg_of(apps, &v)?), None => None };
            Ok(Plan::Exec { cmd: logcat_full_cmd(n, pkg.as_deref(), s("filter").as_deref())?, timeout_s: 60 })
        }
        "peers.grant" => {
            let perm = need("permission")?;
            if !pkg_ok(&perm) {
                return Err("permission must be letters, digits, _ and .".to_string());
            }
            let pkg = pkg_of(apps, &need("app")?)?;
            Ok(Plan::Exec { cmd: format!("pm {} {} {}", if a["revoke"].as_bool() == Some(true) { "revoke" } else { "grant" }, pkg, perm), timeout_s: 30 })
        }
        "peers.force_stop" => Ok(Plan::Exec { cmd: format!("am force-stop {}", pkg_of(apps, &need("app")?)?), timeout_s: 30 }),
        "peers.input" => {
            let (g, args) = (need("gesture")?, need("args")?);
            if args.len() > 120 || !input_ok(&g, &args) {
                return Err(format!("args do not look like {} arguments", g));
            }
            // `input` has no long press: a swipe that stays on one point for the duration is one
            let cmd = match (g.as_str(), args.split_whitespace().collect::<Vec<_>>().as_slice()) {
                ("longpress", [x, y]) => format!("input swipe {x} {y} {x} {y} 700"),
                ("longpress", [x, y, ms]) => format!("input swipe {x} {y} {x} {y} {ms}"),
                ("longpress", _) => return Err("args do not look like longpress arguments".to_string()),
                _ => format!("input {} {}", g, args),
            };
            Ok(Plan::Exec { cmd, timeout_s: 20 })
        }
        "peers.screencap" => Ok(Plan::Exec { cmd: "f=/sdcard/Download/screencap-$(date +%Y%m%d-%H%M%S).png; screencap -p \"$f\" && echo \"$f\"".to_string(), timeout_s: 30 }),
        "peers.adb_pair" => {
            let (host, code) = (need("host")?, need("code")?);
            let port = a["port"].as_u64().filter(|p| (1..=65535).contains(p)).ok_or("port must be 1..65535")?;
            if !host.chars().all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == ':') || code.len() != 6 || !code.chars().all(|c| c.is_ascii_digit()) {
                return Err("host must be an address and code the 6-digit pairing code".to_string());
            }
            Ok(Plan::Gateway { path: "/api/adb/pair".into(), query: vec![q("host", host), q("port", port), q("code", code)] })
        }
        "peers.adb_autoconnect" => Ok(Plan::Gateway { path: "/api/adb/autoconnect".into(), query: vec![] }),
        "peers.adb_status" => Ok(Plan::Chain(vec![
            Plan::Gateway { path: "/api/adb/status".into(), query: vec![] },
            Plan::Gateway { path: "/api/adb/server-command".into(), query: vec![] },
        ])),
        _ => Err(format!("unknown tool {}", tool)),
    }
}

/// The roster text: one line per manifest app.
pub fn roster(apps: &[App]) -> String {
    apps.iter().map(|a| format!("{} @ {}", a.id, a.package)).collect::<Vec<_>>().join("\n")
}

/// GET `path` on the SuperApp's loopback debug gateway with the fleet token (plain HTTP/1.1 over a socket; loopback, short timeouts).
pub fn gateway_get(path: &str, query: &[(String, String)], token: Option<&str>, timeout_s: u64) -> Result<String, String> {
    use std::io::{Read, Write};
    let enc = |s: &str| s.bytes().map(|b| if b.is_ascii_alphanumeric() || b"-_.~".contains(&b) { (b as char).to_string() } else { format!("%{:02X}", b) }).collect::<String>();
    let qs = query.iter().map(|(k, v)| format!("{}={}", enc(k), enc(v))).collect::<Vec<_>>().join("&");
    let mut s = std::net::TcpStream::connect_timeout(&std::net::SocketAddr::from(([127, 0, 0, 1], GATEWAY_PORT)), std::time::Duration::from_secs(2))
        .map_err(|e| format!("the SuperApp debug gateway :{} is not answering ({})", GATEWAY_PORT, e))?;
    let _ = s.set_read_timeout(Some(std::time::Duration::from_secs(timeout_s)));
    let auth = token.filter(|t| !t.is_empty()).map(|t| format!("Authorization: Bearer {}\r\n", t)).unwrap_or_default();
    let req = format!("GET {}{}{} HTTP/1.1\r\nHost: 127.0.0.1\r\n{}Connection: close\r\n\r\n", path, if qs.is_empty() { "" } else { "?" }, qs, auth);
    s.write_all(req.as_bytes()).map_err(|e| e.to_string())?;
    let mut raw = Vec::new();
    s.read_to_end(&mut raw).map_err(|e| format!("the gateway read failed ({})", e))?;
    let text = String::from_utf8_lossy(&raw).to_string();
    let (head, body) = text.split_once("\r\n\r\n").unwrap_or((&text, ""));
    let status: u16 = head.split_whitespace().nth(1).and_then(|c| c.parse().ok()).unwrap_or(0);
    if (200..300).contains(&status) { Ok(body.to_string()) } else { Err(format!("the SuperApp gateway answered {}: {}", status, body.chars().take(200).collect::<String>())) }
}

/// Run one tool. `ipc` runs a request through this listener's own router; `gw` reads the SuperApp's gateway. Ok = (text, is_error).
pub fn run(tool: &str, a: &Value, apps: &[App], ipc: &dyn Fn(&str, &str, &[(String, String)], Vec<u8>) -> (u16, String), gw: &dyn Fn(&str, &[(String, String)]) -> Result<String, String>) -> Result<(String, bool), String> {
    fn exec(p: &Plan, ipc: &dyn Fn(&str, &str, &[(String, String)], Vec<u8>) -> (u16, String), gw: &dyn Fn(&str, &[(String, String)]) -> Result<String, String>, apps: &[App]) -> (String, bool) {
        match p {
            Plan::Roster => (roster(apps), false),
            Plan::Ipc { path, query } => { let (st, t) = ipc("GET", path, query, Vec::new()); (t, st >= 400) }
            Plan::Exec { cmd, timeout_s } => {
                let body = json!({"cmd": cmd, "timeoutMs": (*timeout_s as u64) * 1000}).to_string().into_bytes();
                let (st, t) = ipc("POST", "/ipc/adb-owner/exec", &[], body);
                (if st >= 400 { format!("{}\n{}", NEEDS_ADB, t) } else { t }, st >= 400)
            }
            Plan::Gateway { path, query } => {
                let mut r = gw(path, query);
                // #2272 refused = Android stopped the SuperApp process: its log provider starts it, then ask once more.
                if r.as_ref().err().is_some_and(|e| e.contains("is not answering")) {
                    ipc("GET", &format!("/ipc/{}/logs", GATEWAY_PKG), &[q("method", "meta")], Vec::new());
                    for _ in 0..5 {
                        std::thread::sleep(std::time::Duration::from_millis(600));
                        r = gw(path, query);
                        if !r.as_ref().err().is_some_and(|e| e.contains("is not answering")) {
                            break;
                        }
                    }
                }
                match r { Ok(t) => (t, false), Err(e) => (e, true) }
            }
            Plan::Chain(steps) => {
                let mut out = Vec::new();
                let mut err = false;
                for (i, s) in steps.iter().enumerate() {
                    let (t, e) = exec(s, ipc, gw, apps);
                    if i == 0 { err = e; out.push(t); } else if !e { out.push(format!("bootstrap (run once per boot if the channel is down):\n{}", t)); }
                }
                (out.join("\n\n"), err)
            }
        }
    }
    let p = plan(tool, a, apps)?;
    Ok(exec(&p, ipc, gw, apps))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn apps() -> Vec<App> {
        vec![
            App { id: "ac_cloud-mail".into(), name: "Mail".into(), package: "com.diegonmarcos.comms.mail".into(), engines: vec![] },
            App { id: "ac_cloud-calc".into(), name: "Calc".into(), package: "com.diegonmarcos.calc".into(), engines: vec![] },
        ]
    }

    #[test]
    fn every_router_phone_tool_name_maps_to_a_served_tool() {
        let served = crate::meshmcp::tool_names();
        for t in ROUTER_TOOLS {
            assert!(served.contains(&t), "the router sends {} but the mesh MCP does not serve it", t);
            assert!(TOOLS.iter().any(|x| x.0 == t));
        }
        assert_eq!(names().len(), ROUTER_TOOLS.len(), "no tool served that the router does not know");
    }

    #[test]
    fn every_tool_plans_with_valid_arguments() {
        let a = apps();
        let cases: Vec<(&str, Value)> = vec![
            ("peers.apps", json!({})), ("peers.logcat", json!({"app": "mail", "lines": 50})), ("peers.crashes", json!({"app": "calc"})),
            ("peers.docs", json!({"app": "mail"})), ("peers.wake", json!({"app": "mail", "target": "com.diegonmarcos.calc"})),
            ("peers.call", json!({"app": "mail", "path": "news/latest", "params": {"n": "3"}})), ("peers.shell", json!({"cmd": "pm list packages"})),
            ("peers.logcat_full", json!({"app": "com.diegonmarcos.calc", "lines": 10, "filter": "boom"})),
            ("peers.grant", json!({"app": "mail", "permission": "android.permission.READ_LOGS"})), ("peers.force_stop", json!({"app": "calc"})),
            ("peers.input", json!({"gesture": "tap", "args": "10 20"})), ("peers.screencap", json!({})),
            ("peers.adb_pair", json!({"host": "192.168.1.5", "port": 37000, "code": "123456"})), ("peers.adb_autoconnect", json!({})), ("peers.adb_status", json!({})),
        ];
        assert_eq!(cases.len(), TOOLS.len());
        for (t, args) in cases {
            assert!(plan(t, &args, &a).is_ok(), "{} {:?}", t, plan(t, &args, &a));
        }
        assert!(plan("peers.nope", &json!({}), &a).is_err());
    }

    #[test]
    fn the_shell_keeps_the_routers_allowlist_and_the_arguments_are_typed() {
        assert!(check_shell("pm grant x y", false).is_ok());
        assert!(check_shell("rm -rf /sdcard", false).is_err());
        assert!(check_shell("ls; id", false).is_err());
        assert!(check_shell("ls $(id)", false).is_err());
        assert!(check_shell("rm -rf /sdcard/x", true).is_ok());
        let a = apps();
        assert!(plan("peers.shell", &json!({"cmd": "rm x"}), &a).is_err());
        assert!(plan("peers.input", &json!({"gesture": "tap", "args": "1; reboot"}), &a).is_err());
        assert!(plan("peers.grant", &json!({"app": "mail", "permission": "x; reboot"}), &a).is_err());
        assert!(plan("peers.call", &json!({"app": "mail", "path": "../x"}), &a).is_err());
        assert!(plan("peers.logcat_full", &json!({"filter": "a;b"}), &a).is_err());
        assert_eq!(plan("peers.force_stop", &json!({"app": "calc"}), &a), Ok(Plan::Exec { cmd: "am force-stop com.diegonmarcos.calc".into(), timeout_s: 30 }));
    }

    #[test]
    fn tools_go_to_the_existing_implementations() {
        let a = apps();
        assert_eq!(plan("peers.logcat", &json!({"app": "mail"}), &a), Ok(Plan::Ipc { path: "/ipc/com.diegonmarcos.comms.mail/logs".into(), query: vec![q("method", "logs")] }));
        assert!(matches!(plan("peers.shell", &json!({"cmd": "id"}), &a), Ok(Plan::Exec { .. })), "the shell broker");
        assert!(matches!(plan("peers.docs", &json!({"app": "mail"}), &a), Ok(Plan::Gateway { .. })), "the SuperApp gateway");
        assert!(resolve_app(&a, "com").is_err(), "ambiguous");
    }

    #[test]
    fn run_forwards_and_marks_failures() {
        let a = apps();
        let ipc = |m: &str, p: &str, _q: &[(String, String)], b: Vec<u8>| (200u16, format!("{} {} {}", m, p, b.len()));
        let gw_ok = |p: &str, _q: &[(String, String)]| Ok::<String, String>(format!("gw {}", p));
        let (t, e) = run("peers.shell", &json!({"cmd": "id"}), &a, &ipc, &gw_ok).unwrap();
        assert!(t.starts_with("POST /ipc/adb-owner/exec") && !e);
        let gw_bad = |_: &str, _: &[(String, String)]| Err::<String, String>("down".into());
        assert_eq!(run("peers.docs", &json!({"app": "mail"}), &a, &ipc, &gw_bad).unwrap(), ("down".to_string(), true));
        let (t, _) = run("peers.adb_status", &json!({}), &a, &ipc, &gw_ok).unwrap();
        assert!(t.contains("gw /api/adb/status") && t.contains("bootstrap"));
        assert!(run("peers.apps", &json!({}), &a, &ipc, &gw_ok).unwrap().0.contains("ac_cloud-mail @ com.diegonmarcos.comms.mail"));
    }

    #[test]
    fn a_refused_gateway_wakes_the_superapp_and_asks_again_and_a_dead_shell_says_needs_adb() {
        let a = apps();
        let woke = std::cell::RefCell::new(Vec::new());
        let ipc = |_: &str, p: &str, _: &[(String, String)], _: Vec<u8>| {
            woke.borrow_mut().push(p.to_string());
            (409u16, "needs_arm".to_string())
        };
        let n = std::cell::Cell::new(0);
        let gw = |_: &str, _: &[(String, String)]| {
            n.set(n.get() + 1);
            if n.get() == 1 { Err("the SuperApp debug gateway :38080 is not answering (refused)".to_string()) } else { Ok("up".to_string()) }
        };
        assert_eq!(run("peers.docs", &json!({"app": "mail"}), &a, &ipc, &gw).unwrap(), ("up".to_string(), false));
        assert_eq!(woke.borrow().as_slice(), ["/ipc/com.diegonmarcos.superapp/logs"]);
        let (t, e) = run("peers.screencap", &json!({}), &a, &ipc, &gw).unwrap();
        assert!(e && t.starts_with("needs ADB") && t.contains("needs_arm"));
    }
}
