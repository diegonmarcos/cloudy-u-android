# One source for the APK and the web page (commonMain app template, #2361)

The template is `ac_cloud-shopping`. Copy its shape; no app carries a `web/` project.

## 1. Files

| Path in the app | Holds |
|---|---|
| `app/src/commonMain/kotlin/<pkg>/AppRoot.kt` | `@Composable fun AppRoot(platform: AppPlatform, start: String?)`: provides `LocalAppPlatform`, applies the theme, routes to every page |
| `app/src/commonMain/kotlin/...` | every screen, model, store and piece of logic |
| `app/src/main/java/.../MainActivity.kt` | builds `AndroidAppPlatform(this, docs, stores)`, calls `FleetPlatform.install`, then `setContent { AppRoot(platform, null) }` and nothing else |
| `app/src/wasmJsMain/kotlin/...` | browser twins of the app's own `platform*()` seams, only if it has any |
| `app/build.gradle` | `sourceSets.main.kotlin.srcDirs += 'src/commonMain/kotlin'` and `implementation project(':libs:platform')` |

`AndroidStores` maps each seam store name onto the SharedPreferences file the app already writes, so nothing saved is lost.

## 2. build.json

`modules` lists `libs:platform` (with `libs:web-core` and `libs:location-client`, which it compiles) beside the app's other libs.

```json
"web": {
  "kind": "wasm", "shared": true,
  "entry": "com.example.app.AppRoot",
  "artifact": "App.wasm.zip", "gh_asset": "App.wasm.zip",
  "portal_slug": "app", "size_budget_mb": 20,
  "docs": { "ui": "build.json::ui" }
}
```

`docs` are the documents both targets read through `platform.docs`. Nothing private may be bundled (the generator refuses it).
The ship workflow's `WASM-MANAGED` job is injected from this block (`cloud-android-wasm-inject.py`, run by the ship workflow engine).

## 3. Seams (libs:platform)

`java.time` -> `FleetDate`, `FleetCalendar`, `FleetClock`. `String.format` -> `fleetFormat`, `FleetFmt.number/currency/percent`.
`BigDecimal` -> `FleetBig`. HTTP -> `platform.http`, `FleetRoute` (mesh first; the bearer goes to the public leg only).
Files -> `platform.files`. Preferences -> `platform.kv`, secrets -> `platform.secure`. Intents -> `platform.actions`.
`R` colours and strings -> `fleetColor`, `fleetString`, `FleetTheme` (the generated root also builds `R`, but the purity guard
forbids `R` in the commonMain of an app listed in `baseline.apps`). Anything missing gets one seam in `libs:platform`, never a per-app copy.
Not covered yet: fonts (`res/font`).

## 4. Parity fixtures

The pages are the leaf pages of `build.json::ui`. `<app>/test/fixtures/replies.json` records the HTTP answers both targets render from:
`{"<url>": {"code": 200, "body": "..."}}`; `kv.json` beside it seeds the stores (`{"<store>": {"<key>": "<value>"}}`). The ship opens every page on
Robolectric and in headless Chrome and requires equal semantics and pictures within 2%.

## 5. Ratchet

Add the app to `1_cicd/src/data/wasm-migration.json::baseline.apps` with its non-blank commonMain line count. It only goes up.
An app may import its own namespace, `libs:platform` and the shared commonMain libs the guard names.
Run `python3 1_cicd/src/scripts/cloud-android-wasm-purity-guard.py .`.

## 6. Probe before the one push

Builds run in CI only. Commit the change as a patch to `1_cicd/src/data/wip/<name>.patch` (a path no ship watches), then dispatch
`wasm-platform-compile.yml` with `patch_path`. It compiles both targets, runs the tests and runs each shared app's full wasm ship
with publishing off. When green, push the change itself and delete the patch in the same commit.
