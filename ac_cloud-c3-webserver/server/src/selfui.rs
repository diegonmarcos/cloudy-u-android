//! #2300 every app's own screen as mesh tools: `peers.app_screenshot`, `peers.app_ui_tree`, `peers.app_action`. Each call is one POST
//! through the IPC gateway to the app's own `<package>.screen` provider (libs:devtools), so there is no adb, no AccessibilityService and
//! no SuperApp gateway in the path, and the registry's ACL and no-wake rules apply unchanged. Mesh peers only, like the accessibility
//! tools (#2277); the app writes the audit line (caller, time, tool; never the image, the screen text or a typed value).

use crate::a11y::Out;
use crate::apis::App;
use serde_json::{json, Value};

/// (tool, provider method, description)
pub const TOOLS: [(&str, &str, &str); 3] = [
    ("peers.app_screenshot", "screenshot", "A picture of ONE fleet app's own visible window (no adb, no accessibility): the app must be on screen."),
    ("peers.app_ui_tree", "ui_tree", "The semantic UI tree of one fleet app's current screen (role, text, description, tag, state, bounds, actions): the app must be on screen."),
    ("peers.app_action", "action", "Act on one of a fleet app's own nodes: click, long_click, set_text, scroll, expand, collapse, dismiss, back."),
];

pub fn names() -> Vec<&'static str> {
    TOOLS.iter().map(|t| t.0).collect()
}

pub fn schema(name: &str) -> Value {
    let app = json!({"type": "string", "description": "applicationId, an alias or a substring of it"});
    match name {
        "peers.app_screenshot" => json!({"type": "object", "required": ["app"], "properties": {"app": app, "scale": {"type": "number", "minimum": 0.1, "maximum": 1, "description": "default 0.5"}, "quality": {"type": "integer", "minimum": 10, "maximum": 100}, "format": {"type": "string", "enum": ["jpeg", "png"]}}}),
        "peers.app_ui_tree" => json!({"type": "object", "required": ["app"], "properties": {"app": app, "max_nodes": {"type": "integer", "minimum": 1, "maximum": 1500}}}),
        _ => json!({"type": "object", "required": ["app", "action"], "properties": {"app": app,
            "action": {"type": "string", "enum": ["click", "long_click", "set_text", "scroll", "expand", "collapse", "dismiss", "back"]},
            "ref": {"type": "string", "description": "a ref from peers.app_ui_tree"}, "tag": {"type": "string"}, "text": {"type": "string"}, "desc": {"type": "string"},
            "role": {"type": "string"}, "nth": {"type": "integer"}, "value": {"type": "string", "maxLength": 2000}, "direction": {"type": "string", "enum": ["up", "down", "left", "right"]}}}),
    }
}

/// The gateway path and JSON body of one call, or why it is refused. Pure.
pub fn plan(tool: &str, a: &Value, apps: &[App], caller: &str) -> Result<(String, Value), String> {
    let method = TOOLS.iter().find(|t| t.0 == tool).ok_or_else(|| format!("unknown tool {}", tool))?.1;
    let query = a["app"].as_str().filter(|v| !v.trim().is_empty()).ok_or("app is required")?;
    let app = crate::peers::resolve_app(apps, query)?;
    let mut body = a.as_object().cloned().unwrap_or_default();
    body.remove("app");
    body.insert("_caller".into(), json!(caller));
    Ok((format!("/ipc/{}/screen/{}", app.package, method), Value::Object(body)))
}

/// What the gateway answered, as tool content: the picture as an image, everything else as the app's own JSON text.
pub fn answer(status: u16, text: &str) -> Out {
    let v: Value = serde_json::from_str(text).unwrap_or(Value::Null);
    let failed = status >= 400 || v["ok"] == false;
    match v["data"].as_str().filter(|_| !failed) {
        Some(data) => Out {
            text: format!("screen {}x{} px, image {}x{}", v["width"], v["height"], v["image_width"], v["image_height"]),
            is_error: false,
            image: Some((v["mime"].as_str().unwrap_or("image/jpeg").to_string(), data.to_string())),
        },
        None => Out { text: v["error"].as_str().map(str::to_string).unwrap_or_else(|| text.to_string()), is_error: failed, image: None },
    }
}

/// Run one tool. `ipc` runs a request through this listener's own router.
pub fn run(tool: &str, a: &Value, apps: &[App], caller: &str, ipc: &dyn Fn(&str, &str, &[(String, String)], Vec<u8>) -> (u16, String)) -> Result<Out, String> {
    let (path, body) = plan(tool, a, apps, caller)?;
    let (status, text) = ipc("POST", &path, &[], body.to_string().into_bytes());
    Ok(answer(status, &text))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn apps() -> Vec<App> {
        vec![App { id: "ac_cloud-calc".into(), name: "Calc".into(), package: "com.diegonmarcos.calc".into(), engines: vec![] }]
    }

    #[test]
    fn a_call_posts_to_the_apps_own_screen_route_with_the_listeners_caller() {
        let (path, body) = plan("peers.app_action", &json!({"app": "calc", "action": "click", "tag": "t", "_caller": "forged"}), &apps(), "fleet@10.0.0.2").unwrap();
        assert_eq!(path, "/ipc/com.diegonmarcos.calc/screen/action");
        assert_eq!(body, json!({"action": "click", "tag": "t", "_caller": "fleet@10.0.0.2"}));
        assert!(plan("peers.app_screenshot", &json!({}), &apps(), "p").is_err());
        assert!(plan("peers.app_shell", &json!({"app": "calc"}), &apps(), "p").is_err());
    }

    #[test]
    fn the_declared_routes_exist_for_every_tool() {
        let reg = crate::ipc::registry().as_ref().unwrap();
        for (_, method, _) in TOOLS {
            assert!(reg.entries.iter().any(|e| e.app_class == "fleet" && e.route == format!("screen/{}", method) && e.ipc.post && e.acl == "screen.access"), "{}", method);
        }
    }

    #[test]
    fn a_picture_becomes_image_content_and_a_refusal_stays_an_error() {
        let out = answer(200, "{\"ok\":true,\"mime\":\"image/jpeg\",\"data\":\"QUJD\",\"width\":2,\"height\":4,\"image_width\":1,\"image_height\":2}");
        assert_eq!(out.image, Some(("image/jpeg".into(), "QUJD".into())));
        assert_eq!(out.content()[0]["type"], "image");
        let off = answer(502, "{\"error\":\"the window of x is not on screen\",\"app\":\"calc\"}");
        assert!(off.is_error && off.text.contains("not on screen") && off.image.is_none());
        let tree = answer(200, "{\"ok\":true,\"windows\":[]}");
        assert!(!tree.is_error && tree.text.contains("windows"));
    }
}
