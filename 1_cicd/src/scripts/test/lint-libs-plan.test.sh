#!/usr/bin/env bash
# #2208 P1c: the libs-ship gate lints the batches whose libs changed, and every batch when it cannot tell. git, jq; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAILURES=0
want() { local got; got="$(sh "$T/1_cicd/src/scripts/s.sh" --plan "$2" 2>/dev/null)"; [ "$got" = "list=$3" ] && echo "ok     $1" || { echo "FAIL   $1: $got"; FAILURES=$((FAILURES + 1)); }; }
mkdir -p "$T/1_cicd/src/scripts" "$T/1_cicd/src/data" "$T/ab_cloud-libs-shared/libs/a" "$T/ab_cloud-libs-shared/libs/b"
cp "$ROOT/1_cicd/src/scripts/cloud-android-prebuild-lint-libs.sh" "$T/1_cicd/src/scripts/s.sh"
echo '{"lintlibs":{"batches":{"one":{"libs":["a"]},"two":{"libs":["b"]}}}}' > "$T/1_cicd/src/data/lint-compile.json"
g() { git -C "$T" -c user.name=t -c user.email=t@t "$@"; }
g init -q && g add -A && g commit -qm 0
base="$(g rev-parse HEAD)"
echo x > "$T/ab_cloud-libs-shared/libs/b/f"; g add -A; g commit -qm 1
want "a changed lib plans its batch only" "$base" '["two"]'
want "no batched lib changed plans none" "$(g rev-parse HEAD)" '["none"]'
want "no before sha plans every batch" "" '["one","two"]'
want "an unknown before sha plans every batch" 0000000000000000000000000000000000000000 '["one","two"]'
[ "$FAILURES" -eq 0 ] || exit 1
echo "all ok"
