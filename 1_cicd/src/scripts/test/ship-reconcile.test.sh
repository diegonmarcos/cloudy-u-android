#!/usr/bin/env bash
# ship-reconcile.test -- #2304 staleness / #2307 one-re-run rules on a throwaway git repo, then each rule broken in a copy of
# the script and required RED. python3 + PyYAML + git; no network, no build.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src/scripts"
[ -f "$S/cloud-android-ship-reconcile.py" ] || { echo "ERROR missing the reconcile script -- unrun, not passing"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT

cat > "$WORK/cases.py" <<'PY'
import importlib.util, os, subprocess, sys
src, tmp, scripts = sys.argv[1:4]
sys.path.insert(0, scripts)
spec = importlib.util.spec_from_file_location("r", src)
r = importlib.util.module_from_spec(spec); spec.loader.exec_module(r)
repo = os.path.join(tmp, "repo"); os.makedirs(repo)
def git(*a): return subprocess.run(["git", "-C", repo, *a], capture_output=True, text=True, check=True).stdout.strip()
def commit(path):
    os.makedirs(os.path.dirname(os.path.join(repo, path)), exist_ok=True)
    open(os.path.join(repo, path), "a").write("x\n")
    git("add", path); git("-c", "user.name=t", "-c", "user.email=t@t", "commit", "-qm", path)
    return git("rev-parse", "HEAD")
git("init", "-q")
base = commit("app/a.kt"); lib = commit("libs/u/b.kt"); tester = commit("app/test.sh"); other = commit("other/c")
pat, paths = ["app/**", "libs/u/**"], ("app/a.kt", "libs/u")
def st(sidecars, identity="new", decide=lambda b: True, p=pat, h=paths):
    return r.stale(repo, "app", p, sidecars, identity, h, decide)
side = lambda c: "old\n" + c + "\n"
bad = []
def eq(name, got, want):
    if got != want: bad.append(f"{name}: {got!r} != {want!r}")
eq("lib change since the published build", st([side(base)]), ("stale", lib))
eq("published from the change itself", st([side(lib)]), ("current", None))
eq("same identity", st([side(base)], identity="old"), ("current", None))
eq("lib usage says the part is unused", st([side(base)], decide=lambda b: False), ("current", None))
eq("watched but not hashed (tester)", st([side(lib)]), ("current", None))
eq("hashed but not watched", st([side(base)], p=["app/**"]), ("current", None))
eq("one ABI behind", st([side(lib), side(base)]), ("stale", lib))
eq("no sidecar", st([None]), ("no-baseline", None))
eq("no asset", st([]), ("no-baseline", None))
eq("unknown commit", st([side("0" * 40)]), ("no-baseline", None))
def run(i, concl, sha="new", ev="push", status="completed"):
    return {"id": i, "status": status, "conclusion": concl, "head_sha": sha, "event": ev}
has = lambda sha: sha == "new"
eq("nothing covers it", r.verdict([run(1, "success", "old")], has), "dispatch")
eq("cancelled", r.verdict([run(1, "cancelled")], has), "dispatch")
eq("active", r.verdict([run(1, None, "old", status="queued")], has), "busy")
eq("failed build", r.verdict([run(1, "failure")], has), "failed")
eq("old failure", r.verdict([run(1, "failure", "old")], has), "dispatch")
eq("already built", r.verdict([run(1, "success", ev="repository_dispatch")], has), "attempted")
eq("manual run never stamps", r.verdict([run(1, "success", ev="workflow_dispatch")], has), "dispatch")
due = lambda *runs: r.rerun_due(list(runs), "headsha")[0]
eq("red on older commit", due(run(2, "failure", "old"), run(1, "success", "older")), True)
eq("red on head", due(run(2, "failure", "headsha")), False)
eq("green", due(run(2, "success", "old"), run(1, "failure", "older")), False)
eq("newest by id", due(run(1, "failure", "old"), run(3, "success", "old")), False)
eq("cancelled is skipped", due(run(3, "cancelled", "headsha"), run(2, "failure", "old")), True)
eq("active verify", due(run(3, None, "headsha", status="in_progress"), run(2, "failure", "old")), False)
eq("re-run used up", due(run(3, "failure", "old"), run(2, "failure", "older", "workflow_dispatch")), False)
eq("green resets the allowance", due(run(3, "failure", "old"), run(2, "success", "o"), run(1, "failure", "o", "workflow_dispatch")), True)
print("\n".join(bad)); sys.exit(1 if bad else 0)
PY

FAILURES=0
run() { rm -rf "$WORK/repo"; python3 "$WORK/cases.py" "$1" "$WORK" "$S"; }
if run "$S/cloud-android-ship-reconcile.py"; then echo "ok     the rules hold"; else echo "FAIL   the rules"; FAILURES=1; fi

mutant() { # label, python literal to find, replacement
    python3 - "$S/cloud-android-ship-reconcile.py" "$WORK/m.py" "$2" "$3" <<'PY' || { echo "FAIL   $1: mutation did not apply"; FAILURES=1; return; }
import sys
s = open(sys.argv[1]).read()
if sys.argv[3] not in s: sys.exit(1)
open(sys.argv[2], "w").write(s.replace(sys.argv[3], sys.argv[4], 1))
PY
    if run "$WORK/m.py" >/dev/null 2>&1; then echo "FAIL   $1 stayed green"; FAILURES=1; else echo "ok     red: $1"; fi
}
mutant "identity ignored"            'if lines[0] == identity:'            'if False:'
mutant "lib usage ignored"           'or not decide(base)'                  ''
mutant "unwatched files counted"     'fan.fires("paths", patterns, [f]) and ' ''
mutant "unhashed files counted"      ' and fan.under([f], paths)'           ''
mutant "busy ignored"                'return "busy"'                        'pass'
mutant "failed build re-dispatched"  'return "failed"'                      'pass'
mutant "attempted re-dispatched"     'return "attempted"'                   'pass'
mutant "red on head re-run"          'if done[0]["head_sha"] == head:'      'if False:'
mutant "second re-run allowed"       'if r["event"] == "workflow_dispatch":' 'if False:'
mutant "green never resets"          'if r["conclusion"] == "success":
            break'  'if False:
            break'

# the real tree: every entry of the verify list exists and can be dispatched; ships have a dispatch trigger
python3 - "$ROOT" "$S" <<'PY' || FAILURES=1
import json, sys, yaml, importlib.util
root, s = sys.argv[1:3]
sys.path.insert(0, s)
for w in json.load(open(root + "/1_cicd/src/data/verify-rerun.json"))["workflows"]:
    y = yaml.safe_load(open(f"{root}/1_cicd/src/cicd/{w}"))
    assert "workflow_dispatch" in y[True], w + " has no workflow_dispatch"
spec = importlib.util.spec_from_file_location("r", s + "/cloud-android-ship-reconcile.py")
r = importlib.util.module_from_spec(spec); spec.loader.exec_module(r)
n = len(r.ships(root))
assert n >= 40, f"only {n} ships are reconcilable: the dispatch trigger is missing"
print(f"ok     {n} ships reconcilable")
PY
[ "$FAILURES" = 0 ] && echo "ship-reconcile: PASS" || echo "ship-reconcile: FAIL"
exit "$FAILURES"
