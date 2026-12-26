#!/usr/bin/env bash
# #2451 the pre-build compile cut by its job timeout names the task; a failing build still fails; the fork apps' build cache stays on.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
SRC="${1:-$ROOT/1_cicd/src/scripts/cloud-android-prebuild-compile.sh}"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
FAIL=0
ok() { if [ "$1" = 0 ]; then echo "ok     $2"; else echo "FAIL   $2"; FAIL=1; fi; }

mkdir -p "$W/r/1_cicd/src/scripts" "$W/r/1_cicd/src/data" "$W/r/1_cicd/src/gradle" "$W/r/app" "$W/r/.git" "$W/bin"
cp "$SRC" "$W/r/1_cicd/src/scripts/c.sh"
echo '{"compile":{"android":{"app":{"task":":app:x"}}}}' > "$W/r/1_cicd/src/data/lint-compile.json"
echo '{}' > "$W/r/app/build.json"
printf '#!/bin/sh\necho "> Task :libs:core:compileReleaseKotlin"\nexec sleep ${NAP:-20}\n' > "$W/bin/gradle"; chmod +x "$W/bin/gradle"

cut_run() {  # $1 = age of the checkout; prints the script's output after a TERM
    touch -d "$1" "$W/r/.git/HEAD"
    PATH="$W/bin:$PATH" RUNNER_TEMP="$W" setsid sh "$W/r/1_cicd/src/scripts/c.sh" app > "$W/out" 2>&1 &
    p=$!; sleep 2; kill -TERM "$p"; sleep 1; kill -TERM -- "-$p" 2>/dev/null; wait "$p" 2>/dev/null
    cat "$W/out"
}
grep -q '::error.*timed out at 8 min in task :libs:core:compileReleaseKotlin' <<<"$(cut_run '9 minutes ago')"
ok $? "a timeout cut names the task"
grep -q '::error' <<<"$(cut_run 'now')"; [ $? != 0 ]; ok $? "a cancel early in the job is not called a timeout"
printf '#!/bin/sh\nexit 1\n' > "$W/bin/gradle"
PATH="$W/bin:$PATH" RUNNER_TEMP="$W" sh "$W/r/1_cicd/src/scripts/c.sh" app >/dev/null 2>&1; [ $? != 0 ]; ok $? "a failing compile still fails"
printf '#!/bin/sh\nexit 0\n' > "$W/bin/gradle"
PATH="$W/bin:$PATH" RUNNER_TEMP="$W" sh "$W/r/1_cicd/src/scripts/c.sh" app >/dev/null 2>&1; ok $? "a passing compile passes"

# the build cache the compile restores is written by the ship only when the project has it on
cache_off() { grep -lE '^org\.gradle\.caching[[:space:]]*=[[:space:]]*false' "$@" 2>/dev/null; }
forks="$(jq -r '.compile.android | to_entries[] | select(.value.fork) | .key' "$ROOT/1_cicd/src/data/lint-compile.json")"
off=""; for a in $forks; do off="$off$(cache_off "$ROOT/$a/gradle.properties")"; done
[ -z "$off" ]; ok $? "no fork app with a compile stage turns the build cache off $off"
grep -qE '^org\.gradle\.caching=true' "$ROOT/ac_cloud-gallery/gradle.properties"; ok $? "Cloud Gallery has the build cache on"
echo 'org.gradle.caching=false' > "$W/mutant.properties"
[ -n "$(cache_off "$W/mutant.properties")" ]; ok $? "mutant: a cache turned off is seen"
exit "$FAIL"
