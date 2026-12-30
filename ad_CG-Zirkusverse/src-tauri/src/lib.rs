//! cg-zirkusverse as a Tauri app: one window on the bundled web/ pages.
//!
//! The pages are static (web/, bundled through tauri.conf.json's
//! frontendDist), so the Rust side only starts the runtime and registers
//! tauri-plugin-opener: every link out (a play link, a repo, a FOSS
//! reference) and every intent: URI to another fleet app is handed to the
//! phone instead of opening inside the webview.

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .run(tauri::generate_context!())
        .expect("cg-zirkusverse: the Tauri runtime failed to start");
}
