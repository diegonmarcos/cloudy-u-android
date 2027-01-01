# Cloud Socials (#2527)

Every social account in one app, Kotlin Multiplatform (Android + wasm). The accounts are declared in
`app/src/main/assets/socials/socials.json`; the tabs in `build.json::ui`. Each account's page opens embedded in its own
WebView profile (its own sign-in store). Counts come from the public mySocials page's data files.
