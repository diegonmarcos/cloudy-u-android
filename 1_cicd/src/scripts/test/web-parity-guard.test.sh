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
[ "$F" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
