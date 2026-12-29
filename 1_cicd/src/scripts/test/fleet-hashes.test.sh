#!/usr/bin/env bash
# #2306 the drift guard of the content-addressed datasets: `check` is green on a freshly written tree and red for each way it drifts.
set -euo pipefail
GEN="$(cd "$(dirname "$0")/.." && pwd)/cloud-android-fleet-hashes.py"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok()  { pass=$((pass+1)); }
bad() { fail=$((fail+1)); echo "  FAIL: $*"; }

fresh() {
    rm -rf "$T/r"; mkdir -p "$T/r/data/fleet/app/a.b" "$T/r/other"
    echo '{"schemaVersion":1,"shared":{"one":{"tier":3},"two":{"tier":3,"source":"other/two.json"}},"apps":{"a.b":["own"]}}' > "$T/r/data/fleet/manifest.json"
    echo '{"schemaVersion":1,"v":1}' > "$T/r/data/fleet/one.json"
    echo '{"schemaVersion":1,"v":2}' > "$T/r/other/two.json"
    echo '{"schemaVersion":1,"v":3}' > "$T/r/data/fleet/app/a.b/own.json"
    python3 "$GEN" write "$T/r" >/dev/null
}
red() { python3 "$GEN" check "$T/r" >/dev/null && bad "$1: still green" || ok; }

fresh; python3 "$GEN" check "$T/r" >/dev/null && ok || bad "a freshly written tree is not green"
[ "$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(sorted(d), sorted({k for v in d["files"].values() for k in v}))' "$T/r/data/fleet/hashes.json")" \
    = "['files', 'schemaVersion'] ['sha256', 'size']" ] && ok || bad "the index holds more than names, hashes and sizes"
[ "$(ls "$T/r/data/fleet" | grep -cE '^(one|two)\.[0-9a-f]{64}\.json$')" -eq 2 ] && ok || bad "hashed copies are not beside the names"
fresh; echo '{"schemaVersion":1,"v":9}' > "$T/r/data/fleet/one.json"; red "edited dataset"
fresh; echo '{"schemaVersion":1,"v":9}' > "$T/r/other/two.json"; red "edited out-of-folder source"
fresh; echo '{"schemaVersion":1,"v":9}' > "$T/r/data/fleet/app/a.b/own.json"; red "edited app dataset"
fresh; echo x >> "$(ls "$T"/r/data/fleet/one.*[0-9a-f].json)"; red "tampered hashed copy"
fresh; rm "$(ls "$T"/r/data/fleet/one.*[0-9a-f].json)"; red "missing hashed copy"
fresh; echo ' ' >> "$T/r/data/fleet/hashes.json"; red "hand-edited index"
fresh; echo '{}' > "$T/r/data/fleet/gone.$(printf 'a%.0s' $(seq 64)).json"; red "hashed copy of no dataset"
fresh; echo '{"schemaVersion":1,"v":9}' > "$T/r/data/fleet/one.json"; python3 "$GEN" write "$T/r" >/dev/null
[ "$(ls "$T/r/data/fleet" | grep -cE '^one\.[0-9a-f]{64}\.json$')" -eq 1 ] && python3 "$GEN" check "$T/r" >/dev/null && ok || bad "write does not replace the old hashed copy"

echo "── fleet hashes: $pass passed, $fail failed ──"
[ "$fail" -eq 0 ]
