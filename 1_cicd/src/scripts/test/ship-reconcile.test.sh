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
import contextlib, importlib.util, io, os, subprocess, sys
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
eq("the oldest published app is queued first", [x[0] for x in r.oldest_first(repo, [("a",), ("b",)], {"a": [side(other)], "b": [side(base)]})], ["b", "a"])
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
eq("a held push run shipped nothing", r.verdict([run(1, "success", ev="push")], has), "dispatch")
man = "workflow_dispatch"
eq("a later published manual green supersedes a red", r.verdict([run(2, "success", ev=man), run(1, "failure")], has), "dispatch")
eq("a later dispatched green supersedes a red", r.verdict([run(1, "failure"), run(2, "success", ev="repository_dispatch")], has), "attempted")
eq("a later held push does not clear a red", r.verdict([run(2, "success"), run(1, "failure")], has), "failed")
eq("a later cancel does not clear a red", r.verdict([run(2, "cancelled"), run(1, "failure")], has), "failed")
eq("a later red beats an older green", r.verdict([run(1, "success", ev=man), run(2, "failure")], has), "failed")
eq("a green without the change clears nothing", r.verdict([run(2, "success", "old", man), run(1, "failure")], has), "failed")
off = lambda i: i == 2
eq("publishing off is no verdict", r.verdict([run(2, "failure", ev=man)], has, off), "dispatch")
eq("publishing off hides no older red", r.verdict([run(2, "failure", ev=man), run(1, "failure")], has, off), "failed")
eq("publishing off keeps an older green", r.verdict([run(2, "failure", ev=man), run(1, "success", ev="repository_dispatch")], has, off), "attempted")
eq("a manual red with publishing on halts", r.verdict([run(3, "failure", ev=man)], has, off), "failed")
eq("only a dispatch can turn publishing off", r.verdict([run(2, "failure")], has, off), "failed")
def fake(title):
    return lambda *a: '{"jobs":[{"id":7,"conclusion":"failure"}]}' if "/jobs" in a[0] else '[{"title":"%s"}]' % title
real_api = r.api
for name, answer, want in (("off annotation", fake("Dispatched with publishing turned off"), True),
                           ("other annotation", fake("Nothing was published"), False), ("unreadable", lambda *a: None, False)):
    r.api = answer
    eq(name, r.publishing_off("o/r", 1), want)
r.api = real_api
guard = open(os.path.join(scripts, "cloud-android-publish-guard.sh")).read()
eq("the guard still writes that title", '_red "%s"' % r.OFF in guard, True)
# the halt names the verdict run, never the publishing-off one
posted, real_runs, real_off = [], r.runs_of, r.publishing_off
r.runs_of = lambda repo, wf: [dict(run(2, "failure", lib, man), html_url="off"), dict(run(1, "failure", lib), html_url="real")]
r.publishing_off = lambda repo, i: i == 2
r.api = lambda *a: posted.append(a) or "[]"
with contextlib.redirect_stdout(io.StringIO()):  # its ::error:: line would annotate the CI run
    raised = r.raise_once(repo, "o/r", ["a"], [("a", "w", "e", "failed", lib)])
eq("halt raised", raised, 1)
eq("on the verdict run", [x for c in posted for x in c if x.startswith("context=")], ["context=ship-wave/halt/1"])
r.api, r.runs_of, r.publishing_off = real_api, real_runs, real_off
cap = "Pre-build compile: g: The job has exceeded the maximum execution time of 8m0s"
named = "Pre-build compile: g: timed out at 8 min in task :libs:core:compileReleaseKotlin"
eq("a run cut by its timeout failed, naming the task", r.outcome("cancelled", [cap, named]), ("timed_out", named))
eq("a run cut by its timeout failed", r.outcome("cancelled", [cap])[0], "timed_out")
eq("a superseded run is only cancelled", r.outcome("cancelled", ["The operation was canceled."]), ("cancelled", ""))
eq("a green run stays green", r.outcome("success", [cap]), ("success", ""))
real_notes = r.notes_of
r.notes_of = lambda repo, i: [named] if i in (1, 3) else ["The operation was canceled."]
eq("a timed out app gets one retry", r.verdict(r.read_cuts("o/r", [run(1, "cancelled")], has), has), "dispatch")
eq("a second timeout stays failed", r.verdict(r.read_cuts("o/r", [run(1, "cancelled"), run(3, "cancelled")], has), has), "failed")
eq("a timeout of older source costs no retry", r.verdict([run(1, "timed_out", "old"), run(2, "timed_out")], has), "dispatch")
eq("a failure after a timeout is failed", r.verdict([run(1, "timed_out"), run(2, "failure")], has), "failed")
eq("a superseded run is queued again", r.verdict(r.read_cuts("o/r", [run(2, "cancelled")], has), has), "dispatch")
r.notes_of = real_notes
eq("a timeout is retried once, the second halts", r.drive(lambda: [("a", "a", "a", "dispatch", None)], lambda w: {"a": r.outcome("cancelled", [cap])[0]}, 5, None), ([["a"], ["a"]], ["a"]))
# waves: a fake fleet where a green ship makes the app current
def fleet(n, red=(), busy=0, cancel=(), broken=()):
    st = {f"a{i:02}": "failed" if f"a{i:02}" in broken else "dispatch" for i in range(n)}
    log, waits, cancels = [], [busy], set(cancel)
    def look():
        rows = [(a, a, a, s, None) for a, s in st.items()]
        if waits[0]:
            rows.append(("z", "z", "z", "busy", None))
        return rows
    def ship(wave):
        log.append(len(wave))
        out = {}
        for a, *_ in wave:
            c = "failure" if a in red else "cancelled" if a in cancels else "success"
            cancels.discard(a)
            st[a] = "failed" if c == "failure" else "dispatch" if c == "cancelled" else "current"
            out[a] = c
        return out
    def pause():
        if not waits[0]: raise RuntimeError("paused with nothing busy")
        waits[0] -= 1
    def go(size=5):
        waves, failed = r.drive(look, ship, size, pause)
        return waves, failed, log, waits[0]
    return go
waves, failed, log, _ = fleet(12)()
eq("12 apps go in three waves", (log, failed), ([5, 5, 2], []))
eq("each app once", sorted(a for w in waves for a in w), [f"a{i:02}" for i in range(12)])
waves, failed, log, _ = fleet(12, red={"a06"})()
eq("first failure halts the queue", (log, failed), ([5, 5], ["a06"]))
waves, failed, log, left = fleet(3, busy=2)()
eq("waits for the running wave", (log, left), ([3], 0))
eq("a cancelled run is queued again", fleet(6, cancel={"a00"})()[2], [5, 2])
waves, failed, log, _ = fleet(12, broken={"a00"})()
eq("a failed app is left out, the others ship", (log, sum(waves, [])), ([5, 5, 1], [f"a{i:02}" for i in range(1, 12)]))
eq("and it stays raised", failed, ["a00"])
eq("a red wave still stops the run", fleet(12, broken={"a00"}, red={"a03"})()[1:3], (["a00", "a03"], [5]))
published = [[("a", "a", "a", "dispatch", None)], [("b", "b", "b", "dispatch", None)], []]
eq("red after publishing still halts", r.drive(lambda: published.pop(0), lambda wave: {wave[0][0]: "failure"}, 5, None), ([["a"]], ["a"]))
slow = {"a": "dispatch", "b": "dispatch"}
cuts = []
def timing_out(wave):
    out = {a: "timed_out" if a == "a" else "success" for a, *_ in wave}
    slow.update({a: "current" for a, c in out.items() if c == "success"})
    cuts.extend(a for a, c in out.items() if c == "timed_out")
    if len(cuts) == 2: slow["a"] = "failed"  # what the next survey reads
    return out
eq("a second timeout stops the later waves", r.drive(lambda: [(a, a, a, s, None) for a, s in slow.items()], timing_out, 1, None), ([["a"], ["a"]], ["a"]))
def never(wave): return {a: "cancelled" for a, *_ in wave}
eq("an app cancelled twice halts", r.drive(lambda: [("a", "a", "a", "dispatch", None)], never, 5, None)[1], ["a"])
for k in range(8):
    os.makedirs(f"{tmp}/h{k}/1_cicd/src/data", exist_ok=True)
open(f"{tmp}/h0/1_cicd/src/data/fanout-budget.json", "w").write('{"budget": 5}')
real = r.ships
r.ships = lambda root: [(f"app{i}", "w", "e", ["libs/u/**", f"app{i}/**"]) for i in range(7)]
eq("a lib change starting 7 ships is held", r.hold(f"{tmp}/h0", ["libs/u/b.kt"])[0], False)
eq("five ships go", r.hold(f"{tmp}/h0", [f"app{i}/a" for i in range(5)])[0], True)
eq("six ships are held", r.hold(f"{tmp}/h0", [f"app{i}/a" for i in range(6)])[0], False)
r.ships = real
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
mutant "queue in name order"          'return sorted(rows, key=age)'            'return rows'
mutant "identity ignored"            'if lines[0] == identity:'            'if False:'
mutant "lib usage ignored"           'or not decide(base)'                  ''
mutant "unwatched files counted"     'fan.fires("paths", patterns, [f]) and ' ''
mutant "unhashed files counted"      ' and fan.under([f], paths)'           ''
mutant "busy ignored"                'return "busy"'                        'pass'
mutant "failed build re-dispatched"  'else "failed"'                        'else "dispatch"'
mutant "attempted re-dispatched"     'return "attempted"'                   'pass'
mutant "green never supersedes"      'if r["conclusion"] == "success" and r["event"] != "push":' 'if False:'
mutant "held push clears a red"      ' and r["event"] != "push"'             ''
mutant "oldest run is the verdict"   'reverse=True):
        if not contains'          'reverse=False):
        if not contains'
mutant "run without the change counts" 'if not contains(r["head_sha"]):'    'if False:'
mutant "publishing off is a verdict" ' and not (r["event"] == "workflow_dispatch" and off(r["id"]))' ''
mutant "a push can be publishing off" 'r["event"] == "workflow_dispatch" and off' 'off'
mutant "any red read as publishing off" 'if any(n.get("title") == OFF'       'if any(True'
mutant "a timed out run is only cancelled" 'conclusion=outcome(r["conclusion"], notes_of(repo, r["id"]))[0]' 'conclusion=r["conclusion"]'
mutant "no retry after a timeout"    'RETRIES = 1' 'RETRIES = 0'
mutant "unlimited timeout retries"   'RETRIES = 1' 'RETRIES = 99'
mutant "no retry of a timed out run" 'run["conclusion"] == "timed_out" and cuts <= RETRIES' 'False'
mutant "a timed out run always retried" ' and cuts <= RETRIES else' ' else'
mutant "a timed out wave halts at once" ' and not (concl == "timed_out" and cut[app] <= RETRIES)' ''
mutant "a timed out wave never halts" ' and cut[app] <= RETRIES)' ')'
mutant "halt names any red run"      'has, lambda i: publishing_off(repo, i))
        if not run'  'has, lambda i: False)
        if not run'
mutant "red on head re-run"          'if done[0]["head_sha"] == head:'      'if False:'
mutant "second re-run allowed"       'if r["event"] == "workflow_dispatch":' 'if False:'
mutant "attempted keyed on a manual run" 'run["event"] == "repository_dispatch"' 'run["event"] == "workflow_dispatch"'
mutant "a failed app halts the fleet" 'if any(r[3] == "busy" for r in rows):' 'if failed:
            return waves, failed
        if any(r[3] == "busy" for r in rows):'
mutant "failed app not raised"       'return waves, failed
'                 'return waves, []
'
mutant "red wave goes on"            'return waves, failed + red'           'pass'
mutant "no waiting on a busy wave"   'if any(r[3] == "busy" for r in rows):' 'if False:'
mutant "wave is not capped"          '[:size]'                              ''
mutant "cancelled loop unbounded"    'return waves, failed + lost'          'raise SystemExit(1)'
mutant "budget not applied"          'return len(apps) <= budget(root), apps' 'return True, apps'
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
# every queueable ship is gated: the wave job exists and every job without needs is it (the wasm page job aside)
for app, wf, _, _ in r.ships(root):
    jobs = yaml.safe_load(open(f"{root}/1_cicd/src/cicd/{wf}"))["jobs"]
    assert "wave" in jobs, wf + " has no wave gate"
    loose = [j for j, v in jobs.items() if not v.get("needs") and j not in ("wave", "wasm")]
    assert not loose, f"{wf}: {loose} start without the wave gate"
    for j, v in jobs.items():
        cond = str(v.get("if") or "")
        if "!cancelled()" in cond or "always()" in cond:
            assert "result == 'success'" in cond, f"{wf}: {j} can run when the wave gate holds"
print("ok     every queueable ship is behind the wave gate")
PY
[ "$FAILURES" = 0 ] && echo "ship-reconcile: PASS" || echo "ship-reconcile: FAIL"
exit "$FAILURES"
