#!/usr/bin/env bash
# #2208: `build.sh workflow` is all or nothing. A failure after the dist purge (injected here; in the field a guard-trigger path that
# did not exist yet) leaves dist, the source workflows and .github/workflows byte-identical to before. Runs the REAL generator on the
# real tree; the fail-safe is what makes that safe.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
E="$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh"
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
sum() { (cd "$ROOT" && find 1_cicd/dist 1_cicd/src/cicd .github/workflows .github/actions -type f 2>/dev/null | LC_ALL=C sort | xargs sha256sum | sha256sum | cut -d' ' -f1); }
# a stale publisher list, so the run has a source file to rewrite before it fails (put back when the test ends)
W="$ROOT/1_cicd/src/cicd/webapps-nav-sync.yml"; keep="$(mktemp)"; cp "$W" "$keep"; trap 'cp "$keep" "$W"; rm -f "$keep"' EXIT
stale() { awk '/^      - "Ship / && !d {d=1; next} {print}' "$keep" > "$W"; }
stale; b="$(sum)"
out="$(cd "$ROOT" && CLOUD_ANDROID_ENGINE_FAULT=after-purge sh build.sh workflow 2>&1)"; rc=$?
[ "$rc" -ne 0 ] && ok "an injected failure after the purge exits non-zero" || fail "the injected failure did not fail the generator"
grep -q "restoring" <<< "$out" && ok "the generator says it restored" || fail "no restore message"
a="$(sum)"
[ "$a" = "$b" ] && ok "dist, src/cicd and .github are byte-identical after the failed run" || fail "a failed run changed the tree"
# mutant: the list written before the engine's snapshot stays after a failed run, and the comparison above must see it
stale; b="$(sum)"
(cd "$ROOT" && bash 1_cicd/src/scripts/test/webapps-wasm-trigger.test.sh --write && CLOUD_ANDROID_ENGINE_FAULT=after-purge sh build.sh workflow) >/dev/null 2>&1
a="$(sum)"
[ "$a" != "$b" ] && ok "mutant: a --write before the snapshot changes the tree of a failed run" || fail "mutant survived: a --write before the snapshot went unseen"
tl="$(grep -n 'trap _failsafe_restore EXIT' "$E" | cut -d: -f1 | head -n1)"; pl="$(grep -n '^rm -rf "\$CICD_DIST/scripts"' "$E" | cut -d: -f1 | head -n1)"
[ -n "$tl" ] && [ "$tl" -lt "$pl" ] && ok "the fail-safe is installed before the purge" || fail "the fail-safe is not installed before the purge"
[ "$F" -eq 0 ] && echo "all ok" || { echo "$F failure(s)"; exit 1; }
