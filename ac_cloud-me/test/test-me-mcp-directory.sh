#!/usr/bin/env bash
# test-me-mcp-directory - #2544: Cloud Me holds the source of truth of the MCP directory (data/mcp/directory.json). Every entry
# carries a `via`, and the copies Cloud SI shows are generated from it. Then a mutation of the source must turn it red.
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }
G="$ROOT/1_cicd/src/scripts/cloud-android-mcp-directory.py"
S=ac_cloud-me/data/mcp/directory.json

fail=0
python3 -I "$G" check "$ROOT" || fail=1
W="$(mktemp -d)"; trap 'rm -rf -- "$W"' EXIT
mkdir -p "$W/$(dirname "$S")"
sed '0,/"via": /s/"via": /"no_via": /' "$ROOT/$S" > "$W/$S"
if out=$(python3 -I "$G" check "$W"); then echo "FAIL mutation 'an entry without a via' NOT caught"; fail=1
elif grep -q "has no via" <<<"$out"; then echo "ok   mutation 'an entry without a via' caught"
else echo "FAIL $out"; fail=1; fi
exit $fail
