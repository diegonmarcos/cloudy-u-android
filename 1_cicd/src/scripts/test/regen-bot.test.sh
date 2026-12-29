#!/usr/bin/env bash
# regen-bot.test.sh — the bot on a throwaway repository with a stub generator: it commits declared drift only,
# nothing on an undeclared change, a workflow file or a generator failure, never twice, and each mutant is caught.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
BOT="$ROOT/1_cicd/src/scripts/cloud-android-regen-bot.sh"
CHECK="$ROOT/1_cicd/src/cicd/generated-up-to-date.yml"
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }

# run BOT STUB: fresh remote + clone whose generator is STUB (a shell line run by ./build.sh); prints the commits added
run() {
  rm -rf "$WORK/r" "$WORK/o"
  git init -q --bare -b main "$WORK/o"; git clone -q "$WORK/o" "$WORK/r" 2>/dev/null
  (
    cd "$WORK/r" && git checkout -q -B main
    mkdir -p 1_cicd/src/data 1_cicd/src/scripts aa_cloud-superapp/data .github/workflows
    cp "$ROOT/1_cicd/src/data/derived-files.json" 1_cicd/src/data/
    printf '#!/bin/sh\n%s\n' "$2" > build.sh; chmod +x build.sh
    echo ':' > aa_cloud-superapp/data/regen.sh; : > 1_cicd/src/scripts/cloud-android-ml-catalog.py; : > 1_cicd/src/scripts/cloud-android-fleet-hashes.py
    echo old > aa_cloud-superapp/data/lib-consumers.json; echo old > hand.kt; echo old > .github/workflows/webapps-nav-sync.yml
    git add -A && git -c user.name=t -c user.email=t@t commit -qm seed && git push -q origin HEAD:main
    REGEN_ROOT="$WORK/r" REGEN_BACKOFF=0 bash "$1" >"$WORK/log" 2>&1 || echo "bot exit $?" >> "$WORK/log"
  )
  echo $(( $(git -C "$WORK/o" rev-list --count main) - 1 ))
}
STALE='echo new > aa_cloud-superapp/data/lib-consumers.json'
OTHER="$STALE; echo new > hand.kt"
BROKEN="$STALE; exit 1"
WF="$STALE; echo new > .github/workflows/webapps-nav-sync.yml"

[ "$(run "$BOT" "$STALE")" = 1 ] && [ "$(git -C "$WORK/o" diff --name-only main~1 main)" = aa_cloud-superapp/data/lib-consumers.json ] \
  && ok "declared drift is committed, that file only" || { fail "declared drift"; cat "$WORK/log"; }
REGEN_ROOT="$WORK/r" bash "$BOT" >/dev/null 2>&1
[ "$(git -C "$WORK/o" rev-list --count main)" = 2 ] && ok "a run on the bot's own commit commits nothing (no loop)" || fail "the bot looped"
grep -q '^ci(regen): .*\[skip ci\]$' <<<"$(git -C "$WORK/o" log -1 --format=%s)" && ok "the bot commit is marked [skip ci]" || fail "commit message"
[ "$(run "$BOT" "$OTHER")" = 0 ] && ok "an undeclared change: nothing committed" || fail "undeclared change was committed"
[ "$(run "$BOT" "$BROKEN")" = 0 ] && ok "a generator failure: nothing committed" || fail "committed after a generator failure"
[ "$(run "$BOT" "$WF")" = 0 ] && ok "a workflow file in the drift: nothing committed" || fail "tried to commit a workflow file"

mutant() {  # NAME SED STUB: the mutated bot must commit what the real one refuses
  sed "$2" "$BOT" > "$WORK/m.sh"
  cmp -s "$BOT" "$WORK/m.sh" && { fail "mutant $1 did not apply"; return; }
  [ "$(run "$WORK/m.sh" "$3")" != 0 ] && ok "mutant caught: $1" || fail "mutant survived: $1"
}
mutant "no path list"          's/^  \[ -z "\$other" \] .*/  :/' "$OTHER"
mutant "generator status lost" 's/generate || skip .*/generate || true/' "$BROKEN"
mutant "workflow path allowed" 's/p.startswith(".github\/workflows\/") or //' "$WF"

for c in './build.sh workflow' 'bash aa_cloud-superapp/data/regen.sh --constellation-only' 'python3 1_cicd/src/scripts/cloud-android-ml-catalog.py .' 'python3 1_cicd/src/scripts/cloud-android-fleet-hashes.py write .'; do
  grep -qF "$c" "$CHECK" && grep -qF "$c" "$BOT" || fail "the bot and the check run different generators: $c"
done

[ "$FAILURES" = 0 ] || { echo "$FAILURES failure(s)"; exit 1; }
echo "regen-bot: all good"
