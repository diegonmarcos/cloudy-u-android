#!/usr/bin/env bash
# web-parity-guard.test (#2203): green on a conforming synthetic app, red naming P1..P4 on each break.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-web-parity-guard.py"
export PYTHONDONTWRITEBYTECODE=1
F_=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F_=$((F_+1)); }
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

# ── #2463: the held sources (G2 G5 G7) and the freeze ──
stage2() {
  stage; local S="$T/ac_cloud-sh"
  mkdir -p "$S/app/src/commonMain/kotlin" "$S/app/src/main/java" "$T/1_cicd/src/data" "$T/ab_cloud-libs-shared/libs"
  cp -r "$ROOT/ab_cloud-libs-shared/libs/platform" "$T/ab_cloud-libs-shared/libs/"
  echo '{"name":"cloud-sh","web":{"kind":"none","reason":"x"},"modules":{"app":{"type":"application"}}}' > "$S/build.json"
  printf 'package com.x\n@Composable fun AppRoot(p: AppPlatform, start: String?) { Text(platformIoName()) }\n' > "$S/app/src/commonMain/kotlin/AppRoot.kt"
  printf 'package com.x\ninternal fun platformIoName(): String = "io"\n' > "$S/app/src/main/java/Twin.kt"
  mkdir -p "$S/app/src/wasmJsMain/kotlin"; printf 'package com.x\ninternal fun platformIoName(): String = "default"\n' > "$S/app/src/wasmJsMain/kotlin/Twin.kt"
  printf 'class MainActivity : ComponentActivity() {\n  override fun onCreate(b: Bundle?) { super.onCreate(b); setContent { AppRoot(AndroidAppPlatform(this, docs), null) } }\n}\n' > "$S/app/src/main/java/MainActivity.kt"
  echo '{"shim_allowed":["android.util.Log"]}' > "$T/1_cicd/src/data/wasm-migration.json"
  echo '{"shells":["ac_cloud-fix"],"count":1,"unshared":[],"unshared_count":0,"shared_source":["ac_cloud-sh"],"ui_in_common":["ac_cloud-sh"]}' > "$T/1_cicd/src/data/web-shell-remaining.json"
  printf 'pluginManagement {}\n' > "$A/web/settings.gradle.kts"
  # #2456 a remaining web root compiles its app's own commonMain and publishes nothing
  sed -i 's/"kind":"wasm"/"kind":"none"/' "$A/build.json"
  echo 'wasmJsMain { kotlin.srcDir("../app/src/commonMain/kotlin") }' >> "$A/web/build.gradle.kts"
  mkdir -p "$A/app/src/commonMain/kotlin"; printf 'package com.fix\nval own = 1\n' > "$A/app/src/commonMain/kotlin/Own.kt"
}
S="$T/ac_cloud-sh"
F="$T/1_cicd/src/data/web-shell-remaining.json"
stage2; out="$(python3 "$GUARD" "$T")"; [ $? -eq 0 ] && ok "held sources and freeze pass with no wasm declared" || bad "clean state is red: $out"
stage2; printf '@Composable fun Screen() {}\n' > "$S/app/src/main/java/Screen.kt"; expect "G2 " "G2 an Android-only screen file"
stage2; sed -i 's/AppRoot(AndroidAppPlatform(this, docs), null)/ShopShell()/' "$S/app/src/main/java/MainActivity.kt"; expect "G2 " "G2 setContent not calling AppRoot"
stage2; rm -rf "$S/app/src/commonMain"; expect "G2 " "G2 a held app whose commonMain is gone"
stage2; printf 'package com.x\nval label = "lives in the Android app"\n' > "$S/app/src/commonMain/kotlin/L.kt"; expect "G5 " "G5 stand-in text in shared source"
stage2; printf 'package com.x\nval label = f(placeholder = "Mock data here")\n' > "$S/app/src/commonMain/kotlin/L.kt"; expect "G5 " "G5 stand-in text handed to a parameter named placeholder"
stage2; rm "$S/app/src/wasmJsMain/kotlin/Twin.kt"; expect "G7 " "G7 a platform function with no browser twin"
stage2; sed -i 's/: String = "default"/: Int = 0/' "$S/app/src/wasmJsMain/kotlin/Twin.kt"; expect "G7 " "G7 twins with different signatures"
stage2; mkdir -p "$T/ac_cloud-new/web"; printf 'x\n' > "$T/ac_cloud-new/web/settings.gradle.kts"; expect "F1 " "F1 a new hand-written web shell"
stage2; sed -i '/srcDir/d' "$A/web/build.gradle.kts"; expect "F4 " "F4 a web folder that does not compile the app's own sources"
stage2; sed -i 's|^wasmJsMain|// wasmJsMain|' "$A/web/build.gradle.kts"; expect "F4 " "F4 a commented-out srcDir does not count"
stage2; rm -rf "$A/app"; expect "F4 " "F4 a web folder of an app with no commonMain"
stage2; sed -i 's/"unshared":\[\],"unshared_count":0/"unshared":["ac_cloud-mock"],"unshared_count":1/' "$F"; mkdir -p "$T/ac_cloud-mock"; echo '{"name":"cloud-mock","web":{"kind":"wasm","dir":"web"}}' > "$T/ac_cloud-mock/build.json"; expect "F2 " "F2 listing a mock wasm page does not excuse it"
manifest() { mkdir -p "$T/aa_cloud-superapp/data"; echo "{\"apps\":[{\"id\":\"x\",\"assets\":{\"wasm\":\"$1\"}}]}" > "$T/aa_cloud-superapp/data/constellation-fleet.json"; }
stage2; manifest Cloud-Mock.wasm.zip; expect "F5 " "F5 a manifest row without a generated wasm"
stage2; mkdir -p "$T/ac_cloud-mock"; echo '{"name":"cloud-mock","web":{"kind":"wasm","dir":"web"}}' > "$T/ac_cloud-mock/build.json"; expect "F2 " "F2 a new mock wasm page"
# #2463 web.module: a page built by the app's own module (commonMain and wasmJsMain) passes; a module without either does not
own() { mkdir -p "$T/ac_cloud-own/app/src/commonMain" "$T/ac_cloud-own/app/src/wasmJsMain"; echo '{"name":"cloud-own","web":{"kind":"wasm","module":":app"}}' > "$T/ac_cloud-own/build.json"; echo 'val a = 1' > "$T/ac_cloud-own/app/src/commonMain/A.kt"; echo 'fun main() {}' > "$T/ac_cloud-own/app/src/wasmJsMain/Main.kt"; }
stage2; own; out="$(python3 "$GUARD" "$T")"; [ $? -eq 0 ] && ok "F2 a page built by the app's own module passes" || bad "own module page is red: $out"
stage2; own; rm "$T/ac_cloud-own/app/src/commonMain/A.kt"; expect "F2 " "F2 a module page with no commonMain"
stage2; own; rm "$T/ac_cloud-own/app/src/wasmJsMain/Main.kt"; expect "F2 " "F2 a module page with no web entry"
stage2; mkdir -p "$T/ac_cloud-c3/data"; echo '{"files":["a","b","c"]}' > "$T/ac_cloud-c3/data/web_shared.json"; expect "F3 " "F3 the hand-kept shared list comes back"
stage2; echo '{"shim_allowed":["android.util.Log","android.os.PowerManager"]}' > "$T/1_cicd/src/data/wasm-migration.json"; expect "S1 " "S1 a name added to shim_allowed"
stage2; sed -i 's/"count":1,/"count":2,/' "$F"; expect "F1 " "F1 a count raised above its list"

[ "$F_" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
