#!/usr/bin/env bash
# #2208 P1c stage B: the lint job's compile environment (1_cicd/src/actions/android-compile-env/action.yml) carries the same
# toolchain pins as the ship workflows, so a compile that passes in lint is the compile the ship runs; and the compile-stage
# coverage rule (every rolled-out ship workflow compiles or is on the shrink-only compile_pending) is proven red by mutants.
# python3 (pyyaml), bash only; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src"
G="$S/scripts/cloud-android-lint-coverage-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT

# ── parity: every ship workflow of an app that compiles in lint carries the action's pins ──
OUT="$(python3 - "$S" <<'PY'
import glob, sys, yaml
S = sys.argv[1]
act = yaml.safe_load(open(S + "/actions/android-compile-env/action.yml"))["runs"]["steps"]
pins = {}
for st in act:
    u = st.get("uses", "")
    if u.startswith("actions/setup-java"):
        pins["java"] = str(st["with"]["java-version"])
    if u.startswith("android-actions/setup-android"):
        pins["sdk"] = st["with"]["packages"]
    if u.startswith("gradle/actions/setup-gradle"):
        pins["gradle"] = st["with"]["gradle-version"]
import json, re
cfg = json.load(open(S + "/data/lint-fleet.json"))
bad = 0; n = 0
for f in sorted(glob.glob(S + "/cicd/ship-*.yml")):
    m = re.search(r"^  WORK_DIR: (\S+)", open(f).read(), re.M)
    if not m or m.group(1) not in cfg["compile"]["android"]:
        continue   # only the apps whose lint job compiles must match the action's pins
    y = yaml.safe_load(open(f))
    for jid, job in (y.get("jobs") or {}).items():
        for st in job.get("steps") or []:
            u = st.get("uses", "")
            w = st.get("with") or {}
            for key, use, field in (("java", "actions/setup-java", "java-version"), ("sdk", "android-actions/setup-android", "packages"), ("gradle", "gradle/actions/setup-gradle", "gradle-version")):
                if u.startswith(use) and field in w:
                    n += 1
                    if str(w[field]) != pins[key]:
                        bad += 1
                        print("DIFF %s %s: %s=%r, the compile env pins %r" % (f.split("/")[-1], jid, field, w[field], pins[key]))
print("checked %d pins, %d differ" % (n, bad))
sys.exit(1 if bad else 0)
PY
)"; RC=$?
echo "$OUT" | tail -3
[ "$RC" -eq 0 ] && ok "the compile environment pins JDK, SDK packages and the build tool exactly as every ship workflow does" || fail "P1 a ship workflow's toolchain pin differs from android-compile-env"

# the check workflow's matrix is the declaration
python3 - "$S" <<'PY' && ok "prebuild-compile-check.yml compiles exactly the apps compile.android declares" || fail "P2 the check workflow's matrix differs from compile.android"
import json, sys, yaml
S = sys.argv[1]
m = yaml.safe_load(open(S + "/cicd/prebuild-compile-check.yml"))["jobs"]["compile"]["strategy"]["matrix"]["app"]
sys.exit(0 if sorted(m) == sorted(json.load(open(S + "/data/lint-fleet.json"))["compile"]["android"]) else 1)
PY

# ── coverage of the compile stage ──
mk() { # $1 dir, $2 rollout json, $3 pending json, $4 ceiling, $5 declared apps json, $6 whether the source has the compile step
    mkdir -p "$T/$1/1_cicd/src/cicd" "$T/$1/1_cicd/src/data"
    printf 'env:\n  WORK_DIR: ac_cloud-a\n%s' "$([ "$6" = yes ] && echo '# cloud-android-prebuild-compile.sh ac_cloud-a')" > "$T/$1/1_cicd/src/cicd/ship-a.yml"
    python3 - "$S/data/lint-fleet.json" "$T/$1/1_cicd/src/data/lint-fleet.json" "$2" "$3" "$4" "$5" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["rollout"] = {"android": json.loads(sys.argv[3])}
d["compile_pending"] = {"android": json.loads(sys.argv[4])}
d["compile_pending_ceiling"] = {"android": int(sys.argv[5])}
d["compile"] = {"android": {a: {"task": ":app:compileDebugKotlin"} for a in json.loads(sys.argv[6])}}
json.dump(d, open(sys.argv[2], "w"))
PY
}
chk() { python3 "$G" compile --root "$T/$1" --data "$T/$1/1_cicd/src/data/lint-fleet.json" >/dev/null 2>&1; }
mk c1 '["ship-a.yml"]' '[]' 0 '["ac_cloud-a"]' yes;  chk c1 && ok "a declared app with its compile step is green" || fail "C0 a compiled app went red"
mk c2 '["ship-a.yml"]' '[]' 0 '["ac_cloud-a"]' no;   chk c2 && fail "C1 a declared app without the injected step stayed green" || ok "C1 a declared app whose lint job has no compile step goes red"
mk c3 '["ship-a.yml"]' '[]' 0 '[]' no;              chk c3 && fail "C2 a rolled-out app with no compile and not pending stayed green" || ok "C2 a rolled-out app with no compile stage and not on compile_pending goes red"
mk c4 '["ship-a.yml"]' '["ship-a.yml"]' 1 '[]' no;  chk c4 && ok "a pending app is green" || fail "pending went red"
mk c5 '["ship-a.yml"]' '["ship-a.yml"]' 1 '["ac_cloud-a"]' yes; chk c5 && fail "C3 a compiling app left on compile_pending stayed green" || ok "C3 a stale compile_pending entry goes red"
mk c6 '["ship-a.yml"]' '["ship-a.yml"]' 4 '[]' no;  chk c6 && fail "C4 a raised ceiling stayed green" || ok "C4 a compile_pending ceiling that differs from the list goes red"
chk_real() { python3 "$G" compile --root "$ROOT" >/dev/null 2>&1; }
chk_real && ok "the real tree: every rolled-out ship workflow compiles or is on compile_pending" || fail "C5 the real tree is red"
[ "$FAILURES" -eq 0 ] || { echo "$FAILURES failure(s)"; exit 1; }
echo "all ok"
