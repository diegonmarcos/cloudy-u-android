// Nothing of the fleet's is baked at build time: the pages and their data are
// static files under ../web, which tauri.conf.json::build.frontendDist bundles.
fn main() {
    // 16 KB page size (Android 15+, 1_cicd/src/data/page-size-guard.json): the NDK's default is 4 KB. Given here, not as
    // RUSTFLAGS, so it holds whatever environment the tauri CLI hands cargo.
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        println!("cargo:rustc-cdylib-link-arg=-Wl,-z,max-page-size=16384");
    }
    tauri_build::build()
}
