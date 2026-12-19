# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-compile.sh ───
#!/bin/sh
# cloud-android-prebuild-compile <app-dir> — #2208 P1c stage B: compile the app's Kotlin before the 20-60 minute build.
# Task from 1_cicd/src/data/lint-fleet.json::compile.android[<app>].task (default :app:compileDebugKotlin), run with the
# build cache from the app's own project root. The environment is the android-compile-env action's. Prints the wall
# seconds so the stage is measurable against the 8-minute cap (the job's timeout-minutes; never raised).
set -eu
APP="${1:?usage: cloud-android-prebuild-compile.sh <app-dir>}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DATA="$ROOT/1_cicd/src/data/lint-fleet.json"
task="$(jq -r --arg a "$APP" '.compile.android[$a].task // ":app:compileDebugKotlin"' "$DATA")"
t0="$(date +%s)"
echo "── compile [$APP]: $task ──"
( cd "$ROOT/$APP" && gradle --no-daemon --build-cache --console=plain "$task" ) || {
    echo "::error title=compile before build [$APP]::$task failed: the long build would have failed too"
    exit 1
}
echo "compile stage [$APP]: $(( $(date +%s) - t0 )) s"
