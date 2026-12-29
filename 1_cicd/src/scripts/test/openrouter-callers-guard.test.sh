#!/usr/bin/env bash
# #2217 A1 tester: the OpenRouter callers guard must FAIL on each planted violation (R1..R7) and pass on a clean
# fixture and on the real tree. A gate whose red path is unproven enforces nothing.
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-openrouter-callers-guard.py"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok()  { pass=$((pass+1)); echo "PASS $1"; }
bad() { fail=$((fail+1)); echo "FAIL $1"; }

fixture() {  # a clean miniature tree with its own inventory
  rm -rf "$T/f"; mkdir -p "$T/f/app/src/main/java/x" "$T/f/app/src/test/java/x" "$T/f/data"
  echo 'val u = "https://openrouter.ai/api/v1/chat/completions"' > "$T/f/app/src/main/java/x/Call.kt"
  echo '// tests talk about openrouter.ai' > "$T/f/app/src/test/java/x/CallTest.kt"
  echo 'nothing to see' > "$T/f/app/src/main/java/x/Other.kt"
  cat > "$T/f/data/callers.json" <<'J'
{ "patterns": ["openrouter\\.ai", "OPENROUTER_API_KEY"], "exclude_re": "(^|/)build/", "test_path_re": "(/src/test/|\\.md$)",
  "main_code_re": "/src/main/.*\\.(kt|java)$", "ratchet": {"direct": 1, "relay": 0, "catalogue": 0, "key": 0},
  "callers": [
    {"path": "app/src/main/java/x/Call.kt", "class": "direct", "app": "x", "transport": "chat", "key_source": "own", "switch": "A5"},
    {"path": "app/src/test/java/x/CallTest.kt", "class": "reference", "app": "x", "transport": "test"} ] }
J
}
run() { python3 -I "$G" "$T/f" --data "$T/f/data/callers.json" > "$T/out" 2>&1; }
edit() { python3 -I - "$T/f/data/callers.json" "$1" <<'P'
import json, sys
p, expr = sys.argv[1], sys.argv[2]
d = json.load(open(p)); exec(expr); json.dump(d, open(p, "w"))
P
}
expect_red() { if run; then bad "$1 (guard stayed green)"; elif grep -q "FAIL $2" "$T/out"; then ok "$1"; else bad "$1 (red, but not $2: $(head -1 "$T/out"))"; fi; }

fixture; if run; then ok "clean fixture passes"; else bad "clean fixture: $(cat "$T/out")"; fi
fixture; echo 'export OPENROUTER_API_KEY=x' > "$T/f/app/src/main/java/x/New.kt"; expect_red "a new unlisted caller" "R1"
fixture; echo 'export OPENROUTER_API_KEY=x' > "$T/f/app/src/main/java/x/New.kt"
edit 'd["callers"].insert(1, {"path": "app/src/main/java/x/New.kt", "class": "direct", "app": "x", "transport": "t", "key_source": "k", "switch": "s"})'
expect_red "a new caller declared but over the ratchet" "R4"
fixture; echo 'switched' > "$T/f/app/src/main/java/x/Call.kt"; expect_red "a switched caller left on the list" "R2"
fixture; echo 'switched' > "$T/f/app/src/main/java/x/Call.kt"; edit 'd["callers"].pop(0)'; expect_red "a removed caller without lowering the ceiling" "R4"
fixture; edit 'd["callers"][0]["class"] = "whatever"'; expect_red "an unknown class" "R3"
fixture; edit 'd["callers"][1]["class"] = "catalogue"; d["ratchet"]["catalogue"] = 1'; expect_red "a test path as a runtime class" "R5"
fixture; edit 'd["callers"][0]["class"] = "reference"; d["ratchet"]["direct"] = 0'; expect_red "main-source code as reference" "R5"
fixture; edit 'del d["callers"][0]["key_source"]'; expect_red "a direct caller without its key source" "R6"
fixture; edit 'd["callers"].append(dict(d["callers"][1]))'; expect_red "a path listed twice" "R7"
fixture; edit 'd["callers"].reverse()'; expect_red "an unsorted list" "R7"
fixture; mkdir -p "$T/f/build"; echo 'openrouter.ai' > "$T/f/build/gen.kt"; if run; then ok "excluded build output is not a caller"; else bad "exclude_re ignored: $(head -1 "$T/out")"; fi
# #2306 the generated hash-named copies of data/fleet are not callers; the dataset they copy still is, and so is any other data file
real_re="$(python3 -I -c 'import json,sys; print(json.dumps(json.load(open(sys.argv[1]))["exclude_re"]))' "$ROOT/1_cicd/src/data/openrouter-callers.json")"
sha="$(printf 'a%.0s' $(seq 64))"
fixture; edit "d['exclude_re'] = $real_re"; mkdir -p "$T/f/data/fleet"; echo '"openrouter.ai"' > "$T/f/data/fleet/x.$sha.json"
if run; then ok "a hashed dataset copy is not a caller"; else bad "hashed copy counted: $(head -1 "$T/out")"; fi
echo '"openrouter.ai"' > "$T/f/data/fleet/x.json"; expect_red "the dataset itself is still a caller" "R1"
fixture; edit "d['exclude_re'] = $real_re"; mkdir -p "$T/f/data/fleet"; echo '"openrouter.ai"' > "$T/f/data/fleet/x.abc123.json"; expect_red "a short-suffixed data file is still a caller" "R1"

if python3 -I "$G" "$ROOT" > "$T/out" 2>&1; then ok "the real tree passes ($(tail -1 "$T/out"))"; else bad "the real tree: $(cat "$T/out")"; fi
echo "$pass passed, $fail failed"
[ "$fail" -eq 0 ]
