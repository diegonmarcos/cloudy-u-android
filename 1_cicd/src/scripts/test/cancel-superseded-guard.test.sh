#!/usr/bin/env bash
# cancel-superseded-guard.test — plant each way the cancel policy can break and require RED, then
# require the real tree GREEN. A guard that has never been seen failing proves nothing.
#
# Mutants (fixture, then a copy of the real workflows):
#   M1 push-triggered check with no concurrency          M2 cancel-in-progress: false
#   M3 cancel only on pull_request (the old expression)  M4 group unique per commit (sha)
#   M5 Ship workflow with cancel-in-progress: true       M6 Ship cancelling on push by expression
#   M7 exempt entry with no reason                       M8 exempt publisher that cancels
#   M9 stale exempt entry (no such workflow)
#   M12 Ship group shared by push and dispatch runs (a pending dispatched Ship is replaced)
# python3 + PyYAML; no network, no build.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-cancel-superseded-guard.py"
[ -f "$G" ] || { echo "ERROR missing $G — unrun, not passing"; exit 1; }
python3 -c 'import yaml' 2>/dev/null || { echo "ERROR PyYAML missing — unrun, not passing"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$WORK/t"

wf() { # name displayname concurrency-block-or-empty
    printf 'name: "%s"\non:\n  push:\n    branches: [main]\n  workflow_dispatch:\n%s\njobs:\n  a:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo\n' "$2" "$3" > "$T/.github/workflows/$1"
}
CANCEL='concurrency:
  group: x-${{ github.ref }}
  cancel-in-progress: true'
fixture() { # builds a green fixture: one check, one Ship, one exempt publisher
    rm -rf "$T"; mkdir -p "$T/.github/workflows" "$T/1_cicd/src/data"
    wf check.yml "check" "$CANCEL"
    wf ship-app.yml "Ship → App" "concurrency:
  group: ship-\${{ github.ref }}-\${{ github.event_name }}
  cancel-in-progress: false"
    wf publish.yml "Build → zip" "concurrency:
  group: pub-\${{ github.ref }}
  cancel-in-progress: false"
    printf '{"exempt":{"publish.yml":"publishes a release asset, never cancelled mid-flight"}}' > "$T/1_cicd/src/data/cancel-superseded.json"
}
expect() { # <green|red> <label>
    python3 "$G" "$T" >"$WORK/out" 2>&1; rc=$?
    if [ "$1" = green ] && [ $rc -eq 0 ]; then ok "$2"
    elif [ "$1" = red ] && [ $rc -eq 1 ]; then ok "$2 (red as required)"
    else fail "$2 — exit $rc, wanted $1"; sed 's/^/         /' "$WORK/out"; fi
}

fixture; expect green "fixture: check cancels, Ship and publisher do not"
fixture; wf check.yml "check" "";                                   expect red "M1 no concurrency on a push-triggered check"
fixture; sed -i 's/cancel-in-progress: true/cancel-in-progress: false/' "$T/.github/workflows/check.yml"; expect red "M2 cancel-in-progress false"
fixture; sed -i "s/cancel-in-progress: true/cancel-in-progress: \${{ github.event_name == 'pull_request' }}/" "$T/.github/workflows/check.yml"; expect red "M3 cancel on pull_request only"
fixture; sed -i 's/github.ref/github.sha/' "$T/.github/workflows/check.yml"; expect red "M4 group unique per commit"
fixture; sed -i 's/cancel-in-progress: false/cancel-in-progress: true/' "$T/.github/workflows/ship-app.yml"; expect red "M5 Ship cancels in progress"
fixture; sed -i "s/cancel-in-progress: false/cancel-in-progress: \${{ github.event_name == 'push' }}/" "$T/.github/workflows/ship-app.yml"; expect red "M6 Ship cancels on push by expression"
fixture; printf '{"exempt":{"publish.yml":""}}' > "$T/1_cicd/src/data/cancel-superseded.json"; expect red "M7 exempt entry without a reason"
fixture; sed -i 's/cancel-in-progress: false/cancel-in-progress: true/' "$T/.github/workflows/publish.yml"; expect red "M8 exempt publisher cancels"
fixture; printf '{"exempt":{"publish.yml":"publishes a release asset, never cancelled mid-flight","gone.yml":"a workflow that was deleted a while ago"}}' > "$T/1_cicd/src/data/cancel-superseded.json"; expect red "M9 stale exempt entry"
fixture; wf ship-app.yml "Deploy → fleet" "";  expect green "a Ship-prefixed file with no concurrency is allowed (never cancelled)"
fixture; sed -i 's/-\${{ github.event_name }}$//' "$T/.github/workflows/ship-app.yml"; expect red "M12 Ship push and dispatch runs share a group"

# #2377 probes: the dispatch group of a patch-taking workflow differs from its push group and between patches
PATCHED='    inputs:
      patch_path: { required: false, default: "" }
concurrency:
  group: x-${{ github.ref }}${{ github.event_name == '"'"'workflow_dispatch'"'"' && format('"'"'-dispatch-{0}'"'"', inputs.patch_path) || '"'"''"'"' }}
  cancel-in-progress: true'
fixture; wf check.yml "check" "$PATCHED"; expect green "a probe grouped by its patch"
fixture; wf check.yml "check" "$PATCHED"; sed -i 's/^  group: x-.*/  group: x-${{ github.ref }}/' "$T/.github/workflows/check.yml"; expect red "M10 probe dispatches share the push group"
fixture; wf check.yml "check" "$PATCHED"; sed -i 's/inputs\.patch_path/github.actor/' "$T/.github/workflows/check.yml"; expect red "M11 probe group not keyed on the patch"

# Real tree, then the same mutants planted into a copy of its workflows.
rm -rf "$T"; mkdir -p "$T/.github" "$T/1_cicd/src/data"
cp -r "$ROOT/.github/workflows" "$T/.github/workflows"; cp "$ROOT/1_cicd/src/data/cancel-superseded.json" "$T/1_cicd/src/data/"
expect green "real workflows"
victim="$(cd "$T/.github/workflows" && grep -l 'cancel-in-progress: true' *.yml | grep -v '^ship' | head -1)"
[ -n "$victim" ] && { sed -i 's/cancel-in-progress: true/cancel-in-progress: false/' "$T/.github/workflows/$victim"; expect red "real tree, $victim stops cancelling"; cp "$ROOT/.github/workflows/$victim" "$T/.github/workflows/$victim"; } || fail "no cancelling workflow found in the real tree"
ship="$(cd "$T/.github/workflows" && ls ship-*.yml | head -1)"
python3 - "$T/.github/workflows/$ship" <<'PY'
import re,sys
p=sys.argv[1]; s=open(p).read()
if re.search(r'^concurrency:', s, re.M):
    s=re.sub(r'(^concurrency:\n(?:[ ].*\n)*?[ ]+cancel-in-progress:)[^\n]*', r'\1 true', s, count=1, flags=re.M)
else:
    s=re.sub(r'^jobs:', 'concurrency:\n  group: x-${{ github.ref }}\n  cancel-in-progress: true\n\njobs:', s, count=1, flags=re.M)
open(p,'w').write(s)
PY
expect red "real tree, $ship cancels in progress"
cp "$ROOT/.github/workflows/$ship" "$T/.github/workflows/$ship"
sed -i 's/^\(  group: ship-.*\)-\${{ github.event_name }}$/\1/' "$T/.github/workflows/$ship"; expect red "real tree, $ship shares its group between push and dispatch"
cp "$ROOT/.github/workflows/$ship" "$T/.github/workflows/$ship"

for probe in wasm-platform-compile.yml; do
    sed -i "s/^  group: .*/  group: x-\${{ github.ref }}/" "$T/.github/workflows/$probe"; cp "$ROOT/.github/workflows/$ship" "$T/.github/workflows/$ship"
    expect red "real tree, $probe probes rejoin the push group"; cp "$ROOT/.github/workflows/$probe" "$T/.github/workflows/$probe"
done

# the dispatched nav walk is grouped per `apps` input: an unrelated push never cancels it, a newer dispatch of the same apps does
python3 - "$ROOT/.github/workflows/test-nav-runtime.yml" <<'PY' && ok "the nav runtime walk's group is per dispatched apps (push runs keep the ref group)" || fail "the nav runtime walk group does not separate dispatched apps from pushes"
import sys, yaml
d = yaml.safe_load(open(sys.argv[1]))
g = d["concurrency"]["group"]
sys.exit(0 if ("inputs.apps" in g and "workflow_dispatch" in g and "github.ref" in g and d["concurrency"]["cancel-in-progress"] is True) else 1)
PY
cp "$ROOT/.github/workflows/test-nav-runtime.yml" "$T/.github/workflows/test-nav-runtime.yml"
sed -i "s/format('dispatch-{0}', inputs.apps)/format('dispatch-{0}', github.ref)/" "$T/.github/workflows/test-nav-runtime.yml"
python3 - "$T/.github/workflows/test-nav-runtime.yml" <<'PY' && fail "mutant: a dispatch group keyed by ref stayed accepted" || ok "mutant: a dispatch group keyed by ref (killed by any push) is caught"
import sys, yaml
g = yaml.safe_load(open(sys.argv[1]))["concurrency"]["group"]
sys.exit(0 if "inputs.apps" in g else 1)
PY

[ "$FAILURES" -eq 0 ] && { echo "cancel-superseded-guard.test: all green"; exit 0; }
echo "cancel-superseded-guard.test: $FAILURES failure(s)"; exit 1
