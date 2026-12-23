#!/usr/bin/env bash
# Two concurrent generator runs in one clone serialise; a caller already holding the lock is not deadlocked. flock; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
L="$ROOT/1_cicd/src/scripts/cloud-android-workflow-lock.sh"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
mkdir -p "$T/.git"
# a stand-in generator: take the lock, mark start, work, mark end
printf '. "%s"\nworkflow_lock "%s"\necho start >> "%s/log"; sleep 1; echo end >> "%s/log"\n' "$L" "$T" "$T" "$T" > "$T/gen.sh"
sh "$T/gen.sh" & sh "$T/gen.sh" & wait
[ "$(tr '\n' ' ' < "$T/log")" = "start end start end " ] && ok "two concurrent runs serialise" || fail "two runs overlapped: $(tr '\n' ' ' < "$T/log")"
: > "$T/log"
WORKFLOW_LOCK_TIMEOUT=5 timeout 20 flock "$T/.git/agents.lock" sh "$T/gen.sh"; rc=$?
{ [ "$rc" -eq 0 ] && [ "$(wc -l < "$T/log")" -eq 2 ]; } && ok "a caller holding the lock is not asked for it again" || fail "nested flock: rc=$rc"
: > "$T/log"
# the holder is NOT an ancestor here (the descriptor scan cannot see it): the exported promise is what lets the run through
flock -o "$T/.git/agents.lock" sleep 60 & holder=$!   # -o: killing flock releases it
while flock -n "$T/.git/agents.lock" true; do sleep 0.1; done   # until the holder really holds it
AGENTS_LOCK_HELD=1 WORKFLOW_LOCK_TIMEOUT=1 timeout 3 sh "$T/gen.sh" 2>/dev/null; rc=$?
{ [ "$rc" -eq 0 ] && [ "$(wc -l < "$T/log")" -eq 2 ]; } && ok "a caller exporting AGENTS_LOCK_HELD=1 does not block the run" || fail "AGENTS_LOCK_HELD=1 blocked or failed: rc=$rc"
wait
: > "$T/log"
flock -o "$T/.git/agents.lock" sleep 60 & holder=$!   # -o: killing flock releases it
while flock -n "$T/.git/agents.lock" true; do sleep 0.1; done   # until the holder really holds it
WORKFLOW_LOCK_TIMEOUT=1 sh "$T/gen.sh" 2>/dev/null; rc=$?; kill "$holder"; wait
{ [ "$rc" -ne 0 ] && [ ! -s "$T/log" ]; } && ok "a lock held elsewhere past the timeout fails the run before it changes anything" || fail "ran without the lock: rc=$rc"
grep -q '^workflow_lock "\$CLOUD_ANDROID_ROOT"' "$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh" \
    && [ "$(grep -n '^workflow_lock ' "$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh" | cut -d: -f1)" -lt "$(grep -n '^_SNAP=' "$ROOT/1_cicd/src/scripts/cloud-android-ship-repo-workflow-engine.sh" | cut -d: -f1)" ] \
    && ok "the generator takes the lock before its first snapshot" || fail "the generator does not take the lock before it snapshots and purges"
[ "$FAILURES" -eq 0 ] || exit 1
echo "all ok"
