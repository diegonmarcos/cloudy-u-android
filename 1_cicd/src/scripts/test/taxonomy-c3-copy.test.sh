#!/usr/bin/env bash
# #2210: ac_cloud-c3/data/ci_taxonomy.json is written by the generator and byte-equal to 1_cicd/src/data/ci-taxonomy.json.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
C="$ROOT/1_cicd/src/scripts/cloud-android-taxonomy-c3-copy.sh"
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/1_cicd/src/data" "$T/ac_cloud-c3/data"
echo '{"a":1}' > "$T/1_cicd/src/data/ci-taxonomy.json"
sh "$C" --check "$T" 2>/dev/null && fail "a missing copy passes" || ok "a missing copy is red"
sh "$C" "$T" >/dev/null && sh "$C" --check "$T" && ok "the generator writes the copy, byte-equal" || fail "the generator did not write it"
echo '{"a":2}' > "$T/1_cicd/src/data/ci-taxonomy.json"
sh "$C" --check "$T" 2>/dev/null && fail "a stale copy passes (the Ship Cloud C3 red)" || ok "a taxonomy edit without the copy is red"
sh "$C" "$T" >/dev/null && sh "$C" --check "$T" && ok "regenerating fixes it" || fail "regenerate left drift"
grep -q 'cloud-android-taxonomy-c3-copy.sh' "$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh" && ok "the workflow generator calls it" || fail "build.sh workflow does not write the copy"
sh "$C" --check "$ROOT" && ok "real tree: the C3 copy equals the taxonomy" || fail "real tree: the C3 copy is stale"
[ "$F" -eq 0 ] && echo "all ok" || { echo "$F failure(s)"; exit 1; }
