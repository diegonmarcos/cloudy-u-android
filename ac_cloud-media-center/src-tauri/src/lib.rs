//! cloud-media-center as a Tauri app: one window on the bundled web/ pages.
//!
//! The pages are static (web/, bundled through tauri.conf.json's
//! frontendDist), so the Rust side starts the runtime and registers
//! tauri-plugin-opener: every link to TIDAL, YouTube, Pinterest, IMDb or a
//! book page is handed to the phone's own apps instead of opening inside the
//! webview.

use tauri::Manager;

/// #2263 Music's view and folders, one JSON under the app's files dir: the
/// fleet setup contract's `file` store `media_music_library` carries it to a new
/// phone. On Android app_data_dir is Context.getDataDir(), so this is filesDir.
fn music_library(app: &tauri::AppHandle) -> Result<std::path::PathBuf, String> {
    let dir = app.path().app_data_dir().map_err(|e| e.to_string())?;
    Ok(dir.join("files").join("music-library.json"))
}

#[tauri::command]
fn music_library_load(app: tauri::AppHandle) -> Result<Option<String>, String> {
    match std::fs::read_to_string(music_library(&app)?) {
        Ok(text) => Ok(Some(text)),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(e.to_string()),
    }
}

/// Temp file then rename, so a killed process never leaves half a file.
#[tauri::command]
fn music_library_save(app: tauri::AppHandle, text: String) -> Result<(), String> {
    let file = music_library(&app)?;
    let tmp = file.with_extension("saving");
    if let Some(dir) = file.parent() {
        std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    }
    std::fs::write(&tmp, text).map_err(|e| e.to_string())?;
    std::fs::rename(&tmp, &file).map_err(|e| e.to_string())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .invoke_handler(tauri::generate_handler![music_library_load, music_library_save])
        .run(tauri::generate_context!())
        .expect("cloud-media-center: the Tauri runtime failed to start");
}
