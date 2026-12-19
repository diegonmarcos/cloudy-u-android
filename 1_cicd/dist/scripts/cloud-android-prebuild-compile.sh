# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-compile.sh ───
#!/bin/sh
# cloud-android-prebuild-compile <app-dir> — #2208 P1c stage B: compile the app's sources before the 20-60 minute build.
# Declaration 1_cicd/src/data/lint-compile.json::compile.android[<app>]:
#   task         an explicit task (e.g. :app:compileDebugKotlin); absent = the `lintCompile` task of
#                1_cicd/src/gradle/lint-compile.init.gradle (first compile<Variant>DebugSources of every Android project)
#   dir          the project root relative to the app dir (default .)
#   materialize  fork name: `./build.sh materialize-fork <name>` runs first, as the ship does
#   variant      substring picking the debug variant the init script compiles (flavours / ABI splits)
# Runs with the build cache in the android-compile-env action's environment and prints the wall seconds, so the stage is
# measurable against the 8-minute cap (the job's timeout-minutes; never raised).
set -eu
APP="${1:?usage: cloud-android-prebuild-compile.sh <app-dir>}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DATA="$ROOT/1_cicd/src/data/lint-compile.json"
q() { jq -r --arg a "$APP" ".compile.android[\$a].$1 // empty" "$DATA"; }
task="$(q task)"; dir="$(q dir)"; mat="$(q materialize)"; variant="$(q variant)"
t0="$(date +%s)"
if [ -n "$mat" ]; then
    echo "── materialize fork [$mat] ──"
    ( cd "$ROOT/$APP" && chmod +x build.sh && BYPASS_NIX=1 FORK="$mat" ./build.sh materialize-fork "$mat" )
fi
cd "$ROOT/$APP/${dir:-.}"
if [ -n "$task" ]; then
    set -- "$task"
else
    set -- -I "$ROOT/1_cicd/src/gradle/lint-compile.init.gradle" "-DlintVariant=$variant" lintCompile
fi
echo "── compile [$APP]: $* ──"
gradle --no-daemon --build-cache --console=plain "$@" || {
    echo "::error title=compile before build [$APP]::the compile failed: the long build would have failed too"
    exit 1
}
echo "compile stage [$APP]: $(( $(date +%s) - t0 )) s"
