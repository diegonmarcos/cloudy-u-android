# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-lint-android.sh ───
#!/bin/sh
# cloud-android-prebuild-lint-android <app-dir> [--generate] — #2208 P1c stage C: Android Lint (lintDebug) against a checked-in,
# shrink-only baseline: 1_cicd/src/data/lint-baselines/<app>/<module>.xml (written by the init script's Lint config, never by hand)
# and its issue-count ceiling 1_cicd/src/data/lint-android-ceiling.json ({"<app>": N}). Runs in the android-compile-env environment.
#   (default)    lintDebug must pass (an issue outside the baseline fails) AND the baseline's issue count must equal the ceiling:
#                above = the baseline grew (red), below = it shrank without the ceiling following (red: lower it)
#   --generate   write the baseline (-Dlint.baselines.continue=true: Lint exits non-zero the first time by design) and print the
#                ceiling to commit; used by lint-baseline-gen.yml
set -eu
APP="${1:?usage: cloud-android-prebuild-lint-android.sh <app-dir> [--generate]}"
MODE="${2:-}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
BASE="$ROOT/1_cicd/src/data/lint-baselines/$APP"
CEIL="$ROOT/1_cicd/src/data/lint-android-ceiling.json"
task="$(jq -r --arg a "$APP" '(.compile.android[$a] // .compile.proving[$a] // {}).lint_task // ":app:lintDebug"' "$ROOT/1_cicd/src/data/lint-compile.json")"
mkdir -p "$BASE"
export LINT_BASELINE_DIR="$BASE"
flag=""; [ "$MODE" != "--generate" ] || flag="-Dlint.baselines.continue=true"
# LINT_VERSION (probe only): run a newer lint than the AGP's own, to find the one whose analysis API the Compose/androidx lint jars match
# the lint version: lint-compile.json::lintdebug.lint_version (the Compose/androidx lint jars need a newer Kotlin analysis API than the
# AGP's own lint carries: AGP 8.7.3's 31.7.3 crashed on them, 31.11.0 does not, probe run 50494402142); LINT_VERSION overrides (probe)
lv="${LINT_VERSION:-$(jq -r '.lintdebug.lint_version // empty' "$ROOT/1_cicd/src/data/lint-compile.json")}"
[ -z "$lv" ] || flag="$flag -Pandroid.experimental.lint.version=$lv"
cd "$ROOT/$APP"
t0="$(date +%s)"
echo "── lint [$APP]: $task $flag ──"
rc=0
# shellcheck disable=SC2086
gradle -I "$ROOT/1_cicd/src/gradle/lint-android.init.gradle" --no-daemon --build-cache --console=plain $flag "$task" > "${RUNNER_TEMP:-/tmp}/lint-android.log" 2>&1 || rc=$?
cat "${RUNNER_TEMP:-/tmp}/lint-android.log"
echo "lint stage [$APP]: $(( $(date +%s) - t0 )) s"
# a crash of Lint itself is never a baseline: generating one from it would pin a false 0
if grep -q "Unexpected failure during lint analysis" "${RUNNER_TEMP:-/tmp}/lint-android.log"; then
    echo "::error title=Android Lint [$APP]::Lint crashed (a detector bug), the result is not trustworthy: disable that detector in lint-android.init.gradle"; exit 1
fi
n="$(cat "$BASE"/*.xml 2>/dev/null | grep -c '<issue\b' || true)"
if [ "$MODE" = "--generate" ]; then
    echo "BASELINE-CEILING $APP $n"
    exit 0
fi
[ "$rc" -eq 0 ] || { echo "::error title=Android Lint [$APP]::lintDebug found an issue outside the baseline (or failed): the long build would carry it"; exit 1; }
want="$(jq -r --arg a "$APP" '.[$a] // empty' "$CEIL")"
[ -n "$want" ] || { echo "::error::$APP has no entry in lint-android-ceiling.json (run lint-baseline-gen.yml)"; exit 1; }
[ "$n" -le "$want" ] || { echo "::error::$APP: the baseline holds $n issues, the ceiling is $want: a baseline only shrinks"; exit 1; }
[ "$n" -ge "$want" ] || { echo "::error::$APP: the baseline shrank to $n, lower lint-android-ceiling.json from $want"; exit 1; }
echo "ok: $APP baseline $n issues (ceiling $want)"
