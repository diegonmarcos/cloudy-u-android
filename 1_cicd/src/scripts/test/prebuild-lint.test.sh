#!/usr/bin/env bash
# #2208 P1c stage A: the lint injector and the ktlint+detekt runner, each proven red by its own mutants.
# python3 (pyyaml), bash only; ktlint and detekt are replaced by stubs that print planted findings. No network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT

# ── the injector ──
F="$T/fx"; mkdir -p "$F/1_cicd/src/cicd" "$F/1_cicd/src/data" "$F/1_cicd/src/templates"
cp "$S/templates/_lint.yml.in" "$F/1_cicd/src/templates/"
python3 - "$S/data/lint-fleet.json" "$F/1_cicd/src/data/lint-fleet.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["rollout"] = {"android": ["ship-a.yml", "ship-c.yml"]}
json.dump(d, open(sys.argv[2], "w"))
PY
mk() { printf 'name: x\nenv:\n  WORK_DIR: ac_cloud-%s\non: push\njobs:\n  build_and_publish:\n%s    runs-on: ubuntu-latest\n    steps:\n      - run: sh 1_cicd/dist/scripts/cloud-android-publish-gate.sh check\n' "$2" "$3" > "$F/1_cicd/src/cicd/$1"; }
mk ship-a.yml a ""; mk ship-b.yml b ""; mk ship-c.yml c "    needs: [other]
"
printf '  other:\n    runs-on: ubuntu-latest\n    steps:\n      - run: true\n' >> "$F/1_cicd/src/cicd/ship-c.yml"
INJ="$S/scripts/cloud-android-lint-inject.py"
python3 "$INJ" inject "$F"
grep -q "LINT-MANAGED" "$F/1_cicd/src/cicd/ship-a.yml" && grep -q "needs: \[lint\]  # lint-managed" "$F/1_cicd/src/cicd/ship-a.yml" \
    && ok "a rolled-out ship workflow gets the fenced lint job and the needs line" || fail "I1 the lint was not injected"
grep -q "LINT-MANAGED" "$F/1_cicd/src/cicd/ship-b.yml" && fail "I2 a workflow not on the rollout list got the lint" || ok "a workflow not on the rollout list gets nothing"
grep -q "needs: \[other\]" "$F/1_cicd/src/cicd/ship-c.yml" && [ "$(grep -c "lint-managed" "$F/1_cicd/src/cicd/ship-c.yml")" = 1 ] && ok "a build job behind another job: the root of its chain gets the needs line" || fail "I3 the chain root of ship-c did not get the needs line"
python3 "$INJ" check "$F" && ok "inject is idempotent (check is clean)" || fail "I4 a second inject would change the files"
python3 "$S/scripts/cloud-android-lint-coverage-guard.py" audit --root "$F" --repo r >/dev/null 2>&1 || true
mkdir -p "$F/.github/workflows"; cp "$F/1_cicd/src/cicd/ship-a.yml" "$F/.github/workflows/"
AUD="$(python3 "$S/scripts/cloud-android-lint-coverage-guard.py" audit --root "$F" --repo r --data "$F/1_cicd/src/data/lint-fleet.json")"
grep -q "gate" <<<"$AUD" \
    && ok "the coverage guard sees the injected build job as gated" || fail "I5 the injected build job is not gated"
python3 - "$F/1_cicd/src/data/lint-fleet.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["rollout"] = {"android": []}; json.dump(d, open(sys.argv[1], "w"))
PY
python3 "$INJ" inject "$F"
grep -q "LINT-MANAGED\|lint-managed" "$F/1_cicd/src/cicd/ship-a.yml" && fail "I6 removing a workflow from the rollout left the lint behind" || ok "removing a workflow from the rollout strips the block and the needs line"

# ── the runner, with stub tools ──
R="$T/rt"; mkdir -p "$R/ac_x/app/src/main" "$R/ac_x/app/src/test" "$R/1_cicd/src/cicd"
echo 'class A' > "$R/ac_x/app/src/main/A.kt"; echo 'class T' > "$R/ac_x/app/src/test/T.kt"
printf 'env:\n  WORK_DIR: ac_x\n' > "$R/1_cicd/src/cicd/ship-x.yml"
cat > "$T/ktlint" <<'K'
#!/bin/sh
case "$*" in *src/test*) echo "test file scanned" >&2; exit 3 ;; esac
[ -z "$KT_OUT" ] || printf '%s\n' "$KT_OUT"
[ -z "$KT_OUT" ] || exit 1; exit 0
K
cat > "$T/detekt" <<'D'
#!/bin/sh
rep=""; while [ $# -gt 0 ]; do [ "$1" = "--report" ] && rep="${2#txt:}"; shift; done
if [ "${DT_CRASH:-}" = 1 ]; then exit 2; fi
printf '%s' "${DT_OUT:-}" > "$rep"; exit 0
D
chmod +x "$T/ktlint" "$T/detekt"
cp "$S/scripts/cloud-android-prebuild-lint.py" "$T/pl.py"
mkdir -p "$T/data/lint"; cp "$S"/data/lint/* "$T/data/lint/"; mkdir -p "$T/scripts"; mv "$T/pl.py" "$T/scripts/"
run() { python3 "$T/scripts/pl.py" android --workflow 1_cicd/src/cicd/ship-x.yml --root "$R" --ktlint "$T/ktlint" --detekt "$T/detekt" "$@" >/dev/null 2>&1; }
echo '{"android": {}}' > "$T/data/lint-baselines.json"
run && fail "R1 a directory with no baseline entry stayed green" || ok "R1 a directory with no baseline entry goes red"
run --update && ok "--update writes the baseline" || fail "update failed"
run && ok "at its baseline the runner is green (test sources are not scanned)" || fail "R2 green tree went red"
KT_OUT='ac_x/app/src/main/A.kt:1:1: Unused import (standard:no-unused-imports)' run && fail "R3 a new ktlint finding stayed green" || ok "R3 a new ktlint finding goes red"
DT_OUT='PrintStackTrace - [x] at /r/ac_x/A.kt:1:1 - Signature=s
' run && fail "R4 a new detekt finding stayed green" || ok "R4 a new detekt finding goes red"
KT_OUT='ac_x/A.kt:1:1: Parse error (kotlin)' run && fail "R5 a parse error stayed green" || ok "R5 a Kotlin parse error goes red"
DT_CRASH=1 run && fail "R6 a crashed detekt stayed green" || ok "R6 a crashed tool goes red, never a silent pass"
KT_OUT='ac_x/app/src/main/A.kt:1:1: Unused import (standard:no-unused-imports)' run --update
run && fail "R7 a fixed finding left in the baseline stayed green" || ok "R7 a stale baseline (finding fixed) goes red until lowered"
run --warn-stale && ok "--warn-stale lets a fixed finding through the ship lint (the ratchet fails it)" || fail "R8 warn-stale still failed"
[ "$FAILURES" -eq 0 ] || { echo "$FAILURES failure(s)"; exit 1; }
echo "all ok"
