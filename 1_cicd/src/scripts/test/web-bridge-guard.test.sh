#!/usr/bin/env bash
# web-bridge-guard.test (#2463): green on the real tree and a clean fixture, red naming the rule on each piece of the bridge that comes back.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-web-bridge-guard.py"
export PYTHONDONTWRITEBYTECODE=1
F=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F=$((F+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT; T="$W/t"
stage() {
  rm -rf "$T"; mkdir -p "$T/1_cicd/src/scripts" "$T/ab_cloud-libs-shared/web" "$T/ac_cloud-fix"
  echo '{"web":{"kind":"none","reason":"x"}}' > "$T/ac_cloud-fix/build.json"
}
expect() { local out; out="$(python3 "$GUARD" "$T")"; [[ $? -ne 0 && "$out" == *"$1"* ]] && ok "$2" || bad "$2 not caught: $out"; }
python3 "$GUARD" "$ROOT" && ok "the real tree has no bridge" || bad "the real tree is red"
stage; python3 "$GUARD" "$T" >/dev/null && ok "no wasm declared is clean" || bad "clean fixture is red"
stage; : > "$T/1_cicd/src/scripts/cloud-android-web-root.py"; expect "B1 " "B1 the generator comes back"
stage; mkdir -p "$T/ab_cloud-libs-shared/web/web-root"; expect "B2 " "B2 the templates come back"
stage; mkdir -p "$T/ac_cloud-fix/android-shim"; expect "B3 " "B3 a shim comes back elsewhere"
W3="$T/ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin"
stage; mkdir -p "$W3/android/util"; : > "$W3/android/util/Base64.kt"; python3 "$GUARD" "$T" >/dev/null && ok "a kept shim file is clean" || bad "a kept shim file is red"
stage; mkdir -p "$W3/android/util"; : > "$W3/android/util/Log.kt"; expect "B3 " "B3 a deleted shim file comes back"
stage; echo '{"web":{"kind":"wasm","shared":true}}' > "$T/ac_cloud-fix/build.json"; expect "B4 " "B4 web.shared comes back"
[ "$F" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
