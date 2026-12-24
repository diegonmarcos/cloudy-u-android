//! #1835 the MCP endpoint of the phone's mesh listener: `POST /mcp` (JSON-RPC 2.0, stateless streamable-HTTP, JSON replies) lists this
//! phone's own tools and runs them. It is a thin front over the routes the listener already serves, so it adds no reach of its own:
//!   * it lives behind the SAME listener as `/ipc` and `/endpoints`: the mesh address only (meshlogs::start, `is_mesh`), and
//!     [`crate::meshlogs::route`] authorises the mesh peer BEFORE this module is reached (no bearer is required since 2026-12-16);
//!   * every tool call becomes one internal GET carried with the caller's own authorization header, so the per-peer ACL and the
//!     no-wake rules of the gateway apply unchanged.
//! cloud-infra-mcp (lib-mcp mesh route, `mcp/peers/mesh-route.ts`) is the client; its API/sshd fallbacks read the same paths.

use fleet_webserver::http::{Req, Resp};
use serde_json::{json, Value};

pub const MCP_PATH: &str = "/mcp";
const PROTOCOL: &str = "2025-03-26";

/// (tool, description) in list order; `path_of` maps a call onto the listener's GET route.
const TOOLS: [(&str, &str); 4] = [
    ("endpoints_mesh", "This phone's mesh endpoints page: the mesh listener, its routes and the fleet services on the mesh."),
    ("endpoints_public", "This phone's public endpoints page: the public URLs of the fleet services."),
    ("ipc_index", "The unified IPC gateway index: every declared app route and its ACL scope."),
    ("app_logs", "One fleet app's recent logcat and crash ring through the IPC gateway (/ipc/<app>/logs)."),
];

/// #2261 the Cloud Browser WebView engines as tools: (tool, engine or "" = the `engine` argument, IPC method, description). Each call
/// is one POST through the IPC gateway (`/ipc/<browser>/<engine>/<method>`), so the registry's ACL applies unchanged.
const WEBVIEW: [(&str, &str, &str, &str); 11] = [
    ("webview_read", "", "read", "Read the agent engine's page: address, title, visible text and numbered elements."),
    ("webview_click", "", "click", "Tap element `ref` (from webview_read) on the engine's page."),
    ("webview_fill", "", "fill", "Type `text` into field `ref`; `submit` presses Enter. Password, card and code fields are refused."),
    ("webview_navigate", "", "navigate", "Open an http(s) `url` in the engine's tab (opens one when none is open)."),
    ("webview_tabs", "", "tabs", "The engine's own tabs: `action` list, open (`url`), close or select (`tab`)."),
    ("webview_scroll", "", "scroll", "Scroll the engine's page by `dy` pixels."),
    ("webview_screenshot", "", "screenshot", "A JPEG (base64) of the engine's page."),
    ("webview_status", "", "status", "The engine's tabs and goal jobs; `id` for one job with its last picture."),
    ("webview_stop", "", "stop", "Stop the engine's running goal (`id` for one job)."),
    ("opendive_run_goal", "opendive", "run_goal", "Open Dive: run its observe-plan-act loop on `goal` (and `url`) in an off-screen WebView on the phone."),
    ("webbrain_run_goal", "webbrain", "run_goal", "Browser Use / WebBrain: run the DevTools-protocol agent on `goal` (and `url`) in an off-screen WebView on the phone."),
];
const ENGINES: [&str; 2] = ["opendive", "webbrain"];
const BROWSER_PKG: &str = "com.diegonmarcos.cloudbrowser";

pub fn tool_names() -> Vec<&'static str> {
    TOOLS.iter().map(|t| t.0).chain(WEBVIEW.iter().map(|t| t.0)).chain(crate::peers::names()).chain(crate::selfui::names()).collect()
}

/// The gateway path and JSON body of one WebView engine call, or why it is refused; None when `tool` is not one. Pure.
pub fn webview_plan(tool: &str, a: &Value) -> Option<Result<(String, Value), String>> {
    let (_, fixed, method, _) = WEBVIEW.iter().find(|t| t.0 == tool)?;
    let engine = if fixed.is_empty() { a["engine"].as_str().unwrap_or(ENGINES[0]) } else { fixed };
    if !ENGINES.contains(&engine) {
        return Some(Err(format!("engine must be one of {}", ENGINES.join(", "))));
    }
    let mut body = a.as_object().cloned().unwrap_or_default();
    body.remove("engine");
    Some(Ok((format!("/ipc/{}/{}/{}", BROWSER_PKG, engine, method), Value::Object(body))))
}

fn schema(name: &str) -> Value {
    if let Some(t) = WEBVIEW.iter().find(|t| t.0 == name) {
        let mut p = serde_json::Map::new();
        if t.1.is_empty() {
            p.insert("engine".into(), json!({"type": "string", "enum": ENGINES}));
        }
        let (fields, required): (&[(&str, &str)], &[&str]) = match t.2 {
            "read" => (&[("tab", "string")], &[]),
            "click" => (&[("ref", "integer"), ("tab", "string")], &["ref"]),
            "fill" => (&[("ref", "integer"), ("text", "string"), ("submit", "boolean"), ("tab", "string")], &["ref", "text"]),
            "navigate" => (&[("url", "string"), ("tab", "string")], &["url"]),
            "tabs" => (&[("action", "string"), ("url", "string"), ("tab", "string")], &[]),
            "scroll" => (&[("dy", "integer"), ("tab", "string")], &[]),
            "screenshot" => (&[("tab", "string")], &[]),
            "run_goal" => (&[("goal", "string"), ("url", "string"), ("wait_ms", "integer"), ("max_steps", "integer")], &["goal"]),
            _ => (&[("id", "string")], &[]),
        };
        for (k, ty) in fields {
            p.insert((*k).into(), json!({"type": ty}));
        }
        json!({"type": "object", "required": required, "properties": p})
    } else if name == "app_logs" {
        json!({"type": "object", "required": ["app"], "properties": {
            "app": {"type": "string", "description": "fleet app id or package"},
            "n": {"type": "number"}, "errors": {"type": "boolean"}, "crashes": {"type": "number"},
            "method": {"type": "string", "enum": ["export", "logs", "crashes", "meta"]}}})
    } else {
        json!({"type": "object", "properties": {}})
    }
}

fn app_ok(s: &str) -> bool {
    !s.is_empty() && s.len() <= 80 && !s.contains("..") && s.chars().all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '_' || c == '-')
}

/// The listener path of one tool call, or why the arguments are refused. Pure.
pub fn path_of(tool: &str, a: &Value) -> Result<(String, Vec<(String, String)>), String> {
    match tool {
        "endpoints_mesh" => Ok(("/endpoints/mesh".into(), vec![])),
        "endpoints_public" => Ok(("/endpoints/public".into(), vec![])),
        "ipc_index" => Ok(("/ipc".into(), vec![])),
        "app_logs" => {
            let app = a["app"].as_str().filter(|s| app_ok(s)).ok_or("app must be a fleet app id or package (letters, digits, . _ -)")?;
            let mut q = vec![];
            if let Some(m) = a["method"].as_str() {
                if !["export", "logs", "crashes", "meta"].contains(&m) {
                    return Err("method must be one of export, logs, crashes, meta".into());
                }
                q.push(("method".to_string(), m.to_string()));
            }
            if let Some(n) = a["n"].as_f64() {
                q.push(("n".to_string(), (n.max(1.0).min(2000.0) as u32).to_string()));
            }
            if a["errors"].as_bool() == Some(true) {
                q.push(("errors".to_string(), "1".to_string()));
            }
            if let Some(c) = a["crashes"].as_f64() {
                q.push(("crashes".to_string(), (c.max(0.0).min(20.0) as u32).to_string()));
            }
            Ok((format!("/ipc/{}/logs", app), q))
        }
        _ => Err(format!("unknown tool {}", tool)),
    }
}

fn rpc(id: &Value, result: Value) -> Resp {
    Resp::json(200, json!({"jsonrpc": "2.0", "id": id, "result": result}).to_string())
}
fn rpc_err(id: &Value, code: i32, msg: &str) -> Resp {
    Resp::json(200, json!({"jsonrpc": "2.0", "id": id, "error": {"code": code, "message": msg}}).to_string())
}

/// Serve one `/mcp` request. `dispatch` runs an internal GET through the listener's own router (bearer already checked by the caller).
pub fn handle(req: &Req, dispatch: &dyn Fn(&Req) -> Resp) -> Resp {
    if req.method != "POST" {
        return Resp::json(405, "{\"error\":\"POST a JSON-RPC 2.0 message\"}".to_string()).with("allow", "POST");
    }
    let msg: Value = match serde_json::from_slice(&req.body) {
        Ok(v) => v,
        Err(_) => return rpc_err(&Value::Null, -32700, "parse error"),
    };
    let id = msg.get("id").cloned().unwrap_or(Value::Null);
    let method = msg["method"].as_str().unwrap_or("");
    match method {
        "initialize" => rpc(&id, json!({"protocolVersion": PROTOCOL, "capabilities": {"tools": {}}, "serverInfo": {"name": "cloud-c3-webserver", "version": "1"}})),
        "ping" => rpc(&id, json!({})),
        m if m.starts_with("notifications/") => Resp::bytes(202, "application/json", Vec::new()),
        "tools/list" => {
            let mut tools: Vec<Value> = TOOLS.iter().map(|(n, d)| json!({"name": n, "description": d, "inputSchema": schema(n)})).collect();
            tools.extend(WEBVIEW.iter().map(|(n, _, _, d)| json!({"name": n, "description": d, "inputSchema": schema(n)})));
            // #2156 the phone tools the fleet router sends (peers.*), served without a token on the mesh
            tools.extend(crate::peers::TOOLS.iter().map(|(n, d)| json!({"name": n, "description": d, "inputSchema": crate::peers::schema(n)})));
            // #2300 every app's own screen (libs:devtools), through this listener's IPC gateway
            tools.extend(crate::selfui::TOOLS.iter().map(|(n, _, d)| json!({"name": n, "description": d, "inputSchema": crate::selfui::schema(n)})));
            rpc(&id, json!({"tools": tools}))
        }
        "tools/call" => {
            let name = msg["params"]["name"].as_str().unwrap_or("");
            if name.starts_with("peers.") {
                let ipc = |method: &str, path: &str, query: &[(String, String)], body: Vec<u8>| {
                    let mut headers: Vec<(String, String)> = req.headers.iter().filter(|(k, _)| k == "x-c3-peer").cloned().collect();
                    if method == "POST" {
                        headers.push(("content-type".into(), "application/json".into()));
                    }
                    let r = dispatch(&Req { method: method.into(), path: path.into(), query: query.to_vec(), headers, body });
                    (r.status, String::from_utf8_lossy(&r.body).to_string())
                };
                let token = crate::meshlogs::current_token();
                let gw = |path: &str, query: &[(String, String)]| crate::peers::gateway_get(path, query, token.as_deref(), 45);
                // #2300 one app's own screen: mesh peers only, the app audits each call
                if crate::selfui::names().contains(&name) {
                    let Some(ip) = req.header(crate::a11y::CALLER_HEADER) else {
                        return rpc(&id, json!({"content": [{"type": "text", "text": "app screens are served to mesh peers only"}], "isError": true}));
                    };
                    let caller = format!("{}@{}", req.header("x-c3-peer").unwrap_or("fleet"), ip);
                    return match crate::selfui::run(name, &msg["params"]["arguments"], crate::apis::apps(), &caller, &ipc) {
                        Ok(out) => rpc(&id, json!({"content": out.content(), "isError": out.is_error})),
                        Err(e) => rpc_err(&id, -32602, &e),
                    };
                }
                // #2277 the two tools an AccessibilityService can serve without adb: mesh peers only, audited
                if crate::a11y::TOOLS.contains(&name) {
                    let args = &msg["params"]["arguments"];
                    let Some(ip) = req.header(crate::a11y::CALLER_HEADER) else {
                        return rpc(&id, json!({"content": [{"type": "text", "text": "screen capture and input are served to mesh peers only"}], "isError": true}));
                    };
                    let caller = format!("{}@{}", req.header("x-c3-peer").unwrap_or("fleet"), ip);
                    let shell = || crate::peers::run(name, args, crate::apis::apps(), &ipc, &gw);
                    return match crate::a11y::run(name, args, &caller, &crate::a11y::call, &shell) {
                        Ok(out) => rpc(&id, json!({"content": out.content(), "isError": out.is_error})),
                        Err(e) => rpc_err(&id, -32602, &e),
                    };
                }
                return match crate::peers::run(name, &msg["params"]["arguments"], crate::apis::apps(), &ipc, &gw) {
                    Ok((text, is_err)) => rpc(&id, json!({"content": [{"type": "text", "text": text}], "isError": is_err})),
                    Err(e) => rpc_err(&id, -32602, &e),
                };
            }
            if let Some(plan) = webview_plan(name, &msg["params"]["arguments"]) {
                let (path, body) = match plan {
                    Ok(p) => p,
                    Err(e) => return rpc_err(&id, -32602, &e),
                };
                let mut headers: Vec<(String, String)> = req.headers.iter().filter(|(k, _)| k == "authorization" || k == "x-c3-peer").cloned().collect();
                headers.push(("content-type".into(), "application/json".into()));
                let r = dispatch(&Req { method: "POST".into(), path, query: vec![], headers, body: body.to_string().into_bytes() });
                let text = String::from_utf8_lossy(&r.body).to_string();
                let failed = r.status >= 400 || serde_json::from_str::<Value>(&text).map(|v| v["ok"] == false).unwrap_or(false);
                return rpc(&id, json!({"content": [{"type": "text", "text": text}], "isError": failed}));
            }
            let (path, query) = match path_of(name, &msg["params"]["arguments"]) {
                Ok(p) => p,
                Err(e) => return rpc_err(&id, -32602, &e),
            };
            let headers: Vec<(String, String)> = req.headers.iter().filter(|(k, _)| k == "authorization" || k == "x-c3-peer").cloned().collect();
            let inner = Req { method: "GET".into(), path, query, headers, body: Vec::new() };
            let r = dispatch(&inner);
            let text = String::from_utf8_lossy(&r.body).to_string();
            rpc(&id, json!({"content": [{"type": "text", "text": text}], "isError": r.status >= 400}))
        }
        _ => rpc_err(&id, -32601, "method not found"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn post(body: &str) -> Req {
        Req { method: "POST".into(), path: MCP_PATH.into(), query: vec![], headers: vec![("authorization".into(), "Bearer tok".into())], body: body.as_bytes().to_vec() }
    }
    fn echo(r: &Req) -> Resp {
        Resp::json(200, format!("{{\"path\":\"{}\",\"q\":{}}}", r.path, r.query.len()))
    }

    #[test]
    fn it_lists_its_own_tools() {
        let r = handle(&post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), &echo);
        let v: Value = serde_json::from_slice(&r.body).unwrap();
        let names: Vec<&str> = v["result"]["tools"].as_array().unwrap().iter().map(|t| t["name"].as_str().unwrap()).collect();
        assert_eq!(names, tool_names());
    }

    #[test]
    fn a_call_becomes_one_internal_get_and_refuses_unsafe_arguments() {
        let r = handle(&post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"app_logs\",\"arguments\":{\"app\":\"calc\",\"n\":9999}}}"), &echo);
        let v: Value = serde_json::from_slice(&r.body).unwrap();
        assert!(v["result"]["content"][0]["text"].as_str().unwrap().contains("/ipc/calc/logs"));
        assert!(path_of("app_logs", &json!({"app": "../x"})).is_err());
        assert!(path_of("app_logs", &json!({"app": "a\r\nb"})).is_err());
        assert!(path_of("shell", &json!({})).is_err());
        assert!(path_of("peers.apps", &json!({})).is_err(), "peers.* are routed by handle, not by path_of");
    }

    #[test]
    fn a_webview_call_is_one_post_through_the_gateway_and_every_tool_has_a_registry_route() {
        let reg = crate::ipc::registry().as_ref().expect("registry");
        for (tool, fixed, method, _) in WEBVIEW {
            for engine in ENGINES.iter().filter(|e| fixed.is_empty() || **e == fixed) {
                let route = format!("{}/{}", engine, method);
                let e = reg.entries.iter().find(|e| e.route == route).unwrap_or_else(|| panic!("{}: no registry route {}", tool, route));
                assert!(e.ipc.post && e.acl == "browser.control");
                assert_eq!(e.ipc.authority, format!("{{package}}.{}", engine));
                assert_eq!(e.ipc.method.as_deref(), Some(method));
            }
        }
        let (path, body) = webview_plan("webview_fill", &json!({"engine": "webbrain", "ref": 3, "text": "q"})).unwrap().unwrap();
        assert_eq!(path, "/ipc/com.diegonmarcos.cloudbrowser/webbrain/fill");
        assert_eq!(body, json!({"ref": 3, "text": "q"}));
        // a goal tool keeps its own engine whatever the arguments say
        assert!(webview_plan("opendive_run_goal", &json!({"engine": "webbrain", "goal": "g"})).unwrap().unwrap().0.ends_with("/opendive/run_goal"));
        assert!(webview_plan("webview_read", &json!({"engine": "../x"})).unwrap().is_err());
        assert!(webview_plan("app_logs", &json!({})).is_none());
        let posted = |r: &Req| Resp::json(200, format!("{{\"ok\":false,\"m\":\"{}\"}}", r.method));
        let r = handle(&post("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"webview_read\"}}"), &posted);
        let v: Value = serde_json::from_slice(&r.body).unwrap();
        assert_eq!(v["result"]["isError"], true);
        assert!(v["result"]["content"][0]["text"].as_str().unwrap().contains("POST"));
    }

    #[test]
    fn it_only_answers_post() {
        let mut g = post("");
        g.method = "GET".into();
        assert_eq!(handle(&g, &echo).status, 405);
    }
}
