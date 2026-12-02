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
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
