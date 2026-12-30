# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-mutation-verdict.sh ───
#!/usr/bin/env bash
# cloud-android-mutation-verdict.sh <mutant> <tree root> -- <suite command...>
# The verdict of a mutation run whose tree already carries the mutant. A red workflow run is posted to the error channels, so
# the run is green when the mutant is KILLED and red only when it SURVIVED or the run proves nothing (#2490).
#   KILLED    the suite failed AND (a test report under <tree root> holds a failed testcase, or Kotlin refused to compile)
#   SURVIVED  the suite passed: red
#   NOT A KILL the suite failed with neither (dependency download, runner, script): red
# A mutation whose target is gone is refused by the workflow's apply step, before this runs.
set -uo pipefail
mutant=$1 root=$2; shift 3
log=$(mktemp); trap 'rm -f "$log"' EXIT
"$@" 2>&1 | tee "$log"
rc=${PIPESTATUS[0]}
if [ "$rc" -eq 0 ]; then
  echo "::error::MUTANT SURVIVED: $mutant - the suite stayed green, it is blind to this break"; exit 1
fi
failed=$(find "$root" -path '*/.vault' -prune -o -path '*test-results*' -name 'TEST-*.xml' -exec grep -lE '<(failure|error)[ >]' {} + 2>/dev/null)
if [ -n "$failed" ]; then
  echo "KILLED $mutant by failed tests:"
  printf '%s\n' "$failed" | sed 's,.*/TEST-,  ,; s,\.xml$,,'
  exit 0
fi
if grep -qE '^e: file:.*\.kts?:[0-9]' "$log"; then
  echo "KILLED $mutant by the Kotlin compiler"; exit 0
fi
echo "::error::NOT A KILL: $mutant - the run failed (exit $rc) with no failed test and no Kotlin compile error"; exit 1
