#!/usr/bin/env bash
# Tester #2024: cloud-android-robolectric-cache.py puts the cache step before every JVM unit-test step of a
# ship workflow, is idempotent, leaves everything else byte-identical, and its check goes red on each mutation.
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
PY="$ROOT/1_cicd/src/scripts/cloud-android-robolectric-cache.py"
ACT="$ROOT/1_cicd/src/actions/robolectric-cache/action.yml"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mk() { mkdir -p "$T/1_cicd/src/cicd" "$T/1_cicd/dist/cicd" "$T/.github/workflows"; }
mk
cat > "$T/1_cicd/src/cicd/ship-demo.yml" <<'YML'
jobs:
  build:
    steps:
      - name: Checkout
        uses: actions/checkout@v4
      # the unit suite
      - name: JVM unit tests (fatal on failure)
        run: sh 1_cicd/dist/scripts/cloud-android-test-engine.sh unit "$WORK_DIR"
      - name: Upload
        # mentions testDebugUnitTest in a comment only
        run: echo done
  second:
    steps:
      - name: Fork unit tests
        run: |
          ./wrapper --no-daemon :app:testFdroidDebugUnitTest
YML
cp "$T/1_cicd/src/cicd/ship-demo.yml" "$T/orig.yml"
printf 'jobs:\n  x:\n    steps:\n      - name: unit\n        run: sh cloud-android-test-engine.sh unit x\n' > "$T/1_cicd/src/cicd/other-mutation.yml"

python3 "$PY" inject "$T" >/dev/null
F="$T/1_cicd/src/cicd/ship-demo.yml"
[ "$(grep -c 'uses: ./.github/actions/robolectric-cache' "$F")" = 2 ] && ok "one cache step per unit-test step (the engine's unit mode and a named UnitTest task)" || bad "expected 2 cache steps, got $(grep -c 'uses: ./.github/actions/robolectric-cache' "$F")"
# the block sits before the unit step (and above its own comment), never after it
python3 - "$F" <<'PY' && ok "each block is right before its unit step" || bad "a block is not right before its unit step"
import sys
l = open(sys.argv[1]).read().split("\n")
ends = [i for i, x in enumerate(l) if "end MANAGED-ROBOLECTRIC-CACHE" in x]
nxt = []
for e in ends:
    k = e + 1
    while l[k].startswith("      #"): k += 1
    nxt.append(l[k].strip())
sys.exit(0 if nxt == ["- name: JVM unit tests (fatal on failure)", "- name: Fork unit tests"] else 1)
PY
grep -v 'MANAGED-ROBOLECTRIC-CACHE\|Robolectric downloads android-all\|cache holds it\|Robolectric versions and SDK levels\|robolectric-cache/action.yml, never this block\|Cache Robolectric android-all\|uses: ./.github/actions/robolectric-cache' "$F" | cmp -s - "$T/orig.yml" && ok "nothing but the block was added" || bad "the workflow changed beyond the block"
cp "$F" "$T/once.yml"; python3 "$PY" inject "$T" >/dev/null; cmp -s "$F" "$T/once.yml" && ok "idempotent" || bad "a second inject changed the file"
cmp -s "$T/1_cicd/src/cicd/other-mutation.yml" <(printf 'jobs:\n  x:\n    steps:\n      - name: unit\n        run: sh cloud-android-test-engine.sh unit x\n') && ok "a workflow that is not a ship workflow is left alone" || bad "a non-ship workflow was rewritten"
cp "$F" "$T/1_cicd/dist/cicd/ship-demo.yml"; cp "$F" "$T/.github/workflows/ship-demo.yml"
python3 "$PY" check "$T" 2>/dev/null && ok "check is green on the injected tree" || bad "check is red on the injected tree"
# mutations: each must turn check red
cp "$T/orig.yml" "$T/.github/workflows/ship-demo.yml"
python3 "$PY" check "$T" 2>/dev/null && bad "mutation stayed green: the committed workflow lost the block" || ok "mutation red: the committed workflow lost the block"
cp "$F" "$T/.github/workflows/ship-demo.yml"
python3 - "$T/1_cicd/dist/cicd/ship-demo.yml" <<'PY'
import sys
p = sys.argv[1]; l = open(p).read().split("\n")
b = l.index(next(x for x in l if "MANAGED-ROBOLECTRIC-CACHE: injected" in x)); e = l.index(next(x for x in l if "end MANAGED-ROBOLECTRIC-CACHE" in x))
blk = l[b:e + 1]; del l[b:e + 1]
at = l.index("      - name: Upload"); l[at:at] = blk   # moved AFTER the unit step
open(p, "w").write("\n".join(l))
PY
python3 "$PY" check "$T" 2>/dev/null && bad "mutation stayed green: the block moved after the unit step" || ok "mutation red: the block moved after the unit step"
# the action caches only Robolectric's directory and keys on versions and SDK levels
grep -qF 'path: ~/.m2/repository/org/robolectric' "$ACT" && ok "the action caches ~/.m2/repository/org/robolectric only" || bad "the cached path changed"
[ "$(grep -c '^        path:' "$ACT")" = 1 ] && ok "one cached path" || bad "more than one cached path"
grep -qF 'key: robolectric-android-all-${{ steps.key.outputs.scope }}-${{ steps.key.outputs.hash }}' "$ACT" && ok "keyed per app on the declared versions and SDK levels" || bad "the cache key changed"
# the key really moves with a declared version and with an SDK level
keyof() { ( cd "$1" && WORK_DIR=app GITHUB_OUTPUT=/dev/null bash -c "$(python3 - "$ACT" <<'PY'
import sys, re
t = open(sys.argv[1]).read()
m = re.search(r"id: key\n      shell: bash\n      run: \|\n((?:        .*\n|\n)+)", t)
print("\n".join(x[8:] for x in m.group(1).split("\n")))
PY
)" | sed -n 's/.*key=//p' ); }
A="$T/a"; mkdir -p "$A/app/src/test"; echo "testImplementation 'org.robolectric:robolectric:4.16.1'" > "$A/app/build.gradle"; echo '@Config(sdk = [34])' > "$A/app/src/test/T.kt"
k1="$(keyof "$A")"; sed -i 's/4.16.1/4.17/' "$A/app/build.gradle"; k2="$(keyof "$A")"; echo '@Config(sdk = [35])' > "$A/app/src/test/U.kt"; k3="$(keyof "$A")"
[ -n "$k1" ] && [ "$k1" != "$k2" ] && [ "$k2" != "$k3" ] && ok "the key changes with the Robolectric version and with an SDK level ($k1)" || bad "the key did not move: '$k1' '$k2' '$k3'"
[ "$(keyof "$A")" = "$k3" ] && ok "the key is stable for the same declarations" || bad "the key is not stable"
# The key hashes the SET of levels and versions, not the number of files naming them (2026-12-09: the
# old pipeline deleted the newlines before sort -u, so every new test file rotated the key).
mkdir -p "$A/app/src/test/more"; printf '@Config(sdk = [34], application = Application::class)\n' > "$A/app/src/test/more/V.kt"
printf "testImplementation 'org.robolectric:robolectric:4.17'\n" > "$A/app/more.gradle.kts"
[ "$(keyof "$A")" = "$k3" ] && ok "one more file naming an already-declared level and version keeps the key" || bad "the key counts files instead of distinct declarations"
printf '@Config(sdk = [35, 34])\nclass W\n@Config(sdk = [ 34 ,35 ])\nclass X\n' > "$A/app/src/test/more/W.kt"
[ "$(keyof "$A")" = "$k3" ] && ok "order and spacing inside a level list do not move the key" || bad "order or spacing moved the key"
printf '@Config(sdk = [Build.VERSION_CODES.TIRAMISU])\n' > "$A/app/src/test/more/Y.kt"; k4="$(keyof "$A")"
[ "$k4" != "$k3" ] && ok "a level named by VERSION_CODES moves the key" || bad "a VERSION_CODES level is invisible to the key"
printf '@Config(sdk = {33, 34})\n' > "$A/app/src/test/more/Z.java"; k5="$(keyof "$A")"
[ "$k5" != "$k4" ] && ok "a Java brace level list moves the key" || bad "a Java level list is invisible to the key"
# mutation: the pre-2026-12-09 pipeline (tr -d of all whitespace before sort -u) counts files
MUT="$T/mut.yml"; sed "s/| sed 's\/\[\[:space:\]\]\/\/g' | sort -u/| tr -d '[:space:]' | sort -u/" "$ACT" > "$MUT"
grep -qF "tr -d '[:space:]' | sort -u" "$MUT" && ok "mutation built: whitespace and newlines deleted before sort -u" || bad "mutation not built"
mutkey() { ( cd "$1" && WORK_DIR=app GITHUB_OUTPUT=/dev/null bash -c "$(python3 - "$MUT" <<'PY'
import sys, re
t = open(sys.argv[1]).read()
m = re.search(r"id: key\n      shell: bash\n      run: \|\n((?:        .*\n|\n)+)", t)
print("\n".join(x[8:] for x in m.group(1).split("\n")))
PY
)" | sed -n 's/.*key=//p' ); }
m1="$(mutkey "$A")"; printf "testImplementation 'org.robolectric:robolectric:4.17'\n" > "$A/app/again.gradle.kts"; m2="$(mutkey "$A")"; k6="$(keyof "$A")"
[ "$m1" != "$m2" ] && [ "$k6" = "$k5" ] && ok "mutation red: the old pipeline rotates the key on a repeated version, the fixed one does not" || bad "mutation not told apart: old '$m1' '$m2', fixed '$k5' '$k6'"
# The report step can never fail a ship: run its script the way the runner does (bash -e -o pipefail) on a
# cache MISS, where the directory does not exist (that is what killed run 46836680131 on both ABIs).
REPORT="$T/report.sh"
awk '/- name: Say what the cache held/ {s=1} s && /^      run: \|/ {r=1; next} r {sub(/^        /, ""); print}' "$ACT" > "$REPORT"
[ -s "$REPORT" ] && ok "the report step's script was read from the action" || bad "no report script found in the action"
H="$T/home-miss"; mkdir -p "$H"
out="$(HOME="$H" ROBOLECTRIC_CACHE_HIT="" bash -e -o pipefail "$REPORT" 2>&1)"; rc=$?
[ "$rc" = 0 ] && ok "the report exits 0 on a cache miss under -e -o pipefail" || bad "the report exits $rc on a miss: $out"
case "$out" in *MISS*) ok "a miss is reported as a miss" ;; *) bad "a miss is not reported: $out" ;; esac
J="$H/.m2/repository/org/robolectric/android-all-instrumented/x"; mkdir -p "$J"; : > "$J/android-all-instrumented-x.jar"
out="$(HOME="$H" ROBOLECTRIC_CACHE_HIT="true" bash -e -o pipefail "$REPORT" 2>&1)"
case "$out" in *"exact key hit"*"1 jar(s)"*"android-all-instrumented-x.jar"*) ok "an exact hit names the restored jar" ;; *) bad "a hit is not reported: $out" ;; esac
out="$(HOME="$H" ROBOLECTRIC_CACHE_HIT="false" bash -e -o pipefail "$REPORT" 2>&1)"
case "$out" in *"restore-keys"*) ok "a restore-key match is told apart from an exact hit" ;; *) bad "a partial restore is not reported: $out" ;; esac
# mutation: the report as first shipped (find on a missing directory, unguarded) does fail under the runner's shell
printf '%s\n' 'd="$HOME/.m2/repository/org/robolectric"' 'n="$(find "$d" -name "*.jar" 2>/dev/null | wc -l | tr -d " ")"' 'echo "$n"' > "$T/old-report.sh"
if HOME="$T/home-none" bash -e -o pipefail "$T/old-report.sh" >/dev/null 2>&1; then bad "mutation stayed green: the unguarded report"; else ok "mutation red: the unguarded report fails on a miss"; fi
grep -q 'ROBOLECTRIC_CACHE_HIT: ${{ steps.cache.outputs.cache-hit }}' "$ACT" && grep -q '^      id: cache$' "$ACT" && ok "the report reads the hit flag of the step with id cache" || bad "the report does not read steps.cache.outputs.cache-hit"
grep -A1 -- '- name: Say what the cache held' "$ACT" | grep -q 'if: always()' && ok "the report runs whatever happened before it" || bad "the report is conditional"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
