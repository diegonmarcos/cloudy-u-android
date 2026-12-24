//! THE APP SHELL: the pages around the shared web server. Five bottom tabs (Pages, API, Home, SSHd, ADB Shell; #1677 Configs is the top bar's gear), the
//! link chooser (Open in browser / Open embedded) and their JSON, all under the one prefix `/__app__/`.
//!
//! The file view itself is NOT here (and no longer embedded in the SSHd tab); `/` is the shared fleet-webserver (the Linux
//! my-webserver UI, byte for byte); this module never answers a path outside [`PREFIX`], so the drive's own
//! routes stay exactly the shared server's. Every path this module answers is a row of [`ROUTES`] and dispatch
//! is a walk over that table, so "served" and "declared" are the same list; the Pages and API tabs render
//! `/__app__/api/routes`, which is this table serialised, and the bottom nav is its `tab` rows.

use crate::{about, crashes, engines, served, serving, sub, Ctx};
use fleet_webserver::http::{self, Req, Resp};
use fleet_webserver::render::jstr;

pub const PREFIX: &str = "/__app__";

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Kind {
    Page,
    Api,
}

pub struct Route {
    pub kind: Kind,
    pub path: &'static str,
    /// Bottom-nav caption when this page is one of the tabs.
    pub tab: Option<&'static str>,
    /// The row also answers POST (guarded: JSON body, x-c3-write header, allowed origin).
    pub post: bool,
    pub summary: &'static str,
    pub handler: fn(&Ctx, &Req) -> Resp,
}

pub const ROUTES: &[Route] = &[
    Route { kind: Kind::Page, path: "/__app__", tab: None, post: false, summary: "The app shell, opened on the Home tab", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/pages", tab: Some("Pages"), post: false, summary: "Every served page of the phone by port and by private DNS name, and every page this app serves, read from its own route table", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/api", tab: Some("API"), post: false, summary: "Every API route of this app shell, read from its own route table", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/home", tab: Some("Home"), post: false, summary: "About this phone: device, kernel, CPU, memory, storage, battery, network", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/sshd", tab: Some("SSHd"), post: false, summary: "The SSH-door manager: every fleet SSH door with live state, engine, port, auth, sessions and Start / Stop, a per-port Mesh-only switch and the Keep alive On/Off with its live state", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/files", tab: None, post: false, summary: "The old Files tab: the shell sends it to the SSHd tab", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/configs", tab: Some("Configs"), post: false, summary: "About (ports, DNS names, versions), Engines (every renderer and feature) and Links (what a tapped link does)", handler: page_shell },
    Route { kind: Kind::Page, path: "/__app__/tab/adb-shell", tab: Some("ADB Shell"), post: false, summary: "#1677 the bottom nav's ADB Shell tab: opens the Cloud SuperApp's ADB Shell page (its launcher intent with the declared page extra, build.json::adb_shell); a clear message when the SuperApp is not installed. Configs moved to the top bar's gear", handler: page_shell },
    Route { kind: Kind::Api, path: "/__app__/api/routes", tab: None, post: false, summary: "This route table as JSON: kind, path, tab, summary", handler: api_routes },
    Route { kind: Kind::Api, path: "/__app__/api/topology", tab: None, post: false, summary: "The MCP -> API -> IPC topology as one graph: nodes by layer, edges, and one row per route with method, auth, summary and status (data/mcp-catalogue.json + data/api-ipc-map.json + build.json::api.ipc)", handler: crate::topology::api_topology },
    Route { kind: Kind::Api, path: "/__app__/api/config", tab: None, post: false, summary: "Effective configuration: bind, port, root, methods, route counts", handler: api_config },
    Route { kind: Kind::Api, path: "/__app__/api/serving", tab: None, post: false, summary: "The served ports and their private DNS names, whether each answers now, the DNS server and the versions", handler: api_serving },
    Route { kind: Kind::Api, path: "/__app__/api/engines", tab: None, post: false, summary: "Every render and feature engine of the web server, read-only", handler: api_engines },
    Route { kind: Kind::Api, path: "/__app__/api/about", tab: None, post: false, summary: "About this phone: macro groups of sections of rows, the Configs > About shape (what the Home tab renders)", handler: api_about },
    Route { kind: Kind::Api, path: "/__app__/api/links", tab: None, post: false, summary: "The link-open declaration: link types, the choices each offers, whether a choice can be remembered", handler: api_links },
    Route { kind: Kind::Page, path: "/__app__/crashes", tab: None, post: false, summary: "Every fleet app's crashes reported to this phone (libs:core's local sink), grouped by app, newest first", handler: crashes::page },
    Route { kind: Kind::Api, path: "/__app__/api/crashes", tab: None, post: true, summary: "GET the crash reports as JSON (?app=<package>); POST one {app, time_ms, trace, phase, version, device}: libs:core's local sink, works offline", handler: crashes_api },
    Route { kind: Kind::Api, path: "/__app__/api/subpages", tab: None, post: false, summary: "The sub-pages of the API and Pages tabs (build.json::subpages): tab, id, label and the route that answers each", handler: sub::subpages },
    Route { kind: Kind::Api, path: "/__app__/api/sub/api-mcp", tab: None, post: false, summary: "API > MCP: the MCP tools that act on this phone, from the generated catalogue: tool, server, auth", handler: sub::api_mcp },
    Route { kind: Kind::Api, path: "/__app__/api/access", tab: None, post: false, summary: "The device access model (data/fleet/device-access.json, compiled in): this phone's MCP doors and tools, each app's API routes and IPC routes; the one model Cloud Store > Access draws too", handler: sub::api_access },
    Route { kind: Kind::Api, path: "/__app__/api/sub/api-mesh", tab: None, post: false, summary: "API > Mesh Endpoints: this phone's mesh listener (/logs/<app>, bearer, mesh peers only)", handler: sub::api_mesh },
    Route { kind: Kind::Api, path: "/__app__/api/sub/api-auth", tab: None, post: false, summary: "API > Auth (#2001): every auth layer of the API, declared on/off and its REAL enforcement state, with the connected users (data/auth-layers.json)", handler: crate::auth::api_page },
    Route { kind: Kind::Api, path: "/__app__/api/sub/sshd-auth", tab: None, post: false, summary: "SSHd > Auth (#2001): every auth layer of the sshd, declared on/off and its REAL enforcement state, with the connected users", handler: crate::auth::sshd_page },
    Route { kind: Kind::Api, path: "/__app__/api/auth", tab: None, post: true, summary: "GET the auth layers of both services (no secret value); POST {service, layer, on?, setting?, value?, confirm?}: one gated change (turning a protective layer off needs confirm)", handler: crate::auth::api_auth },
    Route { kind: Kind::Api, path: "/__app__/api/auth/reveal", tab: None, post: true, summary: "POST {service, layer, setting, confirm}: the value of one secret, from the live server or the private store, for the owner's UI only", handler: crate::auth::api_auth_reveal },
    Route { kind: Kind::Api, path: "/__app__/api/auth/users", tab: None, post: false, summary: "GET ?service=api|sshd: the connected users (who, auth layer, peer, since) from the server's real sessions", handler: crate::auth::api_auth_users },
    Route { kind: Kind::Api, path: "/__app__/api/sub/api-apps", tab: None, post: false, summary: "API > Apps Endpoints: each app's loopback debug API and its port", handler: sub::api_apps },
    Route { kind: Kind::Api, path: "/__app__/api/sub/api-ipc", tab: None, post: false, summary: "API > Apps IPC: each app's IPC endpoints, derived from the fleet manifest", handler: sub::api_ipc },
    Route { kind: Kind::Api, path: "/__app__/api/sub/pages-drive", tab: None, post: false, summary: "Pages > Drive: the pages of Emulated storage and of Cloud-Drive's served mode", handler: sub::page_drive },
    Route { kind: Kind::Api, path: "/__app__/api/sub/pages-terminals", tab: None, post: false, summary: "Pages > Terminals: each terminal app's ~/home as a servable root", handler: sub::page_terminals },
    Route { kind: Kind::Api, path: "/__app__/api/sub/pages-repos", tab: None, post: false, summary: "Pages > Repos: the repo sites, their ports and state, and the add form", handler: sub::page_repos },
    Route { kind: Kind::Api, path: "/__app__/api/sub/pages-git", tab: None, post: false, summary: "Pages > Git Sites: repositories served directly over this webserver (front-html, git-repos-master and the other declared Termux git-area repos, plus the auto-discovered local git repos), each one-click served and rendered (md + html) through the repos host", handler: sub::page_git },
    Route { kind: Kind::Api, path: "/__app__/api/roots", tab: None, post: false, summary: "#1677 Pages > All | File Explorer | Pages: every root declared in build.json::roots with its mode (explorer | pages), source, live status (ready | missing | offline | no_access | error), reason, clone command, Start app and Configs > Perms routes", handler: crate::roots::api_roots },
    Route { kind: Kind::Api, path: "/__app__/api/roots/ls", tab: None, post: false, summary: "#1677 GET ?root=<id>&path=<rel>: one folder of a root (folders first), always 200 with a status and reason (the File Explorer tree)", handler: crate::roots::api_ls },
    Route { kind: Kind::Page, path: "/__app__/root", tab: None, post: false, summary: "#1677 /__app__/root/<id>/<path>: a root's file, rendered (md & html) through the repos serving paths; a Pages root's folder opens its index, links stay inside the root", handler: crate::roots::serve },
    Route { kind: Kind::Api, path: "/__app__/api/adb-shell", tab: None, post: true, summary: "#1677 GET the declared ADB Shell deep link (SuperApp package, extra, value); POST {} opens the SuperApp's ADB Shell page through the Android bridge, 502 with missing:true when the SuperApp is not installed", handler: crate::roots::api_adb_shell },
    Route { kind: Kind::Api, path: "/__app__/api/repos", tab: None, post: true, summary: "GET the repo entries; POST {op: add|remove|start|stop, ...}: the Repos store and its sites (loopback or mesh, never public)", handler: sub::api_repos },
    Route { kind: Kind::Api, path: "/__app__/api/repos/discover", tab: None, post: false, summary: "GET ?source=<id>: the git repositories a Repos source holds", handler: sub::api_discover },
    Route { kind: Kind::Api, path: "/__app__/api/served", tab: None, post: true, summary: "GET the Pages tab: every served page (declared, user-added, adopted) with status, metadata, source and links, the add form and the undeclared-pages scan; POST {op: start|stop|start_app|rescan|declare|forget|stop_undeclared, ...}", handler: served::api_served },
    Route { kind: Kind::Api, path: "/__app__/api/power", tab: None, post: true, summary: "GET the master controls and the live state (running, ports, sites); POST {server?, keep_alive?, svc_pages?, svc_api?, svc_sshd?, restart?, ssh_door?} sets Server ON/OFF (master), Keep alive ON/OFF, each service's own enable flag (the others keep serving), a server restart and the SSH door's own switch (true, false, or null to follow Keep alive) (build.json::power, ::ssh_doors)", handler: api_power },
    Route { kind: Kind::Api, path: "/__app__/api/sshd", tab: None, post: true, summary: "GET every SSH door, probed live (declared in build.json::ssh_doors); POST {door, op: start|stop|follow} starts or stops the supervised door (the nix-on-droid mesh sshd) or this app's own hosted sshd (webserver, :8025, ON by default) or hands it back to its default; POST {door?, mesh_only: true|false|null} sets that port's SSH reachable over the mesh VPN only (default ON, one switch per port) and re-applies it to a running door", handler: api_sshd },
    Route { kind: Kind::Api, path: "/__app__/api/exposure", tab: None, post: true, summary: "#2156 GET how each service is exposed right now (local, mesh without auth, mesh with bearer, web with auth, web without auth), read from the real listeners (a connect and an unauthenticated request per address of the phone); POST {service, mode, confirm?} persists the mode, rebinds and answers the re-read (web without auth needs confirm \"web-without-auth\")", handler: crate::exposure::api_exposure },
    Route { kind: Kind::Api, path: "/__app__/api/open", tab: None, post: true, summary: "POST {url} or {id,via:name|ip}: hand an http(s) link to cloud-browser", handler: api_open },
    Route { kind: Kind::Api, path: "/__app__/api/launch", tab: None, post: true, summary: "POST {target: superapp|browser}: launch a declared fleet app's MAIN/LAUNCHER activity through the Android bridge (the X-Ray Device page's Start Superapp). Only the packages declared in build.json (the SuperApp bridge package, the browser opener package) may be launched", handler: api_launch },
    Route { kind: Kind::Api, path: "/__app__/api/configs-open", tab: None, post: true, summary: "POST {page: general|notifications|agents|cache|perms|logcat|xray|remote|about}: open that tab of the shared native Configs screen (the fleet tail after the | of the Configs strip) through the Android bridge", handler: api_configs_open },
];

/// #1677 the tab pages drawn in the TOP bar (its gear), not in the bottom nav: Configs, reached the fleet-default way.
pub const TOP_BAR: &[&str] = &["/__app__/tab/configs"];

/// Exact match over the table (a trailing slash is noise); `/__app__/root/<id>/<path>` is the one prefix row (roots.rs).
pub fn find(path: &str) -> Option<&'static Route> {
    let p = path.trim_end_matches('/');
    if p.starts_with("/__app__/root/") {
        return ROUTES.iter().find(|r| r.path == crate::roots::RAW);
    }
    ROUTES.iter().find(|r| r.path == p)
}

/// Refuse a table that cannot be dispatched unambiguously.
pub fn check_table() -> Result<(), String> {
    let mut seen = std::collections::HashSet::new();
    for r in ROUTES {
        if !seen.insert(r.path) {
            return Err(format!("route {} is declared twice", r.path));
        }
        if r.path != PREFIX && !r.path.starts_with("/__app__/") {
            return Err(format!("route {} is outside {}", r.path, PREFIX));
        }
        if r.tab.is_some() && (r.kind != Kind::Page || !r.path.starts_with("/__app__/tab/")) {
            return Err(format!("route {} carries a tab caption but is not a /__app__/tab/ page", r.path));
        }
        if r.path.starts_with("/__app__/tab/") && r.tab.is_none() {
            return Err(format!("tab page {} has no tab caption", r.path));
        }
        if r.post && r.kind != Kind::Api {
            return Err(format!("route {} answers POST but is not an API route", r.path));
        }
    }
    // #1490 every declared sub-page has a route and every sub-page route is declared: one list.
    let declared: Vec<String> = crate::apis::build()["subpages"].as_array().map(|a| a.iter().filter_map(|p| p["route"].as_str().map(str::to_string)).collect()).unwrap_or_default();
    for d in &declared {
        if !ROUTES.iter().any(|r| r.path == d) {
            return Err(format!("build.json::subpages names {} but no route answers it", d));
        }
    }
    for r in ROUTES.iter().filter(|r| r.path.starts_with("/__app__/api/sub/")) {
        if !declared.iter().any(|d| d == r.path) {
            return Err(format!("route {} is a sub-page but build.json::subpages does not declare it", r.path));
        }
    }
    if !ROUTES.iter().any(|r| r.tab.is_some()) {
        return Err("no route is a tab; the shell would have no bottom nav".to_string());
    }
    Ok(())
}

pub fn routes_json() -> String {
    routes_json_of(ROUTES.iter())
}

/// Serialise any sequence of rows; the tests feed it the table with a row planted and a row removed.
pub fn routes_json_of<'a, I: Iterator<Item = &'a Route>>(rows: I) -> String {
    let rows: Vec<String> = rows
        .map(|r| {
            format!(
                "{{\"kind\":{},\"path\":{},\"tab\":{},\"nav\":{},\"summary\":{}}}",
                jstr(match r.kind { Kind::Page => "page", Kind::Api => "api" }),
                jstr(r.path),
                match r.tab { Some(t) => jstr(t), None => "null".to_string() },
                match r.tab { Some(_) if TOP_BAR.contains(&r.path) => jstr("top"), Some(_) => jstr("bottom"), None => "null".to_string() },
                jstr(r.summary)
            )
        })
        .collect();
    format!("[{}]", rows.join(","))
}

fn jerr(status: u16, msg: &str) -> Resp {
    Resp::json(status, format!("{{\"error\":{}}}", jstr(msg)))
}

/// Answer a request under [`PREFIX`]; None for any other path (the caller hands those to the shared server).
pub fn handle(ctx: &Ctx, req: &Req, allowed_host: &dyn Fn(&str) -> bool) -> Option<Resp> {
    let p = req.path.trim_end_matches('/');
    if p != PREFIX && !p.starts_with("/__app__/") {
        return None;
    }
    if let Some(h) = req.header("host") {
        if !allowed_host(&http::host_of(h)) {
            return Some(Resp::text(403, "Forbidden host: this server answers 127.0.0.1, localhost and its four private names"));
        }
    }
    let route = match find(&req.path) {
        Some(r) => r,
        None => return Some(Resp::text(404, "Not found")),
    };
    let is_read = req.method == "GET" || req.method == "HEAD";
    if !is_read && !(req.method == "POST" && route.post) {
        return Some(Resp::text(405, "method not allowed").with("allow", if route.post { "GET, HEAD, POST" } else { "GET, HEAD" }));
    }
    if req.method == "POST" {
        // A page on another origin can fire a form POST at 127.0.0.1. A custom header forces a CORS preflight this
        // server never grants, and a JSON content type cannot come from a plain <form>.
        if req.header("x-c3-write") != Some("1") {
            return Some(Resp::text(403, "missing x-c3-write header"));
        }
        if !req.header("content-type").unwrap_or("").to_ascii_lowercase().starts_with("application/json") {
            return Some(Resp::text(403, "content-type must be application/json"));
        }
        if let Some(o) = req.header("origin") {
            if !allowed_host(&http::host_of(o)) {
                return Some(Resp::text(403, "origin not allowed"));
            }
        }
    }
    Some((route.handler)(ctx, req))
}

const SHELL: &str = include_str!("../ui/shell.html");

fn page_shell(_ctx: &Ctx, _req: &Req) -> Resp {
    Resp::html(SHELL.to_string())
}

fn api_routes(_ctx: &Ctx, _req: &Req) -> Resp {
    Resp::json(200, routes_json())
}

fn api_serving(_ctx: &Ctx, _req: &Req) -> Resp {
    Resp::json(200, serving::json(true))
}

/// #1502 the master controls: GET the state, POST {server?, keep_alive?} (either may be omitted) and get the new state.
fn api_power(_ctx: &Ctx, req: &Req) -> Resp {
    if req.method == "POST" {
        let body: serde_json::Value = match serde_json::from_slice(&req.body) {
            Ok(v) => v,
            Err(_) => return jerr(400, "the body must be JSON"),
        };
        let cur = crate::power::current().sw;
        let want = |k: &str, d: bool| match &body[k] {
            serde_json::Value::Null => Ok(d),
            serde_json::Value::Bool(b) => Ok(*b),
            _ => Err(format!("{} must be true or false", k)),
        };
        // The SSH door's own switch (door.rs): true / false is the owner's choice (acts now), null hands it back to Keep alive.
        let door_op = match &body["ssh_door"] {
            serde_json::Value::Bool(true) => Some("start"),
            serde_json::Value::Bool(false) => Some("stop"),
            _ if body.get("ssh_door").map(|v| v.is_null()).unwrap_or(false) => Some("follow"),
            serde_json::Value::Null => None,
            _ => return jerr(400, "ssh_door must be true, false or null"),
        };
        // #1836 the per-service enable flags: persisted before the switches are applied, so a Start that also turns Server ON binds only
        // the enabled services.
        let mut flagged = false;
        for s in crate::power::Service::ALL {
            let k = format!("svc_{}", s.name());
            match &body[k.as_str()] {
                serde_json::Value::Null => {}
                serde_json::Value::Bool(b) => {
                    crate::power::set_service(s, *b);
                    flagged = true;
                }
                _ => return jerr(400, &format!("{} must be true or false", k)),
            }
        }
        let sw = match (want("server", cur.server), want("keep_alive", cur.keep_alive)) {
            (Ok(server), Ok(keep_alive)) => crate::power::Switches { server, keep_alive },
            (Err(e), _) | (_, Err(e)) => return jerr(400, &e),
        };
        let restart = body["restart"] == true;
        let res = if restart { crate::power::restart() } else { crate::power::apply(sw) };
        if let Err(e) = res {
            return jerr(500, &e);
        }
        if flagged {
            crate::sync_services();
        }
        if let Some(op) = door_op {
            if let Err(e) = crate::door::set(op) {
                return jerr(502, &e);
            }
        }
    }
    Resp::json(200, crate::power::status_json().to_string())
}

/// The SSH doors: GET the live list, POST {door, op} to start / stop the supervised one (or `follow` Keep alive), then the new list.
fn api_sshd(_ctx: &Ctx, req: &Req) -> Resp {
    if req.method == "POST" {
        let body: serde_json::Value = match serde_json::from_slice(&req.body) {
            Ok(v) => v,
            Err(_) => return jerr(400, "the body must be JSON"),
        };
        // {mesh_only: true|false|null}: the SSH reachable over mesh VPN only switch (default ON); null = the declared default.
        if let Some(v) = body.get("mesh_only") {
            let on = match v {
                serde_json::Value::Bool(b) => Some(*b),
                serde_json::Value::Null => None,
                _ => return jerr(400, "mesh_only must be true, false or null"),
            };
            // Per port: {door: <id>, mesh_only}; without a door it is the supervised (nix) door's, as before.
            let res = match body["door"].as_str() {
                Some(id) => crate::door::set_door_mesh_only(id, on),
                None => crate::door::set_mesh_only(on),
            };
            return match res {
                Ok(()) => Resp::json(200, crate::door::doors_json().to_string()),
                Err(e) => jerr(502, &e),
            };
        }
        let (door, op) = match (body["door"].as_str(), body["op"].as_str()) {
            (Some(d), Some(o)) => (d, o),
            _ => return jerr(400, "the body must be {door, op}"),
        };
        if let Err(e) = crate::door::command(door, op) {
            return jerr(502, &e);
        }
    }
    Resp::json(200, crate::door::doors_json().to_string())
}

fn api_engines(_ctx: &Ctx, _req: &Req) -> Resp {
    Resp::json(200, engines::json())
}

fn api_config(ctx: &Ctx, _req: &Req) -> Resp {
    let pages = ROUTES.iter().filter(|r| r.kind == Kind::Page).count();
    let apis = ROUTES.iter().filter(|r| r.kind == Kind::Api).count();
    Resp::json(
        200,
        format!(
            concat!(
                "{{\"name\":{},\"version\":{},\"bind\":\"127.0.0.1\",\"port\":{},\"root\":{},\"binary\":{},",
                "\"pid\":{},\"methods\":[\"GET\",\"HEAD\"],\"routes\":{{\"pages\":{},\"api\":{}}},\"arch\":{},\"os\":{}}}"
            ),
            jstr(env!("CARGO_PKG_NAME")),
            jstr(env!("CARGO_PKG_VERSION")),
            ctx.port,
            jstr(&ctx.root.to_string_lossy()),
            jstr(&ctx.binary),
            std::process::id(),
            pages,
            apis,
            jstr(std::env::consts::ARCH),
            jstr(std::env::consts::OS)
        ),
    )
}

fn api_about(ctx: &Ctx, _req: &Req) -> Resp {
    let out: Vec<String> = about::groups(ctx)
        .iter()
        .map(|(macro_label, sections)| {
            let secs: Vec<String> = sections
                .iter()
                .map(|(title, rows)| {
                    let r: Vec<String> = rows.iter().map(|(k, v)| format!("[{},{}]", jstr(k), jstr(v))).collect();
                    format!("{{\"title\":{},\"rows\":[{}]}}", jstr(title), r.join(","))
                })
                .collect();
            format!("{{\"macro\":{},\"sections\":[{}]}}", jstr(macro_label), secs.join(","))
        })
        .collect();
    Resp::json(200, format!("[{}]", out.join(",")))
}

/// The link-open declaration, build.json::links, verbatim: the shell reads its types and choices from here.
pub fn links() -> Result<serde_json::Value, String> {
    let root: serde_json::Value = serde_json::from_str(serving::BUILD_JSON).map_err(|e| format!("build.json does not parse: {}", e))?;
    let l = root["links"].clone();
    check_links(&l)?;
    Ok(l)
}

/// Well-formedness of build.json::links: every type names known choices, ids are unique, the last type is the
/// catch-all (`schemes ["*"]`, `hosts any`) so no link is left without a rule.
pub fn check_links(l: &serde_json::Value) -> Result<(), String> {
    let choices: Vec<&str> = l["choices"].as_array().ok_or("links.choices must be an array")?.iter().filter_map(|c| c["id"].as_str()).collect();
    if !(choices.contains(&"browser") && choices.contains(&"embedded")) {
        return Err("links.choices must declare browser and embedded".to_string());
    }
    let types = l["types"].as_array().ok_or("links.types must be an array")?;
    let mut seen = std::collections::HashSet::new();
    for t in types {
        let id = t["id"].as_str().ok_or("a link type has no id")?;
        if !seen.insert(id) {
            return Err(format!("link type {} is declared twice", id));
        }
        if !matches!(t["hosts"].as_str(), Some("local" | "external" | "any")) {
            return Err(format!("link type {} has hosts {:?}", id, t["hosts"]));
        }
        let cs = t["choices"].as_array().filter(|c| !c.is_empty()).ok_or_else(|| format!("link type {} offers no choice", id))?;
        for c in cs {
            if !choices.contains(&c.as_str().unwrap_or("")) {
                return Err(format!("link type {} offers an undeclared choice {}", id, c));
            }
        }
    }
    let last = types.last().ok_or("links.types is empty")?;
    if last["schemes"] != serde_json::json!(["*"]) || last["hosts"] != "any" {
        return Err("the last link type must be the catch-all (schemes [\"*\"], hosts any)".to_string());
    }
    Ok(())
}

fn api_links(_ctx: &Ctx, _req: &Req) -> Resp {
    match links() {
        Ok(v) => Resp::json(200, v.to_string()),
        Err(e) => jerr(500, &e),
    }
}

/// An openable link: http or https, a host, no whitespace or control characters.
pub fn openable(url: &str) -> bool {
    let rest = match url.strip_prefix("https://").or_else(|| url.strip_prefix("http://")) {
        Some(r) => r,
        None => return false,
    };
    !rest.is_empty() && !rest.starts_with('/') && !url.chars().any(|c| c.is_whitespace() || c.is_control())
}

/// POST {url} | {id, via}: hand a link to cloud-browser. {id, via} is built from the declaration; {url} must be an
/// http(s) link (the user's explicit choice in the chooser), anything else is refused.
fn crashes_api(ctx: &Ctx, req: &Req) -> Resp {
    if req.method == "POST" { crashes::api_post(ctx, req) } else { crashes::api_get(ctx, req) }
}

/// #1614 POST {target}: launch a declared fleet app. `target` resolves to a package from build.json only (never a
/// free package string from the body), so this cannot be turned into an arbitrary-app launcher: superapp = the
/// diagnostics bridge package, browser = the link opener package. Used by the X-Ray Device page's Start Superapp.
fn api_launch(_ctx: &Ctx, req: &Req) -> Resp {
    let body: serde_json::Value = match serde_json::from_slice(&req.body) {
        Ok(v) => v,
        Err(_) => return jerr(400, "body must be JSON {target}"),
    };
    let sv = serving::get();
    let pkg = match body["target"].as_str() {
        Some("superapp") => sv.bridge_package.clone(),
        Some("browser") => sv.browser_package.clone(),
        _ => return jerr(400, "target must be \"superapp\" or \"browser\""),
    };
    if pkg.is_empty() {
        return jerr(404, "no package is declared for that target");
    }
    match crate::served::launch(&pkg) {
        Ok(()) => Resp::json(200, format!("{{\"ok\":true,\"package\":{}}}", jstr(&pkg))),
        Err(e) => jerr(502, &e),
    }
}

/// #1630 POST {page}: open one tab of the fleet tail (Agents, Perms, Logcat, X-Ray App, About) of the shared native Configs screen.
/// `page` must be one of the five ids; nothing else reaches the bridge.
fn api_configs_open(_ctx: &Ctx, req: &Req) -> Resp {
    let body: serde_json::Value = match serde_json::from_slice(&req.body) {
        Ok(v) => v,
        Err(_) => return jerr(400, "body must be JSON {page}"),
    };
    let page = match body["page"].as_str() {
        Some(p @ ("general" | "notifications" | "agents" | "cache" | "perms" | "logcat" | "xray" | "remote" | "about")) => p,
        _ => return jerr(400, "page must be general, notifications, agents, cache, perms, logcat, xray, remote or about"),
    };
    match crate::served::open_configs(page) {
        Ok(()) => Resp::json(200, format!("{{\"ok\":true,\"page\":{}}}", jstr(page))),
        Err(e) => jerr(502, &e),
    }
}

fn api_open(_ctx: &Ctx, req: &Req) -> Resp {
    let body: serde_json::Value = match serde_json::from_slice(&req.body) {
        Ok(v) => v,
        Err(_) => return jerr(400, "body must be JSON {url} or {id, via}"),
    };
    let url = if let Some(u) = body["url"].as_str() {
        if !openable(u) {
            return jerr(400, "only http and https links can be opened");
        }
        u.to_string()
    } else {
        let ep = match body["id"].as_str().and_then(serving::by_id) {
            Some(e) => e,
            None => return jerr(404, "no such served page"),
        };
        if body["via"].as_str() == Some("ip") { ep.url_ip() } else { ep.url_name() }
    };
    match crate::diag::open(&url) {
        Ok(()) => Resp::json(200, format!("{{\"ok\":true,\"url\":{}}}", jstr(&url))),
        Err(e) => jerr(502, &e),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;

    fn ctx() -> Ctx {
        Ctx { root: std::env::temp_dir(), port: 8002, started: Instant::now(), binary: "test".to_string() }
    }

    fn get(path: &str) -> Option<Resp> {
        let req = http::parse_request(&format!("GET {} HTTP/1.1\r\nhost: 127.0.0.1\r\n\r\n", path)).unwrap();
        handle(&ctx(), &req, &|h: &str| h == "127.0.0.1")
    }

    #[test]
    fn the_table_is_well_formed() {
        check_table().unwrap();
        let tabs: Vec<&str> = ROUTES.iter().filter_map(|r| r.tab).collect();
        assert_eq!(tabs, ["Pages", "API", "Home", "SSHd", "Configs", "ADB Shell"], "every tab page, in order");
        // #1677 the bottom nav: Configs gave its place to ADB Shell; Configs is the top bar's gear
        let bottom: Vec<&str> = ROUTES.iter().filter(|r| r.tab.is_some() && !TOP_BAR.contains(&r.path)).filter_map(|r| r.tab).collect();
        assert_eq!(bottom, ["Pages", "API", "Home", "SSHd", "ADB Shell"], "the five bottom tabs, in order");
        assert!(routes_json().contains("\"path\":\"/__app__/tab/configs\",\"tab\":\"Configs\",\"nav\":\"top\""));
        assert!(find("/__app__/root/front-html/a/b.html").map(|r| r.path) == Some(crate::roots::RAW));
    }

    #[test]
    fn a_planted_route_appears_and_a_removed_one_disappears() {
        let planted = Route { kind: Kind::Page, path: "/__app__/tab/extra", tab: Some("Extra"), post: false, summary: "planted", handler: page_shell };
        let with: String = routes_json_of(ROUTES.iter().chain(std::iter::once(&planted)));
        assert!(with.contains("\"tab\":\"Extra\""));
        let without = routes_json_of(ROUTES.iter().filter(|r| r.tab != Some("API")));
        assert!(!without.contains("\"tab\":\"API\""));
    }

    #[test]
    fn nothing_outside_the_prefix_is_answered() {
        for p in ["/", "/__api__/ls", "/__browse__", "/__lib__/marked.min.js", "/some/file.txt", "/__app__x"] {
            assert!(get(p).is_none(), "{} belongs to the shared file server, not to the shell", p);
        }
        assert_eq!(get("/__app__/nope").unwrap().status, 404);
    }

    #[test]
    fn every_tab_and_api_row_answers() {
        for r in ROUTES.iter().filter(|r| !r.post) {
            let resp = get(r.path).unwrap();
            assert_eq!(resp.status, 200, "{}", r.path);
        }
        assert!(String::from_utf8_lossy(&get("/__app__/tab/sshd").unwrap().body).contains("id=\"nav\""));
        // the old route still answers (the shell redirects it client-side to the SSHd tab) and is no longer a tab
        assert_eq!(ROUTES.iter().find(|r| r.path == "/__app__/files").unwrap().tab, None);
        assert!(String::from_utf8_lossy(&get("/__app__/files").unwrap().body).contains("id=\"nav\""));
    }

    #[test]
    fn open_is_guarded() {
        let post = |extra: &str, body: &str| {
            let head = format!("POST /__app__/api/open HTTP/1.1\r\nhost: 127.0.0.1\r\n{}content-length: {}\r\n\r\n", extra, body.len());
            let mut req = http::parse_request(&head).unwrap();
            req.body = body.as_bytes().to_vec();
            handle(&ctx(), &req, &|h: &str| h == "127.0.0.1").unwrap().status
        };
        assert_eq!(post("content-type: application/json\r\n", "{\"url\":\"https://example.org/\"}"), 403, "no x-c3-write header");
        assert_eq!(post("x-c3-write: 1\r\n", "{\"url\":\"https://example.org/\"}"), 403, "not JSON");
        assert_eq!(post("x-c3-write: 1\r\ncontent-type: application/json\r\norigin: http://evil.example\r\n", "{}"), 403, "foreign origin");
        assert_eq!(post("x-c3-write: 1\r\ncontent-type: application/json\r\n", "{\"url\":\"file:///etc/passwd\"}"), 400);
        assert_eq!(post("x-c3-write: 1\r\ncontent-type: application/json\r\n", "{\"url\":\"intent://x#Intent;end\"}"), 400);
        // a well-formed https link reaches the opener, which this test process has none of
        assert_eq!(post("x-c3-write: 1\r\ncontent-type: application/json\r\n", "{\"url\":\"https://example.org/\"}"), 502);
        assert_eq!(post("x-c3-write: 1\r\ncontent-type: application/json\r\n", "not json"), 400);
    }

    #[test]
    fn launch_is_guarded_and_resolves_the_target_from_the_declaration() {
        let post = |extra: &str, body: &str| {
            let head = format!("POST /__app__/api/launch HTTP/1.1\r\nhost: 127.0.0.1\r\n{}content-length: {}\r\n\r\n", extra, body.len());
            let mut req = http::parse_request(&head).unwrap();
            req.body = body.as_bytes().to_vec();
            handle(&ctx(), &req, &|h: &str| h == "127.0.0.1").unwrap().status
        };
        let json = "x-c3-write: 1\r\ncontent-type: application/json\r\n";
        assert_eq!(post("content-type: application/json\r\n", "{\"target\":\"superapp\"}"), 403, "no x-c3-write header");
        assert_eq!(post(json, "{\"target\":\"evil.pkg\"}"), 400, "a free package string is not a target");
        assert_eq!(post(json, "{}"), 400, "target is required");
        // a declared target resolves to a package and reaches the launcher, which this test process has none of
        assert_eq!(post(json, "{\"target\":\"superapp\"}"), 502, "reaches the (absent) Android bridge");
    }

    #[test]
    fn openable_accepts_only_web_links() {
        assert!(openable("http://127.0.0.1:8002/a.md") && openable("https://emulated.app/x"));
        for bad in ["", "javascript:alert(1)", "file:///x", "http://", "http:///x", "https://a b", "mailto:a@b.c", "//host/x"] {
            assert!(!openable(bad), "{}", bad);
        }
    }

    #[test]
    fn links_declaration_is_well_formed_and_refuses_bad_ones() {
        let l = links().unwrap();
        assert_eq!(l["types"][0]["id"], "served");
        let mut bad = l.clone();
        bad["types"][0]["choices"] = serde_json::json!(["teleport"]);
        assert!(check_links(&bad).is_err(), "an undeclared choice");
        let mut bad = l.clone();
        bad["types"].as_array_mut().unwrap().pop();
        assert!(check_links(&bad).is_err(), "no catch-all");
        let mut bad = l.clone();
        let first = bad["types"][0].clone();
        bad["types"].as_array_mut().unwrap().insert(1, first);
        assert!(check_links(&bad).is_err(), "duplicate type");
    }
}
