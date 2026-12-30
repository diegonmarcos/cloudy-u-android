#!/usr/bin/env bash
# wasm-staleness-guard.test (#2203): the guard is green on a fresh page and red, naming the rule,
# when the sidecar is missing, names no commit, or trails a commit on the trigger paths.
# git, python3 and coreutils only; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-wasm-staleness-guard.py"
[ -f "$GUARD" ] || { echo "ERROR missing $GUARD"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1 GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
T="$W/t"; S="$W/side"; mkdir -p "$T/ac_cloud-fix/web" "$T/ac_cloud-fix/app" "$T/1_cicd/src/cicd" "$S"
cat > "$T/ac_cloud-fix/build.json" <<'J'
{"name":"cloud-fix","web":{"kind":"wasm","dir":"web","gh_asset":"Cloud-Fix.wasm.zip"}}
J
cat > "$T/1_cicd/src/cicd/ship-cloud-fix-wasm.yml" <<'Y'
on:
  workflow_dispatch: {}
  push:
    branches: [main]
    paths:
      - "ac_cloud-fix/web/**"
      - "ac_cloud-fix/app/**"
jobs: {}
Y
echo a > "$T/ac_cloud-fix/web/a.kt"; echo a > "$T/ac_cloud-fix/app/a.kt"
git -C "$T" init -q . && git -C "$T" add -A && git -C "$T" commit -qm one --date="2020-01-01T00:00:00"
GIT_COMMITTER_DATE="2020-01-01T00:00:00" git -C "$T" commit -q --amend -m one --date="2020-01-01T00:00:00"
C1="$(git -C "$T" rev-parse HEAD)"
run() { python3 "$GUARD" --root "$T" --sidecars "$S" --grace-minutes 0; }
printf 'identity\n%s\n' "$C1" > "$S/Cloud-Fix.wasm.zip.source"
run >/dev/null && ok "fresh page passes" || fail "fresh page is red"
rm "$S/Cloud-Fix.wasm.zip.source"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S1 ac_cloud-fix"* ]] && ok "S1 a page never published is red" || fail "S1 not caught: $out"
printf 'identity\nnot-a-sha\n' > "$S/Cloud-Fix.wasm.zip.source"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S2 ac_cloud-fix"* ]] && ok "S2 a sidecar without a commit is red" || fail "S2 not caught: $out"
printf 'identity\n%s\n' "$C1" > "$S/Cloud-Fix.wasm.zip.source"
echo b > "$T/ac_cloud-fix/app/a.kt"; git -C "$T" commit -qam two --date="2020-01-02T00:00:00"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S3 ac_cloud-fix"* ]] && ok "S3 an app/ change after the published commit is red" || fail "S3 not caught: $out"
C2="$(git -C "$T" rev-parse HEAD)"
printf 'identity\n%s\n' "$C2" > "$S/Cloud-Fix.wasm.zip.source"
run >/dev/null && ok "republished page is green again" || fail "republished page still red"
echo x > "$T/README"; git -C "$T" add README; git -C "$T" commit -qm three
run >/dev/null && ok "a commit outside the trigger paths does not make it stale" || fail "unrelated commit made it red"
# S1 first publish: pending only while the newest ship run holding the declaring commit is queued or running, within the grace
rm "$S/Cloud-Fix.wasm.zip.source"
R="$W/runs"; mkdir -p "$R"
HEAD_SHA="$(git -C "$T" rev-parse HEAD)"
BEFORE="$(git -C "$T" commit-tree "$HEAD_SHA^{tree}" -m unrelated)"   # a head without the declaring commit
r() { printf '{"id":%s,"status":"%s","conclusion":%s,"head_sha":"%s"}' "$1" "$2" "$3" "${4:-$HEAD_SHA}"; }
runs() { local IFS=,; printf '{"workflow_runs":[%s]}' "$*" > "$R/ship-cloud-fix-wasm.yml.json"; }
first() { python3 "${G:-$GUARD}" --root "$T" --sidecars "$S" --runs "$R" --grace-minutes "${1:-100000000}"; }
cases() {
    local bad="" n out
    want() { # label, expected exit, grace
        out="$(first "${3:-}" 2>&1)"; n=$?
        [ "$n" = "$2" ] && { [ "$2" != 0 ] || [[ "$out" == *"::notice::S1 ac_cloud-fix"* ]]; } || bad="$bad [$1]"
    }
    runs "$(r 1 queued null)";                                          want "queued is pending" 0
    runs "$(r 1 in_progress null)";                                     want "running is pending" 0
    runs "$(r 1 completed '"failure"')" "$(r 2 queued null)";           want "a newer run after a failure is pending" 0
    runs "$(r 1 completed '"failure"')";                                want "failed is red" 1
    runs "$(r 1 completed '"cancelled"')";                              want "cancelled is red" 1
    runs "$(r 1 in_progress null)" "$(r 2 completed '"failure"')";      want "the newest run decides" 1
    runs "$(r 1 completed '"success"')";                                want "green without publishing is red" 1
    rm -f "$R"/*;                                                       want "no ship run is red" 1
    runs "$(r 1 queued null "$BEFORE")";                                want "a run without the declaring commit is red" 1
    runs "$(r 1 queued null)";                                          want "queued past the grace is red" 1 0
    echo junk > "$R/ship-cloud-fix-wasm.yml.json";                      want "unreadable runs are red" 1
    [ -z "$bad" ] || { echo "$bad"; return 1; }
}
out="$(cases)" && ok "S1 first publish: pending only with a ship queued or running, else red" || fail "S1 first publish: $out"
mutant() { # label, python literal to find, replacement
    python3 - "$GUARD" "$W/m.py" "$2" "$3" <<'PY' || { fail "$1: mutation did not apply"; return; }
import sys
s = open(sys.argv[1]).read()
if sys.argv[3] not in s: sys.exit(1)
open(sys.argv[2], "w").write(s.replace(sys.argv[3], sys.argv[4], 1))
PY
    G="$W/m.py" cases >/dev/null && fail "$1 stayed green" || ok "red: $1"
}
mutant "never pending"                'return True, why'                         'return False, why'
mutant "a finished run is pending"    'if run["status"] == "completed":'         'if False:'
mutant "no grace"                     'if time.time() - ct >= grace * 60:'       'if False:'
mutant "no run is pending"            'return False, "no ship run holds %s"'     'return True, "no ship run holds %s"'
mutant "any head counts"              'sha, r["head_sha"]).returncode == 0]'     'sha, r["head_sha"]).returncode >= 0]'
mutant "oldest run decides"           'run = max(runs'                           'run = min(runs'
mutant "unreadable runs are pending"  'return False, "the ship runs cannot'      'return True, "the ship runs cannot'
# #2463 web.module: the page is a job of the app's own Ship, stale on its gate inputs, not on the APK's other triggers
M="$W/m2"; MS="$W/ms"; mkdir -p "$M/ac_cloud-mod/app/src/main" "$M/ac_cloud-mod/app/src/test" "$M/ac_cloud-mod/test" "$M/1_cicd/src/cicd" "$MS"
echo '{"name":"cloud-mod","web":{"kind":"wasm","module":":app","gh_asset":"Cloud-Mod.wasm.zip"}}' > "$M/ac_cloud-mod/build.json"
cat > "$M/1_cicd/src/cicd/ship-cloud-mod.yml" <<'Y'
on:
  push:
    branches: [main]
    paths:
      # ── MANAGED-PATHS-HEADER: comment lines sit inside a generated APK Ship's list ──
      #   input: "1_cicd/src/cicd/ship-cloud-mod.yml"
      - "ac_cloud-mod/app/**"
      - "ac_cloud-mod/test/**"
      - "!ac_cloud-mod/.claude/**"
jobs:
  wasm:
    steps:
      - run: |
          cat > "$inputs" <<'INPUTS'
          aa_cloud-superapp/data/constellation-fleet.json
          ac_cloud-mod/app
          INPUTS
Y
echo 'plugins { }' > "$M/ac_cloud-mod/app/build.gradle"   # the identity drops a test set only of a module with a build file
echo a > "$M/ac_cloud-mod/app/src/main/a.kt"; echo a > "$M/ac_cloud-mod/app/src/test/t.kt"; echo a > "$M/ac_cloud-mod/test/x.sh"
git -C "$M" init -q . && git -C "$M" add -A && GIT_COMMITTER_DATE="2020-01-01T00:00:00" git -C "$M" commit -qm one --date="2020-01-01T00:00:00"
printf 'identity\n%s\n' "$(git -C "$M" rev-parse HEAD)" > "$MS/Cloud-Mod.wasm.zip.source"
mrun() { python3 "${G:-$GUARD}" --root "$M" --sidecars "$MS" --grace-minutes 0; }
change() { echo "$RANDOM$2" >> "$M/$1"; git -C "$M" commit -qam "$2" --date="2020-01-02T00:00:00"; }
mrun >/dev/null && ok "module page: fresh passes" || fail "module page: fresh is red"
change ac_cloud-mod/test/x.sh tester; change ac_cloud-mod/app/src/test/t.kt unit
mrun >/dev/null && ok "module page: a tester or unit-test edit does not make it stale" || fail "module page: a test edit made it stale"
# a test set the module's build file routes into main ships, so it counts
stamp() { printf 'identity\n%s\n' "$(git -C "$M" rev-parse HEAD)" > "$MS/Cloud-Mod.wasm.zip.source"; }
cp "$M/ac_cloud-mod/app/build.gradle" "$W/plain.gradle"
echo "android { sourceSets { main.java.srcDirs += 'src/test' } }" >> "$M/ac_cloud-mod/app/build.gradle"; git -C "$M" commit -qam route --date="2020-01-02T00:00:00"; stamp
change ac_cloud-mod/app/src/test/t.kt routed
out="$(mrun)"; [[ $? -ne 0 && "$out" == *"S3 ac_cloud-mod"* ]] && ok "module page: an edit of a test set routed into main is red" || fail "module page: routed test set not counted: $out"
cp "$(dirname "$GUARD")/cloud-android-source-identity.sh" "$W/"   # the mutant guards sit beside it
python3 - "$GUARD" "$W/m4.py" <<'PY'
import sys
s = open(sys.argv[1]).read(); o = 'for d in test_sets(root, app, watched)]'; assert o in s
open(sys.argv[2], "w").write(s.replace(o, 'for d in ["**/src/test", "**/src/androidTest"]]'))
PY
G="$W/m4.py" mrun >/dev/null && ok "red: routed test set excluded by a hardcoded list" || fail "mutant: a hardcoded exclusion list still counts the routed set"
cp "$W/plain.gradle" "$M/ac_cloud-mod/app/build.gradle"; git -C "$M" commit -qam unroute --date="2020-01-02T00:00:00"; stamp
change ac_cloud-mod/app/src/main/a.kt app
out="$(mrun)"; [[ $? -ne 0 && "$out" == *"S3 ac_cloud-mod"* ]] && ok "module page: an app edit after the published commit is red" || fail "module page: S3 not caught: $out"
python3 - "$GUARD" "$W/m3.py" <<'PY'
import sys
s = open(sys.argv[1]).read(); o = 'web.get("module") else "-wasm"'; assert o in s
open(sys.argv[2], "w").write(s.replace(o, 'False else "-wasm"'))
PY
out="$(G="$W/m3.py" mrun 2>&1)"; [[ "$out" == *"no trigger paths"* ]] && ok "red: module page read from a wasm workflow" || fail "mutant: module page read from a wasm workflow stayed green"
[ "$FAILURES" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
