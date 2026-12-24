//! #2277 screen capture and input without adb: the app's AccessibilityService (Kotlin, A11yBridge) behind `peers.screencap` and
//! `peers.input`. The routing is decided here: the accessibility path whenever the service is on; else the shell broker, which
//! runs only while ADB is armed; else one sentence saying where to enable the service. Every capture and gesture writes one audit
//! line (caller, time, size; never the image or the typed text). The Android calls arrive through one hook the core installs.

use fleet_webserver::http::Req;
use serde_json::{json, Value};
use std::sync::OnceLock;

/// The tools this module serves.
pub const TOOLS: [&str; 2] = ["peers.screencap", "peers.input"];

/// Set by the mesh listener only (see [`stamp_caller`]): the address of a mesh peer. A client-sent value is dropped.
pub const CALLER_HEADER: &str = "x-c3-caller";

/// Kept under 200 characters: the fleet router quotes no more of a failed tool's answer.
pub const ENABLE: &str = "enable the Cloud C3 accessibility service: Android Settings > Accessibility > Installed apps > Cloud C3 Webserver (app switch: Configs > Server > Agent access)";

/// `(op, JSON arguments) -> JSON reply`, implemented by the app (core/src/bridge.rs -> A11yBridge.call).
type Hook = Box<dyn Fn(&str, &str) -> Result<String, String> + Send + Sync>;
static HOOK: OnceLock<Hook> = OnceLock::new();

pub fn set_hook(h: Hook) {
    let _ = HOOK.set(h);
}

/// One call into the app. No hook (not on Android, or no Context yet) is an Err, which reads as "service off".
pub fn call(op: &str, args: &Value) -> Result<Value, String> {
    let hook = HOOK.get().ok_or("no Android bridge in this process")?;
    serde_json::from_str(&hook(op, &args.to_string())?).map_err(|e| e.to_string())
}

/// The request with [`CALLER_HEADER`] replaced by the listener's own view of the peer (`None` = not a mesh peer: removed).
pub fn stamp_caller(req: &Req, peer: Option<std::net::IpAddr>) -> Req {
    let mut headers: Vec<(String, String)> = req.headers.iter().filter(|(k, _)| !k.eq_ignore_ascii_case(CALLER_HEADER)).cloned().collect();
    if let Some(ip) = peer {
        headers.push((CALLER_HEADER.to_string(), ip.to_string()));
    }
    Req { method: req.method.clone(), path: req.path.clone(), query: req.query.clone(), headers, body: req.body.clone() }
}

/// What one tool call answers.
#[derive(Debug, PartialEq)]
pub struct Out {
    pub text: String,
    pub is_error: bool,
    /// (mime type, base64)
    pub image: Option<(String, String)>,
}

impl Out {
    fn text(text: impl Into<String>, is_error: bool) -> Out {
        Out { text: text.into(), is_error, image: None }
    }

    /// The MCP `content` array: the image (when there is one), then the text.
    pub fn content(&self) -> Value {
        let mut c = Vec::new();
        if let Some((mime, data)) = &self.image {
            c.push(json!({"type": "image", "mimeType": mime, "data": data}));
        }
        c.push(json!({"type": "text", "text": self.text}));
        Value::Array(c)
    }
}

/// The accessibility request of a `peers.input` call, or None when the service cannot express it (a key that is not a global action).
/// Coordinates are screen pixels. Err = the arguments are not those of the gesture.
pub fn gesture(g: &str, args: &str) -> Result<Option<Value>, String> {
    let bad = || format!("args do not look like {} arguments", g);
    if g == "text" {
        return Ok(Some(json!({"kind": "text", "text": args})));
    }
    if g == "keyevent" {
        let name = match args.strip_prefix("KEYCODE_").unwrap_or(args) {
            "BACK" => "back",
            "HOME" => "home",
            "APP_SWITCH" => "recents",
            _ => return Ok(None),
        };
        return Ok(Some(json!({"kind": "global", "name": name})));
    }
    let n: Vec<u32> = args.split_whitespace().map(|v| v.parse::<u32>().map_err(|_| bad())).collect::<Result<_, _>>()?;
    let (from, to, ms) = match (g, n.as_slice()) {
        ("tap", [x, y]) => ([*x, *y], [*x, *y], 60),
        ("longpress", [x, y]) => ([*x, *y], [*x, *y], 700),
        ("longpress", [x, y, ms]) => ([*x, *y], [*x, *y], *ms),
        ("swipe", [x, y, a, b]) => ([*x, *y], [*a, *b], 300),
        ("swipe", [x, y, a, b, ms]) => ([*x, *y], [*a, *b], *ms),
        _ => return Err(bad()),
    };
    Ok(Some(json!({"kind": "stroke", "from": from, "to": to, "ms": ms.clamp(1, 10_000)})))
}

/// The capture request: scale (default 0.5), JPEG quality (default 70) and format.
pub fn capture_args(a: &Value) -> Value {
    json!({
        "scale": a["scale"].as_f64().unwrap_or(0.5).clamp(0.1, 1.0),
        "quality": a["quality"].as_f64().unwrap_or(70.0).clamp(10.0, 100.0) as u32,
        "format": if a["format"].as_str() == Some("png") { "png" } else { "jpeg" },
    })
}

/// One audit line. `size` is image bytes for a capture, typed characters for text, 0 otherwise; never any content.
pub fn audit_line(at: u64, caller: &str, op: &str, via: &str, ok: bool, size: usize) -> String {
    let clean: String = caller.chars().filter(|c| c.is_ascii_alphanumeric() || "@.:_-".contains(*c)).take(120).collect();
    format!("at={} caller={} op={} via={} ok={} size={}", at, clean, op, via, ok, size)
}

/// Run `peers.screencap` / `peers.input`. `a11y` calls the app; `shell` is the broker path (peers::run), which fails while ADB is off.
pub fn run(
    tool: &str,
    a: &Value,
    caller: &str,
    a11y: &dyn Fn(&str, &Value) -> Result<Value, String>,
    shell: &dyn Fn() -> Result<(String, bool), String>,
) -> Result<Out, String> {
    let kind = a["gesture"].as_str().unwrap_or("");
    let status = a11y("status", &json!({})).unwrap_or(Value::Null);
    let on = status["connected"] == true && status["allowed"] == true;
    // what the service is asked to do; None = it cannot do this one
    let request = if tool == "peers.screencap" {
        (status["supported"] == true).then(|| ("screencap", capture_args(a)))
    } else {
        let args = a["args"].as_str().filter(|v| !v.is_empty() && v.len() <= 120).ok_or("args is required (at most 120 characters)")?;
        gesture(kind, args)?.map(|r| ("gesture", r))
    };
    let op = if tool == "peers.screencap" { "screencap".to_string() } else { format!("input:{}", kind) };
    let chars = if kind == "text" { a["args"].as_str().map(|s| s.chars().count()).unwrap_or(0) } else { 0 };
    let audit = |via: &str, ok: bool, size: usize| {
        let at = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
        let _ = a11y("audit", &json!({"line": audit_line(at, caller, &op, via, ok, size)}));
    };
    if let (true, Some((what, request))) = (on, &request) {
        let out = match a11y(what, request) {
            Ok(r) if r["ok"] == true => match r["data"].as_str() {
                Some(data) => Out {
                    text: format!(
                        "screen {}x{} px, image {}x{} (peers.input takes screen pixels: image px / {})",
                        r["width"], r["height"], r["image_width"], r["image_height"], request["scale"]
                    ),
                    is_error: false,
                    image: Some((r["mime"].as_str().unwrap_or("image/jpeg").to_string(), data.to_string())),
                },
                None => Out::text(format!("sent {} through the accessibility service", kind), false),
            },
            Ok(r) => Out::text(r["error"].as_str().unwrap_or("the accessibility service failed"), true),
            Err(e) => Out::text(e, true),
        };
        let size = out.image.as_ref().map(|(_, d)| d.len() / 4 * 3).unwrap_or(chars);
        audit("accessibility", !out.is_error, size);
        return Ok(out);
    }
    let (text, failed) = shell()?;
    audit("shell", !failed, chars);
    if !failed {
        return Ok(Out::text(text, false));
    }
    Ok(Out::text(
        match (on, tool) {
            (false, _) => format!("{}. ADB is off.", ENABLE),
            (true, "peers.screencap") => "a screenshot through the accessibility service needs Android 11; this one needs ADB, which is off".to_string(),
            (true, _) => "through the accessibility service only KEYCODE_BACK, KEYCODE_HOME and KEYCODE_APP_SWITCH work; other keys need ADB, which is off".to_string(),
        },
        true,
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    fn service(connected: bool, log: &RefCell<Vec<(String, Value)>>) -> impl Fn(&str, &Value) -> Result<Value, String> + '_ {
        move |op, a| {
            log.borrow_mut().push((op.to_string(), a.clone()));
            Ok(match op {
                "status" => json!({"supported": true, "connected": connected, "allowed": true}),
                "screencap" => json!({"ok": true, "mime": "image/jpeg", "data": "QUJD", "width": 1080, "height": 2340, "image_width": 540, "image_height": 1170}),
                _ => json!({"ok": true}),
            })
        }
    }

    fn armed() -> Result<(String, bool), String> {
        Ok(("/sdcard/Download/screencap-1.png".into(), false))
    }
    fn off() -> Result<(String, bool), String> {
        Ok(("needs_arm".into(), true))
    }

    #[test]
    fn the_service_wins_then_an_armed_shell_then_the_enable_sentence() {
        let log = RefCell::new(Vec::new());
        let never = || -> Result<(String, bool), String> { panic!("the shell was asked while the service is on") };
        let out = run("peers.screencap", &json!({}), "fleet@10.0.0.2", &service(true, &log), &never).unwrap();
        assert!(!out.is_error && out.image == Some(("image/jpeg".into(), "QUJD".into())));
        assert_eq!(out.content()[0]["type"], "image");
        let out = run("peers.screencap", &json!({}), "p", &service(false, &log), &armed).unwrap();
        assert!(!out.is_error && out.image.is_none() && out.text.ends_with(".png"));
        let out = run("peers.screencap", &json!({}), "p", &service(false, &log), &off).unwrap();
        assert!(out.is_error && out.text.starts_with(ENABLE) && out.text.len() < 200, "{}", out.text);
        let dead = |_: &str, _: &Value| Err::<Value, String>("no bridge".into());
        assert!(run("peers.input", &json!({"gesture": "tap", "args": "1 2"}), "p", &dead, &off).unwrap().text.starts_with(ENABLE));
        // a key the service cannot press goes to the shell even while the service is on
        let key = json!({"gesture": "keyevent", "args": "KEYCODE_ENTER"});
        assert!(!run("peers.input", &key, "p", &service(true, &log), &armed).unwrap().is_error);
        assert!(run("peers.input", &key, "p", &service(true, &log), &off).unwrap().text.contains("KEYCODE_APP_SWITCH"));
    }

    #[test]
    fn every_capture_and_gesture_leaves_one_audit_line_without_content() {
        assert_eq!(audit_line(7, "fleet@10.0.0.2\nx", "screencap", "accessibility", true, 3), "at=7 caller=fleet@10.0.0.2x op=screencap via=accessibility ok=true size=3");
        let log = RefCell::new(Vec::new());
        run("peers.input", &json!({"gesture": "text", "args": "hello"}), "fleet@10.0.0.2", &service(true, &log), &off).unwrap();
        run("peers.screencap", &json!({}), "fleet@10.0.0.2", &service(true, &log), &off).unwrap();
        let lines: Vec<String> = log.borrow().iter().filter(|c| c.0 == "audit").map(|c| c.1["line"].as_str().unwrap().to_string()).collect();
        assert_eq!(lines.len(), 2);
        assert!(lines[0].contains("op=input:text") && lines[0].ends_with("size=5") && !lines[0].contains("hello"));
        assert!(lines[1].contains("caller=fleet@10.0.0.2 op=screencap") && !lines[1].contains("QUJD"));
    }

    #[test]
    fn gestures_are_typed_and_the_caller_header_is_the_listeners_own() {
        assert_eq!(gesture("tap", "10 20").unwrap().unwrap(), json!({"kind": "stroke", "from": [10, 20], "to": [10, 20], "ms": 60}));
        assert_eq!(gesture("longpress", "1 2").unwrap().unwrap()["ms"], 700);
        assert_eq!(gesture("swipe", "1 2 3 4 500").unwrap().unwrap()["to"], json!([3, 4]));
        assert_eq!(gesture("keyevent", "KEYCODE_APP_SWITCH").unwrap().unwrap()["name"], "recents");
        assert!(gesture("tap", "1").is_err());
        assert_eq!(capture_args(&json!({"scale": 9, "quality": 1})), json!({"scale": 1.0, "quality": 10, "format": "jpeg"}));
        let forged = Req { method: "POST".into(), path: "/mcp".into(), query: vec![], headers: vec![(CALLER_HEADER.into(), "10.0.0.9".into())], body: vec![] };
        assert!(stamp_caller(&forged, None).header(CALLER_HEADER).is_none());
        assert_eq!(stamp_caller(&forged, Some([10, 0, 0, 2].into())).header(CALLER_HEADER), Some("10.0.0.2"));
    }
}
