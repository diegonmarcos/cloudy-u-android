#!/usr/bin/env bash
# #2208 P1c lint coverage guard: proves it goes red on each way a build job escapes its pre-build lint, or the
# shrink-only lists grow, then holds the real tree to it. python3 (pyyaml), bash only; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-lint-coverage-guard.py"
DATA="$ROOT/1_cicd/src/data/lint-fleet.json"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
green() { python3 "$G" "$@" >/dev/null 2>&1; }

# a fixture repo: one ship workflow, build job `build` (docker build), data with an empty pending list
mk() { # $1 = name, $2 = jobs yaml
    mkdir -p "$T/$1/.github/workflows"
    printf 'name: x\non: push\njobs:\n%s' "$2" > "$T/$1/.github/workflows/ship-x.yml"
}
BUILD='  build:
    runs-on: ubuntu-latest
    steps:
      - run: docker build .
'
LINT='  lint:
    runs-on: ubuntu-latest
    steps:
      - run: hadolint Dockerfile
'
data() { # $1 = out, $2 = pending json list, $3 = ceiling
    python3 - "$DATA" "$1" "$2" "$3" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["lint_pending"] = {"r": json.loads(sys.argv[3])}
d["lint_pending_ceiling"] = {"r": int(sys.argv[4])}
json.dump(d, open(sys.argv[2], "w"))
PY
}
cov() { green coverage --root "$T/$1" --repo r --data "$2"; }

data "$T/d0.json" '[]' 0
mk gated "$LINT$(printf '%s' "$BUILD" | sed 's/^  build:/  build:\n    needs: lint/')"
cov gated "$T/d0.json" && ok "a build job that needs a gating lint job is green" || fail "a gated build job went red"

mk bare "$BUILD"
cov bare "$T/d0.json" && fail "M1 a build job with no lint stayed green" || ok "M1 a build job with no lint and not pending goes red"

mk unneeded "$LINT$BUILD"
cov unneeded "$T/d0.json" && fail "M2 a lint job the build does not need stayed green" || ok "M2 a lint job the build does not need goes red"

mk coe "$(printf '%s' "$LINT" | sed 's/^    runs-on: ubuntu-latest/    runs-on: ubuntu-latest\n    continue-on-error: true/')$(printf '%s' "$BUILD" | sed 's/^  build:/  build:\n    needs: lint/')"
cov coe "$T/d0.json" && fail "M3 a continue-on-error lint stayed green" || ok "M3 a lint job with continue-on-error gates nothing: red"

mk trans "$LINT  mid:
    needs: lint
    runs-on: ubuntu-latest
    steps:
      - run: true
$(printf '%s' "$BUILD" | sed 's/^  build:/  build:\n    needs: mid/')"
cov trans "$T/d0.json" && ok "a gate reached through another job's needs counts" || fail "a transitive gate went red"

data "$T/d1.json" '["ship-x.yml::build"]' 1
cov bare "$T/d1.json" && ok "a pending build job is green" || fail "a pending build job went red"
cov gated "$T/d1.json" && fail "M4 a pending entry that is gated now stayed green" || ok "M4 a stale pending entry (gated now) goes red"
data "$T/d2.json" '["ship-x.yml::build","ship-x.yml::gone"]' 2
cov bare "$T/d2.json" && fail "M5 a pending entry for a vanished job stayed green" || ok "M5 a pending entry for a vanished job goes red"
data "$T/d3.json" '["ship-x.yml::build"]' 5
cov bare "$T/d3.json" && fail "M6 a raised ceiling stayed green" || ok "M6 a ceiling that differs from the list goes red"
data "$T/d4.json" '[]' 1
cov gated "$T/d4.json" && fail "M7 a ceiling above an empty list stayed green" || ok "M7 a ceiling not lowered after the list shrank goes red"

# baselines: actionlint and shellcheck only shrink
python3 - "$DATA" "$T/b.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["actionlint_baseline"] = {"r|a.yml|boom": 1}
d["shellcheck_baseline"] = {"a.sh|SC2086": 2}
json.dump(d, open(sys.argv[2], "w"))
PY
echo '[{"message":"boom","filepath":"a.yml","line":3,"column":1}]' > "$T/al1.json"
echo '[]' > "$T/al0.json"
echo '[{"message":"boom","filepath":"a.yml","line":3},{"message":"new","filepath":"a.yml","line":4}]' > "$T/al2.json"
green actionlint --findings "$T/al1.json" --repo r --data "$T/b.json" && ok "actionlint at its baseline is green (line numbers do not matter)" || fail "actionlint at baseline went red"
green actionlint --findings "$T/al2.json" --repo r --data "$T/b.json" && fail "M8 a new actionlint finding stayed green" || ok "M8 a new actionlint finding goes red"
green actionlint --findings "$T/al0.json" --repo r --data "$T/b.json" && fail "M9 a fixed actionlint finding left in the baseline stayed green" || ok "M9 a stale actionlint baseline entry goes red"
echo '{"comments":[{"file":"a.sh","code":2086},{"file":"a.sh","code":2086}]}' > "$T/sc2.json"
echo '{"comments":[{"file":"a.sh","code":2086},{"file":"a.sh","code":2086},{"file":"a.sh","code":2086}]}' > "$T/sc3.json"
echo '{"comments":[{"file":"a.sh","code":2086}]}' > "$T/sc1.json"
green shellcheck --findings "$T/sc2.json" --data "$T/b.json" && ok "shellcheck at its baseline is green" || fail "shellcheck at baseline went red"
green shellcheck --findings "$T/sc3.json" --data "$T/b.json" && fail "M10 a new shellcheck finding stayed green" || ok "M10 a new shellcheck finding goes red"
green shellcheck --findings "$T/sc1.json" --data "$T/b.json" && fail "M11 a shellcheck baseline not lowered stayed green" || ok "M11 a stale shellcheck baseline goes red"

# hadolint: a repo-local shrink-only baseline of {dockerfile|DLcode: count}
echo '{"_doc":"x","D|DL3008":1}' > "$T/hb.json"
echo '[{"file":"D","code":"DL3008","line":1}]' > "$T/h1.json"; echo '[]' > "$T/h0.json"; echo '[{"file":"D","code":"DL3008"},{"file":"D","code":"DL3009"}]' > "$T/h2.json"
green hadolint --findings "$T/h1.json" --baseline "$T/hb.json" --data "$DATA" && ok "hadolint at its baseline is green" || fail "hadolint at baseline went red"
green hadolint --findings "$T/h2.json" --baseline "$T/hb.json" --data "$DATA" && fail "M12 a new hadolint finding stayed green" || ok "M12 a new hadolint finding goes red"
green hadolint --findings "$T/h0.json" --baseline "$T/hb.json" --data "$DATA" && fail "M13 a stale hadolint baseline stayed green" || ok "M13 a stale hadolint baseline goes red"

# rust: clippy + fmt counts against a repo-local shrink-only baseline
echo '{"_doc":"x","clippy|clippy::too_many_arguments":1,"fmt|diff-hunks":2}' > "$T/rb.json"
echo '{"reason":"compiler-message","message":{"level":"warning","code":{"code":"clippy::too_many_arguments"}}}' > "$T/rc1.json"
printf '{"reason":"compiler-message","message":{"level":"warning","code":{"code":"clippy::too_many_arguments"}}}\n{"reason":"compiler-message","message":{"level":"warning","code":{"code":"clippy::needless_return"}}}\n' > "$T/rc2.json"
printf 'Diff in a.rs:1:\nDiff in b.rs:2:\n' > "$T/rf2.txt"; printf 'Diff in a.rs:1:\n' > "$T/rf1.txt"; printf 'Diff in a.rs:1:\nDiff in b.rs:2:\nDiff in c.rs:3:\n' > "$T/rf3.txt"
green rust --clippy "$T/rc1.json" --fmt "$T/rf2.txt" --baseline "$T/rb.json" --data "$DATA" && ok "rust at its baseline is green" || fail "rust at baseline went red"
green rust --clippy "$T/rc2.json" --fmt "$T/rf2.txt" --baseline "$T/rb.json" --data "$DATA" && fail "M14 a new clippy lint stayed green" || ok "M14 a new clippy lint goes red"
green rust --clippy "$T/rc1.json" --fmt "$T/rf3.txt" --baseline "$T/rb.json" --data "$DATA" && fail "M15 a new fmt diff stayed green" || ok "M15 a new rustfmt diff goes red"
green rust --clippy "$T/rc1.json" --fmt "$T/rf1.txt" --baseline "$T/rb.json" --data "$DATA" && fail "M16 a stale fmt baseline stayed green" || ok "M16 a fixed fmt diff left in the baseline goes red"

# taxonomy (#2210): one Group > Category per workflow and Dagu DAG
mkdir -p "$T/tx/.github/workflows" "$T/tx/infra-obs_dagu/src/dags"; touch "$T/tx/.github/workflows/a.yml" "$T/tx/infra-obs_dagu/src/dags/ops_x.yaml"
tax() { printf '{"groups":{"PIPELINE":["Build"],"OPS":["Dagu jobs"]},"workflows":{"cloudy-u-containers":{%s}},"dagu":{%s}}' "$1" "$2" > "$T/tx.json"; }
txg() { python3 "$G" taxonomy --root "$T/tx" --repo cloudy-u-containers --taxonomy "$T/tx.json" >/dev/null 2>&1; }
tax '"a.yml":"PIPELINE/Build"' '"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}'; txg && ok "a fully declared repo is green" || fail "X0 a declared repo went red"
tax '' '"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}'; txg && fail "X1 a workflow with no category stayed green" || ok "X1 a workflow with no Group > Category goes red"
tax '"a.yml":"PIPELINE/Other"' '"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}'; txg && fail "X2 an unknown category stayed green" || ok "X2 an unknown category (Other) goes red"
tax '"a.yml":"PIPELINE/Build","a.yml":"OPS/Dagu jobs"' '"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}'; txg && fail "X3 a duplicate declaration stayed green" || ok "X3 a workflow declared twice goes red"
tax '"a.yml":"PIPELINE/Build","gone.yml":"PIPELINE/Build"' '"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}'; txg && fail "X4 an entry for a deleted workflow stayed green" || ok "X4 a stale entry goes red"
tax '"a.yml":"PIPELINE/Build"' ''; txg && fail "X5 a Dagu DAG with no entry stayed green" || ok "X5 a Dagu DAG with no category goes red"
out="$(python3 "$G" taxonomy --root "$T/tx" --repo cloudy-u-containers --taxonomy "$T/tx.json" 2>&1)"
case "$out" in *'section "dagu" of cloudy-u-android 1_cicd/src/data/ci-taxonomy.json'*cloud-android-lint-mirror.py\ sync*) ok "X5b the failure names the file and section to edit" ;; *) fail "X5b no file/section in: $out" ;; esac

# taxonomy apps map: the app id must be an existing folder, the workflow a declared one
mkdir -p "$T/tx/ac_cloud-x"
tax2() { printf '{"groups":{"PIPELINE":["Build"],"OPS":["Dagu jobs"]},"workflows":{"cloudy-u-containers":{"a.yml":"PIPELINE/Build"}},"dagu":{"ops_x.yaml":{"category":"OPS/Dagu jobs","group":"ops"}},"apps":{"cloudy-u-containers":{%s}}}' "$1" > "$T/tx.json"; }
tax2 '"a.yml":"ac_cloud-x"'; txg && ok "an app id that is a folder is green" || fail "X6 a valid app id went red"
tax2 '"a.yml":"ac_cloud-nope"'; txg && fail "X7 an unknown app id stayed green" || ok "X7 an app id that is no folder goes red"
tax2 '"gone.yml":"ac_cloud-x"'; txg && fail "X8 an app for an undeclared workflow stayed green" || ok "X8 an app entry for an undeclared workflow goes red"

# mirrored copies: byte-equal script and shared keys, against a file:// stand-in for cloudy-u-android main
mkdir -p "$T/up/scripts" "$T/up/data" "$T/cp"
H="$(dirname "$G")/cloud_ci_fetch.py"
cp "$G" "$H" "$T/up/scripts/"; cp "$DATA" "$T/up/data/lint-fleet.json"; cp "$G" "$H" "$T/cp/"
cp "$DATA" "$T/cp/lint-fleet.json"
python3 "$T/cp/cloud-android-lint-coverage-guard.py" drift --base "file://$T/up/" --data "$T/cp/lint-fleet.json" >/dev/null 2>&1 && ok "a byte-equal mirrored copy is green" || fail "D0 a faithful mirror went red"
echo "# drift" >> "$T/cp/cloud-android-lint-coverage-guard.py"
python3 "$T/cp/cloud-android-lint-coverage-guard.py" drift --base "file://$T/up/" --data "$T/cp/lint-fleet.json" >/dev/null 2>&1 && fail "D1 an edited mirror stayed green" || ok "D1 an edited guard copy goes red"
cp "$G" "$T/cp/"; python3 - "$T/cp/lint-fleet.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["gate_job_re"] = "^never$"; json.dump(d, open(sys.argv[1], "w"))
PY
python3 "$T/cp/cloud-android-lint-coverage-guard.py" drift --base "file://$T/up/" --data "$T/cp/lint-fleet.json" >/dev/null 2>&1 && fail "D2 a loosened gate pattern in a mirror stayed green" || ok "D2 a shared declaration key changed in a mirror goes red"

# the real tree, every repo that is checked out next to this one
for r in cloudy-u-android; do
    [ "$r" = "$(basename "$ROOT")" ] || continue
    green coverage --root "$ROOT" --repo "$r" && ok "$r: every build job is gated or on lint_pending, the list matches its ceiling" || fail "$r: coverage guard is red on the real tree"
done
[ "$FAILURES" -eq 0 ] || { echo "$FAILURES failure(s)"; exit 1; }
echo "all ok"
