#!/usr/bin/env bash
# wasm-inject.test (#2463): the WASM-MANAGED job of an app whose own module builds its page (cloud-android-wasm-inject.py), and the engine's
# render pass for web.module (no ship-<name>-wasm.yml). Green on a fixture, red on each mutant. git, python3 and coreutils only.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
INJ="$ROOT/1_cicd/src/scripts/cloud-android-wasm-inject.py"
ENG="$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh"
export PYTHONDONTWRITEBYTECODE=1
F_=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F_=$((F_+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT; T="$W/t"; WF="$T/1_cicd/src/cicd/ship-cloud-fix.yml"
awk "/<<'PYWASM'/{f=1;next} /^PYWASM\$/{f=0} f" "$ENG" > "$W/render.py"
stage() {
  rm -rf "$T"; mkdir -p "$T/1_cicd/src/cicd" "$T/1_cicd/src/templates" "$T/1_cicd/src/scripts" "$T/1_cicd/src/data" "$T/ac_cloud-fix/app/src/commonMain" \
    "$T/ac_cloud-fix/app/src/wasmJsMain" "$T/libs/kit/src/commonMain" "$T/libs/jvm/src/main" "$T/aa_cloud-superapp/data"
  cp "$ROOT/1_cicd/src/templates/_wasm-job.yml.in" "$ROOT/1_cicd/src/templates/ship-wasm.yml.in" "$T/1_cicd/src/templates/"
  cp "$ROOT/1_cicd/src/scripts/cloud_android_app_dirs.py" "$T/1_cicd/src/scripts/"
  : > "$T/aa_cloud-superapp/data/constellation-fleet.json"; : > "$T/libs/kit/build.gradle"
  cat > "$T/ac_cloud-fix/build.json" <<'J'
{"name":"cloud-fix","modules":{"app":{},"libs:kit":{"dir":"../libs/kit"},"libs:jvm":{"dir":"../libs/jvm"}},
 "web":{"kind":"wasm","module":":app","host":"ubuntu-latest","artifact":"Cloud-Fix.wasm.zip","gh_asset":"Cloud-Fix.wasm.zip","portal_slug":"cloud-fix","entry":"index.html","size_budget_mb":20}}
J
  printf 'env:\n  WORK_DIR: ac_cloud-fix\njobs:\n  wave:\n    runs-on: x\n  lint:\n    runs-on: x\n  build_and_publish:\n    runs-on: x\n    steps:\n      - run: echo apk\n' > "$WF"
  cp "$WF" "$W/before.yml"
}
inject() { python3 "${I:-$INJ}" inject "$T" >/dev/null; }
cases() {  # every property of the written job; prints what is broken
  local b=""
  stage; inject || b="$b [inject]"
  grep -q '^    needs: \[wave, lint\]$' "$WF" || b="$b [needs]"
  grep -qF "if: needs.wave.outputs.go == 'true' && (github.event_name != 'workflow_dispatch' || inputs.create_release)" "$WF" || b="$b [publishing-off]"
  grep -qF 'publish-gate.sh check "ac_cloud-fix" "" --asset "Cloud-Fix.wasm.zip" --paths-from' "$WF" || b="$b [own-gate]"
  grep -q 'steps\.gate\.' "$WF" && b="$b [apk-gate]"
  for p in ac_cloud-fix/app libs/kit/src/commonMain libs/kit/build.gradle aa_cloud-superapp/data/constellation-fleet.json; do
    grep -qx "          $p" "$WF" || b="$b [input:$p]"; done
  grep -q '^          libs/jvm' "$WF" && b="$b [input-without-commonMain]"
  grep -q '^          ac_cloud-fix/app/src/' "$WF" && b="$b [input-twice]"
  for s in 'CLOUD_WEB_REQUIRE_DIST: "1"' 'productionExecutable' 'test -f "$CLOUD_WEB_DIST/index.html"' 'cloud-android-release-swap.sh' 'gh release view' \
           'publish-gate.sh stamp' 'cloud-web-refresh' 'bump-pages.yml' 'gradle -Pfleet.wasm=true :app:wasmJsBrowserDistribution'; do
    grep -qF -- "$s" "$WF" || b="$b [step:$s]"; done
  grep -q '^        id: publish$' "$WF" && b="$b [apk-publish-id]"
  cp "$WF" "$W/once.yml"; inject; cmp -s "$WF" "$W/once.yml" || b="$b [not-idempotent]"
  python3 "${I:-$INJ}" check "$T" >/dev/null || b="$b [check]"
  # the fence is all that was added: without it the workflow is the one before, so the APK identity does not move
  awk '/# ── WASM-MANAGED/{s=1} !s{print} /# ── end WASM-MANAGED/{s=0}' "$WF" | cmp -s - "$W/before.yml" || b="$b [outside-fence]"
  sed -i 's/"kind":"wasm"/"kind":"none"/' "$T/ac_cloud-fix/build.json"; inject; cmp -s "$WF" "$W/before.yml" || b="$b [not-stripped]"
  [ -z "$b" ] || { echo "$b"; return 1; }
}
out="$(cases)" && ok "the job is written, idempotent, fenced and removed with the declaration" || bad "job: $out"
stage; sed -i 's/,"entry":"index.html"//' "$T/ac_cloud-fix/build.json"; python3 "$INJ" inject "$T" >/dev/null 2>&1 && bad "a block without entry was injected" || ok "a block without entry is refused"
mutant() { # label, literal, replacement, file (the injector or the template)
  stage; rm -rf "$W/m"; mkdir -p "$W/m/1_cicd/src/scripts" "$W/m/1_cicd/src/templates"
  cp "$INJ" "$W/m/inj.py"; local t="$ROOT/1_cicd/src/templates/_wasm-job.yml.in" src="${4:-$INJ}"
  python3 - "$src" "$W/m/mutated" "$2" "$3" <<'PY' || { bad "$1: mutation did not apply"; return; }
import sys
s = open(sys.argv[1]).read()
if sys.argv[3] not in s: sys.exit(1)
open(sys.argv[2], "w").write(s.replace(sys.argv[3], sys.argv[4]))
PY
  if [ "$src" = "$INJ" ]; then I="$W/m/mutated" cases >/dev/null && bad "$1 stayed green" || ok "red: $1"
  else sed "s|^TEMPLATE = .*|TEMPLATE = \"$W/m/mutated\"|" "$INJ" > "$W/m/inj.py"; I="$W/m/inj.py" cases >/dev/null && bad "$1 stayed green" || ok "red: $1"; fi
}
mutant "publishes with publishing off" " || inputs.create_release)" " || true)" "$ROOT/1_cicd/src/templates/_wasm-job.yml.in"
mutant "no upload verification" 'gh release view' 'true' "$ROOT/1_cicd/src/templates/_wasm-job.yml.in"
mutant "dist may be absent" 'CLOUD_WEB_REQUIRE_DIST: "1"' 'CLOUD_WEB_REQUIRE_DIST: "0"' "$ROOT/1_cicd/src/templates/_wasm-job.yml.in"
mutant "fleet manifest not weighed" '"aa_cloud-superapp/data/constellation-fleet.json"}' '"aa_cloud-superapp"}'
mutant "libs not weighed" 'if os.path.isdir(os.path.join(root, d, "src/commonMain")):' 'if False:'
mutant "never stripped" 'return text, base
    if not' 'return text, text
    if not'

# the engine's render pass: web.module renders no ship-<name>-wasm.yml, deletes a stale one, and refuses dir beside module
render() { python3 "${R:-$W/render.py}" "$T"; }
engine() {
  local b="" s="$T/1_cicd/src/cicd/ship-cloud-fix-wasm.yml"
  stage; : > "$s"; render >/dev/null 2>&1 || b="$b [red-on-valid]"; [ -e "$s" ] && b="$b [stale-kept]"
  stage; sed -i 's/"module":":app"/"module":":app","dir":"app"/' "$T/ac_cloud-fix/build.json"; render >/dev/null 2>&1 && b="$b [dir-and-module]"
  stage; sed -i 's/,"portal_slug":"cloud-fix"//' "$T/ac_cloud-fix/build.json"; render >/dev/null 2>&1 && b="$b [missing-key]"
  [ -z "$b" ] || { echo "$b"; return 1; }
}
out="$(engine)" && ok "the engine renders no wasm workflow for web.module and refuses a bad block" || bad "engine: $out"
emutant() { python3 - "$W/render.py" "$W/r.py" "$2" "$3" <<'PY' || { bad "$1: mutation did not apply"; return; }
import sys
s = open(sys.argv[1]).read()
if sys.argv[3] not in s: sys.exit(1)
open(sys.argv[2], "w").write(s.replace(sys.argv[3], sys.argv[4], 1))
PY
  R="$W/r.py" engine >/dev/null && bad "$1 stayed green" || ok "red: $1"; }
emutant "stale workflow kept" "os.remove(stale)" "pass"
emutant "dir with module accepted" 'if web.get("dir"):' 'if False:'
emutant "keys not required" 'if missing or not config.get("name"):' 'if False:'
[ "$F_" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
