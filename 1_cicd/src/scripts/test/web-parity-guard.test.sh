#!/usr/bin/env bash
# web-parity-guard.test (#2203): green on a conforming synthetic app, red naming P1..P4 on each break.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-web-parity-guard.py"
export PYTHONDONTWRITEBYTECODE=1
F=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F=$((F+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT; T="$W/t"
stage() {
  rm -rf "$T"; local A="$T/ac_cloud-fix"
  mkdir -p "$A/web/src/wasmJsMain/kotlin" "$A/ui/src/commonMain/kotlin" "$A/ui/src/wasmJsMain/kotlin" "$A/data"
  echo '{"name":"cloud-fix","ui":{"sections":["a","b"],"bottom_nav":["a","b"],"default_section":"a"},"web":{"kind":"wasm","dir":"web","parity":true}}' > "$A/build.json"
  printf 'val x = rootProject.file("../build.json")\n// sections bottom_nav default_section\n' > "$A/web/build.gradle.kts"
  printf '@Composable fun WebRoot() { FixRoot() }\n' > "$A/web/src/wasmJsMain/kotlin/Main.kt"
  printf 'interface FixDataSource {\n  suspend fun hosts(): List<String>\n}\n' > "$A/ui/src/commonMain/kotlin/Ds.kt"
  printf '@DeclaredRoute("c3.example.org")\noverride suspend fun hosts(): List<String> = emptyList()\n' > "$A/ui/src/wasmJsMain/kotlin/Impl.kt"
  echo '{"caddy":{"routes":[{"host":"c3.example.org"}]}}' > "$A/data/routing_decl.json"
}
A="$T/ac_cloud-fix"
stage; python3 "$GUARD" "$T" >/dev/null && ok "conforming app passes" || bad "conforming app is red"
expect() { local out; out="$(python3 "$GUARD" "$T")"; [[ $? -ne 0 && "$out" == *"$1"* ]] && ok "$2" || bad "$2 not caught: $out"; }
stage; echo 'val s = "Infra 4 entries - sample data"' > "$A/web/src/wasmJsMain/kotlin/P.kt"; expect "P3 " "P3 sample data string"
stage; printf '@Composable fun Screen() {}\n' > "$A/web/src/wasmJsMain/kotlin/Screen.kt"; expect "P2 " "P2 composable outside commonMain"
stage; : > "$A/web/build.gradle.kts"; expect "P1 " "P1 nav not read from build.json"
stage; printf 'interface FixDataSource {\n  suspend fun hosts(): List<String>\n  suspend fun extra(): Int\n}\n' > "$A/ui/src/commonMain/kotlin/Ds.kt"; expect "P4 " "P4 method without a wasm route"
stage; sed -i 's/c3.example.org/nope.example.org/' "$A/ui/src/wasmJsMain/kotlin/Impl.kt"; expect "P4 " "P4 route not declared"

# ── #2216 v2: a shared app (its wasm is its own commonMain) and the Phase 0 freeze ──
stage2() {
  stage; local S="$T/ac_cloud-sh" P="$T/ab_cloud-libs-shared/libs/platform"
  mkdir -p "$S/app/src/commonMain/kotlin" "$S/app/src/main/java" "$T/1_cicd/src/data" "$T/ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/android/util" "$T/ab_cloud-libs-shared/libs"
  cp -r "$ROOT/ab_cloud-libs-shared/libs/platform" "$T/ab_cloud-libs-shared/libs/"
  echo '{"name":"cloud-sh","ui":{"sections":[{"id":"main","pages":[{"id":"home"},{"id":"radio"}]}],"bottom_nav":["main"],"default_section":"main"},"web":{"kind":"wasm","shared":true,"entry":"com.x.AppRoot","gh_asset":"Cloud-Sh.wasm.zip","portal_slug":"cloud-sh","size_budget_mb":20,"unavailable":[{"page":"radio","seam":"BLUETOOTH","reason":"a phone radio"}]},"modules":{"app":{"type":"application"}}}' > "$S/build.json"
  printf 'package com.x\n@Composable fun AppRoot(p: AppPlatform, start: String?) { Text(platformIoName()) }\n' > "$S/app/src/commonMain/kotlin/AppRoot.kt"
  printf 'package com.x\ninternal fun platformIoName(): String = "io"\n' > "$S/app/src/main/java/Twin.kt"
  mkdir -p "$S/app/src/wasmJsMain/kotlin"; printf 'package com.x\ninternal fun platformIoName(): String = "default"\n' > "$S/app/src/wasmJsMain/kotlin/Twin.kt"
  printf 'class MainActivity : ComponentActivity() {\n  override fun onCreate(b: Bundle?) { super.onCreate(b); setContent { AppRoot(AndroidAppPlatform(this, docs), null) } }\n}\n' > "$S/app/src/main/java/MainActivity.kt"
  printf 'package android.util\nobject Log { fun i(t: String, m: String): Int = 0 }\n' > "$T/ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/android/util/Log.kt"
  echo '{"shim_allowed":["android.util.Log"]}' > "$T/1_cicd/src/data/wasm-migration.json"
  echo '{"shells":["ac_cloud-fix"],"count":1,"unshared":[],"unshared_count":0}' > "$T/1_cicd/src/data/web-shell-remaining.json"
  printf 'pluginManagement {}\n' > "$A/web/settings.gradle.kts"
  # #2456 a remaining web root compiles its app's own commonMain and publishes nothing
  sed -i 's/"kind":"wasm"/"kind":"none"/' "$A/build.json"
  echo 'wasmJsMain { kotlin.srcDir("../app/src/commonMain/kotlin") }' >> "$A/web/build.gradle.kts"
  mkdir -p "$A/app/src/commonMain/kotlin"; printf 'package com.fix\nval own = 1\n' > "$A/app/src/commonMain/kotlin/Own.kt"
}
S="$T/ac_cloud-sh"
stage2; out="$(python3 "$GUARD" "$T")"; [ $? -eq 0 ] && ok "a conforming shared app and freeze pass" || bad "shared app is red: $out"
stage2; python3 "$GUARD" "$T" --app ac_cloud-sh >/dev/null && ok "--app passes the conforming shared app" || bad "--app red"
stage2; printf '@Composable fun Screen() {}\n' > "$S/app/src/main/java/Screen.kt"; expect "G2 " "G2 an Android-only screen file"
stage2; sed -i 's/AppRoot(AndroidAppPlatform(this, docs), null)/ShopShell()/' "$S/app/src/main/java/MainActivity.kt"; expect "G2 " "G2 setContent not calling AppRoot"
stage2; printf 'package com.x\nval label = "lives in the Android app"\n' > "$S/app/src/commonMain/kotlin/L.kt"; expect "G5 " "G5 stand-in text in shared source"
stage2; printf 'package com.x\nval label = f(placeholder = "Mock data here")\n' > "$S/app/src/commonMain/kotlin/L.kt"; expect "G5 " "G5 stand-in text handed to a parameter named placeholder"
stage2; rm "$S/app/src/wasmJsMain/kotlin/Twin.kt"; expect "G7 " "G7 a platform function with no browser twin"
stage2; sed -i 's/: String = "default"/: Int = 0/' "$S/app/src/wasmJsMain/kotlin/Twin.kt"; expect "G7 " "G7 twins with different signatures"
stage2; sed -i 's/"page":"radio"/"page":"nope"/' "$S/build.json"; expect "U " "U unavailable names an undeclared page"
stage2; sed -i 's/"seam":"BLUETOOTH"/"seam":"TELEPORT"/' "$S/build.json"; expect "U " "U unavailable names an unknown seam"
stage2; sed -i 's/"shared":true,/"shared":true,"dir":"web",/' "$S/build.json"; expect "E1 " "E1 a shared app that still declares a web dir"
stage2; mkdir -p "$T/ac_cloud-new/web"; printf 'x\n' > "$T/ac_cloud-new/web/settings.gradle.kts"; expect "F1 " "F1 a new hand-written web shell"
stage2; sed -i '/srcDir/d' "$A/web/build.gradle.kts"; expect "F4 " "F4 a web folder that does not compile the app's own sources"
stage2; sed -i 's|^wasmJsMain|// wasmJsMain|' "$A/web/build.gradle.kts"; expect "F4 " "F4 a commented-out srcDir does not count"
stage2; rm -rf "$A/app"; expect "F4 " "F4 a web folder of an app with no commonMain"
stage2; sed -i 's/"unshared":\[\],"unshared_count":0/"unshared":["ac_cloud-mock"],"unshared_count":1/' "$T/1_cicd/src/data/web-shell-remaining.json"; mkdir -p "$T/ac_cloud-mock"; echo '{"name":"cloud-mock","web":{"kind":"wasm","dir":"web"}}' > "$T/ac_cloud-mock/build.json"; expect "F2 " "F2 listing a mock wasm page does not excuse it"
manifest() { mkdir -p "$T/aa_cloud-superapp/data"; echo "{\"apps\":[{\"id\":\"x\",\"assets\":{\"wasm\":\"$1\"}}]}" > "$T/aa_cloud-superapp/data/constellation-fleet.json"; }
stage2; manifest Cloud-Sh.wasm.zip; out="$(python3 "$GUARD" "$T")"; [ $? -eq 0 ] && ok "F5 a manifest row of a generated wasm passes" || bad "F5 generated row is red: $out"
stage2; manifest Cloud-Mock.wasm.zip; expect "F5 " "F5 a manifest row without a generated wasm"
stage2; mkdir -p "$T/ac_cloud-mock"; echo '{"name":"cloud-mock","web":{"kind":"wasm","dir":"web"}}' > "$T/ac_cloud-mock/build.json"; expect "F2 " "F2 a new mock wasm page"
stage2; mkdir -p "$T/ac_cloud-c3/data"; echo '{"files":["a","b","c"]}' > "$T/ac_cloud-c3/data/web_shared.json"; expect "F3 " "F3 the hand-kept shared list comes back"
stage2; printf 'package android.util\nobject Log { fun i(t: String, m: String): Int = 0 }\nobject Slog\n' > "$T/ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/android/util/Log.kt"; expect "S1 " "S1 a shim name outside shim_allowed"
stage2; echo '{"shells":["ac_cloud-fix"],"count":2,"unshared":[],"unshared_count":0}' > "$T/1_cicd/src/data/web-shell-remaining.json"; expect "F1 " "F1 a count raised above its list"

# ── #2351 partial mode ──
B() { echo "{\"apps\":{\"ac_cloud-pt\":$1}}" > "$T/1_cicd/src/data/web-partial-baseline.json"; }
stage3() {
  stage2; local Q="$T/ac_cloud-pt"
  mkdir -p "$Q/app/src/commonMain/kotlin" "$Q/app/src/main/java"
  echo '{"name":"cloud-pt","ui":{"sections":[{"id":"gen","label":"Gen"},{"id":"send","label":"Send"}]},"web":{"kind":"wasm","shared":true,"partial":true,"screens_on_web":["gen"],"entry":"com.p.AppRoot","gh_asset":"P.wasm.zip","portal_slug":"cloud-pt","size_budget_mb":20},"modules":{"app":{"type":"application"}}}' > "$Q/build.json"
  printf 'package com.p\n@Composable fun AppRoot(p: AppPlatform, start: String?) { Box(Modifier.fleetPage("gen")) }\n' > "$Q/app/src/commonMain/kotlin/AppRoot.kt"
  printf '@Composable fun SendScreen() {}\nclass A { fun f() { setContent { Legacy() } } }\n' > "$Q/app/src/main/java/Send.kt"
  B '["send"]'
}
Q="$T/ac_cloud-pt"
stage3; out="$(python3 "$GUARD" "$T")"; [ $? -eq 0 ] && ok "a conforming partial app passes (screens still in src/main)" || bad "partial app is red: $out"
stage3; python3 "$GUARD" "$T" --app ac_cloud-pt >/dev/null && ok "--app passes the conforming partial app" || bad "--app partial red"
stage3; sed -i 's/"screens_on_web":\["gen"\]/"screens_on_web":["gen","nope"]/' "$Q/build.json"; expect "M1 " "M1 a listed screen that is no page of build.json::ui"
stage3; sed -i 's/"partial":true,/"partial":false,/' "$Q/build.json"; expect "M1 " "M1 a screen list without partial true"
stage3; sed -i 's/"shared":true,"partial"/"shared":false,"partial"/' "$Q/build.json"; expect "M1 " "M1 partial on an app whose wasm is not shared source"
stage3; sed -i 's/fleetPage("gen")/fleetPage("other")/' "$Q/app/src/commonMain/kotlin/AppRoot.kt"; expect "M2 " "M2 a listed screen that is not in commonMain"
stage3; mv "$Q/app/src/commonMain/kotlin/AppRoot.kt" "$Q/app/src/main/java/AppRoot.kt"; expect "M2 " "M2 the listed screen moved back to src/main"
stage3; sed -i 's/fun AppRoot/fun Other/' "$Q/app/src/commonMain/kotlin/AppRoot.kt"; expect "M2 " "M2 web.entry not a function of commonMain"
stage3; sed -i 's/"screens_on_web":\["gen"\]/"screens_on_web":[]/' "$Q/build.json"; expect "M3 " "M3 a screen taken off the web"
stage3; sed -i 's/{"id":"send","label":"Send"}/{"id":"send","label":"Send"},{"id":"new","label":"New"}/' "$Q/build.json"; expect "M3 " "M3 a new page that is not on the web"
stage3; B '["send","gen"]'; expect "M3 " "M3 a baseline still listing a migrated screen"
stage3; rm "$T/1_cicd/src/data/web-partial-baseline.json"; expect "M3 " "M3 a partial app with no baseline"
stage3; sed -i 's/"partial":true,"screens_on_web":\["gen"\],//' "$Q/build.json"; expect "M3 " "M3 a baseline entry for an app that is not partial"
stage3; sed -i 's/"partial":true,/"partial":true,"apk_link":"c3:\/\/{section}\/{page}","docs":{"apk_link":"build.json::web.apk_link"},/' "$Q/build.json"; python3 "$GUARD" "$T" >/dev/null && ok "a partial app with a link into the APK passes" || bad "apk_link is red"
stage3; sed -i 's/"partial":true,/"partial":true,"apk_link":"nowhere","docs":{"apk_link":"build.json::web.apk_link"},/' "$Q/build.json"; expect "M1 " "M1 apk_link that is no link template"
stage3; sed -i 's/"partial":true,/"partial":true,"apk_link":"c3:\/\/{page}",/' "$Q/build.json"; expect "or no link is drawn" "M1 apk_link that is not bundled for the page (the link is missing)"
stage3; sed -i 's/"shared":true,"entry"/"shared":true,"apk_link":"c3:\/\/x","entry"/' "$S/build.json"; expect "M1 " "M1 apk_link on an app that is not partial"
stage3; mkdir -p "$Q/web"; expect "M4 " "M4 a partial app with a hand-made web project"

[ "$F" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
