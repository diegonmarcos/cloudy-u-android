#!/usr/bin/env bash
# #2208 P1c: the workflow lint (actionlint + shellcheck over a workflow's inline scripts) against its shrink-only baseline, with stub
# tools: a new finding is red, a stale baseline is red (a warning with --warn-stale), a crashed tool is red, a missing baseline is red,
# the learned baseline is green; and the injector puts the gate in front of a workflow-only build job. python3 (pyyaml), bash only.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src/scripts/cloud-android-prebuild-lint-workflow.py"
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/root/1_cicd/src/cicd" "$T/bin"
printf 'name: x\non: push\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo $A\n' > "$T/root/1_cicd/src/cicd/build-x.yml"
stub() { printf '#!/bin/sh\n%s\n' "$2" > "$T/bin/$1"; chmod +x "$T/bin/$1"; }
stub al "echo '[]'"
stub sc "echo '{\"comments\":[]}'"
run() { python3 "$S" "$@" --root "$T/root" --workflow 1_cicd/src/cicd/build-x.yml --actionlint "$T/bin/al" --shellcheck "$T/bin/sc"; }
# baseline lives next to the script (data dir): use a copy of the script tree
mkdir -p "$T/tree/scripts" "$T/tree/data"; cp "$S" "$T/tree/scripts/"; S="$T/tree/scripts/cloud-android-prebuild-lint-workflow.py"
run check >/dev/null 2>&1 && fail "a workflow with no baseline entry passes" || ok "a missing baseline entry is red"
run update >/dev/null 2>&1; run check >/dev/null 2>&1 && ok "the learned baseline is green" || fail "the learned baseline is red"
stub sc "echo '{\"comments\":[{\"file\":\"'\"\$6\"'\",\"code\":2086}]}'"
run check >/dev/null 2>&1 && fail "M1 a new shellcheck finding passes" || ok "M1 a new shellcheck finding is red"
stub sc "echo '{\"comments\":[]}'"; stub al "echo '[{\"message\":\"unknown context\",\"line\":1,\"column\":1}]'; exit 1"
run check >/dev/null 2>&1 && fail "M2 a new actionlint finding passes" || ok "M2 a new actionlint finding is red"
run update >/dev/null 2>&1; stub al "echo '[]'"
run check >/dev/null 2>&1 && fail "M3 a stale baseline passes" || ok "M3 a stale baseline (finding fixed) is red"
run check --warn-stale >/dev/null 2>&1 && ok "--warn-stale lets a fixed finding through the ship job" || fail "--warn-stale is red"
stub sc "echo boom >&2; exit 2"
run check >/dev/null 2>&1 && fail "M4 a crashed shellcheck passes" || ok "M4 a crashed tool is red"
# the injector: a workflow listed under rollout.workflow gets the lint gate in front of its build job
R="$T/inj"; mkdir -p "$R/1_cicd/src/cicd" "$R/1_cicd/src/data" "$R/1_cicd/src/templates"
cp "$ROOT/1_cicd/src/templates/_lint.yml.in" "$ROOT/1_cicd/src/templates/_lint-wf.yml.in" "$R/1_cicd/src/templates/"
cp "$T/root/1_cicd/src/cicd/build-x.yml" "$R/1_cicd/src/cicd/ship-wfonly.yml"
python3 - "$ROOT" "$R" <<'PY'
import json, sys
d = json.load(open(sys.argv[1] + "/1_cicd/src/data/lint-fleet.json"))
d["rollout"] = {"android": [], "workflow": ["ship-wfonly.yml"]}
json.dump(d, open(sys.argv[2] + "/1_cicd/src/data/lint-fleet.json", "w"))
PY
python3 "$ROOT/1_cicd/src/scripts/cloud-android-lint-inject.py" inject "$R" >/dev/null 2>&1
grep -q "lint-workflow.py check\|prebuild-lint-workflow.py check" "$R/1_cicd/src/cicd/ship-wfonly.yml" && grep -q "needs: \[lint\]" "$R/1_cicd/src/cicd/ship-wfonly.yml" && ok "the injector gates a workflow-only build with the workflow lint" || fail "the injector did not gate it"
[ "$F" -eq 0 ] && echo "all ok" || { echo "$F failure(s)"; exit 1; }
