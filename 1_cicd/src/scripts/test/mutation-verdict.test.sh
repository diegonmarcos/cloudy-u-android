#!/usr/bin/env bash
# mutation-verdict.test.sh - both outcomes of cloud-android-mutation-verdict.sh (green = killed; red = survived, or nothing
# proved), and no mutation workflow runs its unit suite as its own verdict (that goes red on a kill).
set -euo pipefail
cd "$(dirname "$0")/../../../.."
V="$PWD/1_cicd/src/scripts/cloud-android-mutation-verdict.sh"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
fail=0
# expect <label> <wanted exit> <wanted words> <suite script>
expect() {
  local d out rc=0
  d=$(mktemp -d "$tmp/XXXX")
  out=$(cd "$d" && bash "$V" planted . -- sh -c "$4") || rc=$?
  if [ "$rc" -ne "$2" ] || ! grep -qF -- "$3" <<<"$out"; then echo "FAIL $1: exit $rc"; echo "$out"; fail=1; else echo "ok   $1"; fi
}
xml='mkdir -p app/build/test-results/u && echo "<testsuite><testcase name=\"a\"><failure message=\"x\"/></testcase></testsuite>" > app/build/test-results/u/TEST-FeedsTest.xml'
expect "a failed test kills: green"        0 "KILLED planted by failed tests" "$xml; exit 1"
expect "a compile error kills: green"      0 "KILLED planted by the Kotlin compiler" 'echo "e: file:///w/Feeds.kt:12:3 Unresolved reference"; exit 1'
expect "a green suite: red, survived"      1 "MUTANT SURVIVED" 'exit 0'
expect "a failed download: red, not a kill" 1 "NOT A KILL" 'echo "Could not GET https://repo/x.pom"; exit 1'

# the apply step refuses a mutation that changes nothing, and only the verdict script may be handed the unit suite bare
for f in 1_cicd/src/cicd/*mutation*.yml; do
  if grep -qE '^ *run: (sh|bash) [^ ]*cloud-android-test-engine\.sh unit [^|]*$' "$f" && ! grep -qE '^ *continue-on-error: true' "$f"; then
    echo "FAIL $f: the unit suite is the verdict (red on a kill)"; fail=1
  fi
done
for f in finterm mail nav store-tally; do
  y=1_cicd/src/cicd/$f-mutation.yml
  grep -q 'cloud-android-mutation-verdict.sh' "$y" || { echo "FAIL $y: no verdict step"; fail=1; }
  grep -q 'mutation target missing' "$y" || { echo "FAIL $y: a missing target is not refused"; fail=1; }
  cmp -s "$y" ".github/workflows/$f-mutation.yml" || { echo "FAIL .github/workflows/$f-mutation.yml differs from its source"; fail=1; }
done
exit $fail
