# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-lint-libs.sh ───
#!/bin/sh
# cloud-android-prebuild-lint-libs <batch> [--generate] -- #2208 P1c: Android Lint of the SHARED LIBS (ab_cloud-libs-shared/libs), which no
# ship gates: an application's lintDebug reads the libraries' models only, never their analysis. One checked-in, shrink-only baseline per
# lib (1_cicd/src/data/lint-baselines/libs/<lib>.xml) and one issue-count ceiling per lib (1_cicd/src/data/lint-libs-ceiling.json).
# Declaration: 1_cicd/src/data/lint-compile.json::lintlibs.batches {name: {root: an app whose module graph includes the libs, libs: [..]}}.
#   (default)    every lib of the batch must pass lintDebug (an issue outside its baseline fails) and its baseline count must equal its ceiling
#   --generate   write the baselines (-Dlint.baselines.continue=true) and print `LIBCEILING <lib> <n>` for lint-libs-gen.yml
# Runs in the android-compile-env environment of the root app. The init script's libs mode (LINT_LIBS_BASELINE_DIR, LINT_LIBS) keeps
# the analysis of the named libs on and switches every other library's off.
set -eu
BATCH="${1:?usage: cloud-android-prebuild-lint-libs.sh <batch> [--generate] | --plan <before-sha>}"
MODE="${2:-}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DATA="$ROOT/1_cicd/src/data/lint-compile.json"
# --plan: the batches holding a lib changed since <before-sha>, as `list=[..]` for the gate's matrix (["none"] when no batched lib moved).
# No usable <before-sha> (a dispatch, a new branch, a rewritten history) plans EVERY batch: the gate never narrows on a guess.
if [ "$BATCH" = --plan ]; then
    if changed="$(git -C "$ROOT" diff --name-only "${MODE:-none}" HEAD -- ab_cloud-libs-shared/libs 2>/dev/null)"; then
        libs="$(printf '%s\n' "$changed" | cut -d/ -f3 | sort -u | jq -R . | jq -sc 'map(select(. != ""))')"
        list="$(jq -c --argjson c "$libs" '[.lintlibs.batches | to_entries[] | select(any(.value.libs[]; IN($c[]))) | .key]' "$DATA")"
    else
        list="$(jq -c '.lintlibs.batches | keys' "$DATA")"
    fi
    [ "$list" != "[]" ] || list='["none"]'
    echo "list=$list" | tee -a "${GITHUB_OUTPUT:-/dev/null}"
    exit 0
fi
CEIL="$ROOT/1_cicd/src/data/lint-libs-ceiling.json"
APP="$(jq -r --arg b "$BATCH" '.lintlibs.batches[$b].root // empty' "$DATA")"
LIBS="$(jq -r --arg b "$BATCH" '.lintlibs.batches[$b].libs // [] | join(" ")' "$DATA")"
[ -n "$LIBS" ] || { echo "::error::lintlibs.batches has no batch $BATCH"; exit 1; }
# only Android LIBRARIES have a lintDebug (a pure-JVM Kotlin lib is skipped, said out loud)
ALIBS=""
for l in $LIBS; do
    if grep -qs "com.android.library" "$ROOT/ab_cloud-libs-shared/libs/$l/build.gradle" "$ROOT/ab_cloud-libs-shared/libs/$l/build.gradle.kts"; then ALIBS="$ALIBS $l"; else echo "skip $l: not an Android library (no lintDebug)"; fi
done
LIBS="${ALIBS# }"
[ -n "$LIBS" ] || { echo "::error::batch $BATCH has no Android library"; exit 1; }
BASE="$ROOT/1_cicd/src/data/lint-baselines/libs"
mkdir -p "$BASE"
export LINT_LIBS_BASELINE_DIR="$BASE" LINT_LIBS="$LIBS"
tasks=""; for l in $LIBS; do tasks="$tasks :libs:$l:lintDebug"; done
flag=""; [ "$MODE" != "--generate" ] || flag="-Dlint.baselines.continue=true"
lv="$(jq -r '.lintdebug.lint_version // empty' "$DATA")"
# the pin only RAISES lint: a root on a newer AGP (superapp, lib-apks, the keyboard graphs: 8.13) refuses an older lint and runs its own
agp="$(grep -hoE "com\.android\.(application|library)['\"]?[[:space:]]+version[[:space:]]+['\"][0-9.]+" "$ROOT/$APP/build.gradle" 2>/dev/null | grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | head -1)"
[ -z "$lv" ] || [ "$(printf '%s\n%s\n' "$lv" "$agp" | sort -V | tail -1)" != "$lv" ] || flag="$flag -Pandroid.experimental.lint.version=$lv"
# a graph with libs:firewall / libs:net-wg consumes the pinned prebuilt firestack aar: fetched as its ship does, never built here
! grep -qs fetch-firestack "$ROOT/$APP/build.sh" || bash "$ROOT/ab_cloud-libs-shared/libs/firewall/fetch-firestack.sh"
# exports: what the batch's graph needs set to include its libs (superapp: the owner-only adb modules)
for kv in $(jq -r --arg b "$BATCH" '.lintlibs.batches[$b].exports // {} | to_entries[] | "\(.key)=\(.value)"' "$DATA"); do export "${kv?}"; done
cd "$ROOT/$APP"
t0="$(date +%s)"
echo "── lint libs [$BATCH via $APP]:$tasks $flag ──"
rc=0
LOG="${RUNNER_TEMP:-/tmp}/lint-libs.log"
rm -f "$LOG.rc"
# shellcheck disable=SC2086
# streamed, not written then printed: a job cancelled at its cap still shows where the time went
{ gradle -I "$ROOT/1_cicd/src/gradle/lint-android.init.gradle" --no-daemon --build-cache --configure-on-demand --console=plain --continue $flag $tasks 2>&1 || echo "$?" > "$LOG.rc"; } | tee "$LOG"
[ ! -s "$LOG.rc" ] || rc="$(cat "$LOG.rc")"
echo "lint libs stage [$BATCH]: $(( $(date +%s) - t0 )) s"
if grep -Eq "Could not (find|resolve) com.android.tools.lint|Configuration cache state could not be cached" "$LOG"; then
    echo "::error title=Android Lint libs [$BATCH]::the lint tool could not be resolved or configured"; exit 1
fi
if grep -Eq "Cannot locate tasks|not found in project" "$LOG"; then
    echo "::error title=Android Lint libs [$BATCH]::a lib task was not found: lint never ran"; exit 1
fi
for l in $LIBS; do
    grep -q "Task :libs:$l:lintAnalyzeDebug" "$LOG" || { echo "::error title=Android Lint libs [$BATCH]::lib $l was not analysed (no lintAnalyzeDebug in the log): not a result"; exit 1; }
done
if grep -q "Unexpected failure during lint analysis" "$LOG"; then
    echo "::error title=Android Lint libs [$BATCH]::Lint crashed (a detector bug), the result is not trustworthy"; exit 1
fi
count() { if [ -f "$BASE/$1.xml" ]; then grep -c '<issue\b' "$BASE/$1.xml" || true; else echo 0; fi; }   # grep -c prints 0 AND exits 1 on no match
if [ "$MODE" = "--generate" ]; then
    for l in $LIBS; do echo "LIBCEILING $l $(count "$l")"; done
    exit 0
fi
[ "$rc" -eq 0 ] || { echo "::error title=Android Lint libs [$BATCH]::a lib has an issue outside its baseline (or the run failed)"; exit 1; }
bad=0
for l in $LIBS; do
    n="$(count "$l")"; want="$(jq -r --arg l "$l" '.[$l] // empty' "$CEIL")"
    [ -n "$want" ] || { echo "::error::lib $l has no entry in lint-libs-ceiling.json (run lint-libs-gen.yml)"; bad=1; continue; }
    [ "$n" -le "$want" ] || { echo "::error::lib $l: the baseline holds $n issues, the ceiling is $want: a baseline only shrinks"; bad=1; }
    [ "$n" -ge "$want" ] || { echo "::error::lib $l: the baseline shrank to $n, lower lint-libs-ceiling.json from $want"; bad=1; }
done
[ "$bad" -eq 0 ] && echo "ok: libs [$BATCH] at their baselines"
exit "$bad"
