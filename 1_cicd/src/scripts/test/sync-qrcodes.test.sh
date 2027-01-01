#!/usr/bin/env bash
# #2515: aa_cloud-superapp/build.sh sync-qrcodes refreshes the served personal/qrcodes from the linktree project and keeps what only the
# served copy holds (ids, idFields). Runs the step's own python on fixtures; the mutant that keeps nothing must fail.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
sed -n '/^step_sync_qrcodes() {/,/^}/p' "$ROOT/aa_cloud-superapp/build.sh" | sed -n "/<<'PY'\$/,/^PY\$/p" | sed '1d;$d' > "$W/sync.py"
[ -s "$W/sync.py" ] || { fail "step_sync_qrcodes holds no python to test"; exit 1; }
sed 's/^keep = .*/keep = ()/' "$W/sync.py" > "$W/mutant.py"
cmp -s "$W/sync.py" "$W/mutant.py" && fail "the mutant changed nothing"
# 0 = the refreshed copy holds the new source, the private record, and not the key the source dropped
check() {
  echo '{"contact":{"tel":"new"},"links":[]}' > "$W/src.json"
  echo '{"schemaVersion":1,"gone":1,"ids":{"es":"E"},"idFields":{"br":{"k":"v"}},"contact":{"tel":"old"}}' > "$W/dst.json"
  python3 -I "$1" "$W/src.json" "$W/dst.json" && python3 -I -c '
import json, sys
d = json.load(open(sys.argv[1]))
sys.exit(d != {"schemaVersion": 1, "contact": {"tel": "new"}, "links": [], "ids": {"es": "E"}, "idFields": {"br": {"k": "v"}}})' "$W/dst.json"
}
check "$W/sync.py" && ok "the refresh keeps ids and idFields and takes the source for the rest" || fail "the refresh lost or kept the wrong keys"
check "$W/mutant.py" && fail "a sync that keeps nothing passed" || ok "the mutant that keeps nothing is red"
echo 'not json' > "$W/dst.json"
python3 -I "$W/sync.py" "$W/src.json" "$W/dst.json" 2>/dev/null; [ "$(cat "$W/dst.json")" = 'not json' ] && ok "an unreadable served copy is not overwritten" || fail "an unreadable served copy was overwritten"
rm "$W/dst.json"
python3 -I "$W/sync.py" "$W/src.json" "$W/dst.json" && ok "a first sync writes the served copy" || fail "a first sync failed"
[ "$F" -eq 0 ]
