# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-compile.sh ───
#!/bin/sh
# cloud-android-prebuild-compile <app-dir> — #2208 P1c stage B: compile the app's sources before the 20-60 minute build.
# Declaration 1_cicd/src/data/lint-compile.json::compile.android[<app>]:
#   task         an explicit task (e.g. :app:compileDebugKotlin); absent = the `lintCompile` task of
#                1_cicd/src/gradle/lint-compile.init.gradle (first compile<Variant>DebugSources of every Android project)
#   dir          the project root relative to the app dir (default .)
#   args         extra Gradle arguments (e.g. -x :app:stageNativeProot: a task the ship stages from a prior job's artifact)
#   variant      substring picking the debug variant the init script compiles (flavours / ABI splits)
#   fork         a FORK APP (build.json::forks[<key>]): the ship builds it through the engine, so this reuses the engine's own
#                steps without editing it: `./build.sh materialize-fork <key>` (the public command the ship runs), then the fork's
#                OWN wrapper in forks[key].tracker_dir with forks[key].build.gradle_task (or gradle_task_by_abi[$COMMS_BUNDLE_ABI])
#                turned into its compile twin (assemble<X> -> compile<X>Sources) and the same gradle_props. The ship path is untouched.
# `<app-dir> --prepare` runs only the `prepare` commands: the env action calls it for a prep_cache app, saves the prepared tree, then
# the compile call skips them (COMPILE_PREPARED=1).
# Runs with the build cache in the android-compile-env action's environment and prints the wall seconds, so the stage is
# measurable against the 8-minute cap (the job's timeout-minutes; never raised).
set -eu
APP="${1:?usage: cloud-android-prebuild-compile.sh <app-dir>}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DATA="$ROOT/1_cicd/src/data/lint-compile.json"
BJ="$ROOT/$APP/build.json"
q() { jq -r --arg a "$APP" "(.compile.android[\$a] // .compile.proving[\$a] // {}).$1 // empty" "$DATA"; }
task="$(q task)"; dir="$(q dir)"; fork="$(q fork)"; variant="$(q variant)"; xargs_="$(q args)"
t0="$(date +%s)"
# #2451 a job cut by its timeout names the task it was in: the runner signals the step before it kills it. The checkout stamps
# .git/HEAD at job start, so the age of that file tells a timeout (8 min) from a cancel by hand or by supersession.
TASKLOG="${RUNNER_TEMP:-/tmp}/compile-stage.log"
cut_off() {
    last="$(grep -o '^> Task [^ ]*' "$TASKLOG" 2>/dev/null | tail -1 | cut -c8-)"
    age=$(( $(date +%s) - $(stat -c %Y "$ROOT/.git/HEAD" 2>/dev/null || echo "$t0") ))
    if [ "$age" -ge 450 ]; then
        echo "::error title=compile before build [$APP] timed out::timed out at 8 min in task ${last:-(no task started)}"
    else
        echo "::warning title=compile before build [$APP]::cancelled ${age} s into the job, in task ${last:-(no task started)}"
    fi
    exit 1
}
trap cut_off INT TERM
# run the build in the background so the trap fires while it runs; its exit status is kept beside the log
run_logged() {
    : > "$TASKLOG"
    rm -f "$TASKLOG.rc"
    { rc=0; "$@" 2>&1 || rc=$?; echo "$rc" > "$TASKLOG.rc"; } | tee "$TASKLOG" &
    wait $! || true
    return "$(cat "$TASKLOG.rc" 2>/dev/null || echo 1)"
}
if [ -n "$fork" ]; then
    fq() { jq -r --arg k "$fork" ".forks[\$k].$1 // empty" "$BJ"; }
    tracker="$(fq tracker_dir)"
    abi="${COMMS_BUNDLE_ABI:-arm64-v8a}"
    ftask="$(jq -r --arg k "$fork" --arg abi "$abi" '.forks[$k].build.gradle_task_by_abi[$abi] // .forks[$k].build.gradle_task // empty' "$BJ")"
    [ -n "$tracker" ] && [ -n "$ftask" ] || { echo "::error::$APP: forks[$fork] has no tracker_dir/gradle_task (not a Gradle fork)"; exit 1; }
    echo "── materialize fork [$fork] ──"
    ( cd "$ROOT/$APP" && chmod +x build.sh && BYPASS_NIX=1 FORK="$fork" ./build.sh materialize-fork "$fork" )
    # the compile twin of the ship's task: the last path segment assemble<X> -> compile<X>Sources
    ctask="$(printf '%s' "$ftask" | sed -E 's/(^|:)assemble([^:]*)$/\1compile\2Sources/')"
    [ -z "$task" ] || ctask="$task"   # an explicit task in the declaration wins over the derived twin
    props=""
    for kv in $(jq -r --arg k "$fork" '.forks[$k].build.gradle_props // {} | to_entries[] | select(.key | startswith("_") | not) | "\(.key)=\(.value)"' "$BJ" | tr ' ' '_'); do
        v="${kv#*=}"
        case "$v" in '$ENV:'*) e="${v#\$ENV:}"; eval "v=\${$e:-dev}" ;; esac
        props="$props -P${kv%%=*}=$v"
    done
    cd "$ROOT/$tracker"
    chmod +x gradlew
    echo "── compile [$APP, fork $fork]: ./gradlew $ctask$props ──"
    # shellcheck disable=SC2086
    run_logged ./gradlew --no-daemon --build-cache --console=plain "$ctask" $props $xargs_ || {
        echo "::error title=compile before build [$APP]::the fork compile failed: the long build would have failed too"
        exit 1
    }
    echo "compile stage [$APP]: $(( $(date +%s) - t0 )) s"
    exit 0
fi
cd "$ROOT/$APP"
# prep_cache.require: the cache is SEEDED outside the gate (a dispatch-only workflow); a miss is a clear error, never a timeout
if [ "$(q 'prep_cache.require | tostring')" = true ] && [ "${COMPILE_PREP_CACHE_HIT:-}" != true ]; then
    echo "::error title=compile before build [$APP]::seed the cache: the prepared upstream is not in the Actions cache; dispatch $(q 'prep_cache.seed_workflow') once, then re-run"
    exit 1
fi
# prepare: shell commands run in the app dir before the build tool (a Node/React Native app: npm ci, patch-package ...)
prep="$(jq -r --arg a "$APP" '(.compile.android[$a] // .compile.proving[$a] // {}).prepare // [] | .[]' "$DATA")"
# a restored prepared tree (android-compile-env's prep_cache) replaces the prepare commands
if [ "${COMPILE_PREP_CACHE_HIT:-}" = true ] && [ -n "$(q 'prep_cache.files // empty')" ] && [ "$(q 'prep_cache.skip_prepare | tostring')" != false ]; then
    echo "── prepare [$APP]: prepared tree restored from cache, skipped ──"
    prep_run=""
else
    prep_run="$prep"
fi
# the env action already ran `prepare` (and saved the tree) for a prep_cache app
[ "${COMPILE_PREPARED:-}" != 1 ] || prep_run=""
if [ -n "$prep_run" ]; then
    printf '%s\n' "$prep_run" | while IFS= read -r cmd; do
        echo "── prepare [$APP]: $cmd ──"
        sh -c "$cmd" || { echo "::error title=compile before build [$APP]::the prepare step failed: $cmd"; exit 1; }
    done
fi
if [ "${2:-}" = --prepare ]; then
    echo "COMPILE_PREPARED=1" >> "${GITHUB_ENV:-/dev/null}"
    echo "prepare stage [$APP]: $(( $(date +%s) - t0 )) s"
    exit 0
fi
tok() { printf '%s' "$1" | sed "s|@TEMP@|${RUNNER_TEMP:-/tmp}|g; s|@ROOT@|$ROOT|g"; }
dir="$(tok "$dir")"; xargs_="$(tok "$xargs_")"
# exports: environment the project's build reads (e.g. Cloud Office's CLOUD_OFFICE_REPO_DIR for its init script)
for kv in $(jq -r --arg a "$APP" '(.compile.android[$a] // .compile.proving[$a] // {}).exports // {} | to_entries[] | "\(.key)=\(.value)"' "$DATA"); do
    export "${kv%%=*}=$(tok "${kv#*=}")"
done
case "$dir" in /*) cd "$dir" ;; *) cd "$ROOT/$APP/${dir:-.}" ;; esac
# the project's own wrapper when it prepared one (a React Native app pins its Gradle)
BUILDTOOL=gradle
{ { [ -n "$prep" ] || [ "$(q 'wrapper | tostring')" = true ]; } && [ -x ./gradlew ]; } && BUILDTOOL=./gradlew   # wrapper: true = the project's committed wrapper pins its Gradle (c3-webserver: 9.6.1)
if [ -n "$task" ]; then
    set -- "$task"
else
    set -- -I "$ROOT/1_cicd/src/gradle/lint-compile.init.gradle" "-DlintVariant=$variant" lintCompile
fi
# args: extra build-tool arguments of the declaration (e.g. --configure-on-demand --configuration-cache for a big React Native build)
# shellcheck disable=SC2086
[ -z "$xargs_" ] || set -- "$@" $xargs_
echo "── compile [$APP]: $* ──"
run_logged $BUILDTOOL --no-daemon --build-cache --console=plain "$@" || {
    echo "::error title=compile before build [$APP]::the compile failed: the long build would have failed too"
    exit 1
}
echo "compile stage [$APP]: $(( $(date +%s) - t0 )) s"
