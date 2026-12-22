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
  echo '{"shells":["ac_cloud-fix"],"count":1,"unshared":["ac_cloud-fix"],"unshared_count":1,"web_shared_files_max":2}' > "$T/1_cicd/src/data/web-shell-remaining.json"
  printf 'pluginManagement {}\n' > "$A/web/settings.gradle.kts"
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
stage2; mkdir -p "$T/ac_cloud-mock"; echo '{"name":"cloud-mock","web":{"kind":"wasm","dir":"web"}}' > "$T/ac_cloud-mock/build.json"; expect "F2 " "F2 a new mock wasm page"
stage2; mkdir -p "$T/ac_cloud-c3/data"; echo '{"files":["a","b","c"]}' > "$T/ac_cloud-c3/data/web_shared.json"; expect "F3 " "F3 the hand-kept shared list grows"
stage2; printf 'package android.util\nobject Log { fun i(t: String, m: String): Int = 0 }\nobject Slog\n' > "$T/ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/android/util/Log.kt"; expect "S1 " "S1 a shim name outside shim_allowed"
stage2; echo '{"shells":["ac_cloud-fix"],"count":2,"unshared":["ac_cloud-fix"],"unshared_count":1,"web_shared_files_max":2}' > "$T/1_cicd/src/data/web-shell-remaining.json"; expect "F1 " "F1 a count raised above its list"
[ "$F" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
