# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-ship-reconcile.py ───
#!/usr/bin/env python3
"""
cloud-android-ship-reconcile -- #2304: ship the apps whose published APK misses a change, in waves of at most the fan-out budget;
#2307: re-run a red verify workflow once on a newer head.

STALE, per app, mirrors the publish gate so a dispatch never meets a gate that skips: the release's <asset>.source sidecar
names the identity (line 1) and the commit (line 2) the bytes were built from. An app is stale when the identity at HEAD
differs, a file changed since that commit is BOTH watched by its ship workflow and hashed by the gate, and the lib usage
decision (#2181) does not say skip. A stale app is dispatched unless a run is already active (busy) or its VERDICT run says
otherwise. VERDICT RUN: the newest run containing the change, not counting a cancelled run, a green push run (a held wave is
green and shipped nothing) or a dispatch with publishing turned off (red by construction). Red = failed (a re-run of the
same source fails again); a green repository_dispatch = attempted; a green manual dispatch publishes but never stamps, so
the app is dispatched.

WAVES: a push that would start more app ships than the budget (fanout-budget.json) starts none of them (`hold`, the `wave`
job of every app ship); `apps` queues every stale app and dispatches one wave, waits for it to be green, then the next. A
failed app is left out of the queue (ordered oldest published first) and raises one error; the rest still ship. A failure inside a wave stops the later waves
of that run. TIMEOUT (#2451): a run cut by its job timeout gets ONE automatic retry; a second timeout of the same source is
failed like any other red.

VERIFY: for each workflow of 1_cicd/src/data/verify-rerun.json whose newest finished run on main is red on a commit that is
no longer HEAD, one workflow_dispatch, unless the current red streak already holds one.

USAGE
  cloud-android-ship-reconcile.py apps   [--root DIR] [--max N] [--dry-run]
  cloud-android-ship-reconcile.py hold   [--root DIR] --range A..B      prints go=true|false (also to GITHUB_OUTPUT)
  cloud-android-ship-reconcile.py verify [--root DIR] [--dry-run]
EXIT 0 ok, 1 a dispatch or a read failed, 2 usage. Needs GH_TOKEN and GITHUB_REPOSITORY.
"""
import glob, importlib.util, json, os, re, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.dont_write_bytecode = True
import cloud_android_ci_fanout as fan  # noqa: E402

VERIFY_DATA = "1_cicd/src/data/verify-rerun.json"
BUDGET_DATA = "1_cicd/src/data/fanout-budget.json"
RED = ("failure", "timed_out", "startup_failure")
RETRIES = 1  # #2451 automatic retries of an app cut by its job timeout
OFF = "Dispatched with publishing turned off"  # the annotation title of cloud-android-publish-guard.sh
CALL = re.compile(r'publish-gate\.sh check "?\$\{?WORK_DIR\}?"?(?![^\n]*--asset)')
EVENT = re.compile(r"^    types: \[(fleet-refresh-[^\]]+)\]$", re.M)


def _load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), os.path.join(HERE, name + ".py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def git(root, *args):
    return subprocess.run(["git", "-C", root, *args], capture_output=True, text=True)


def ancestor(root, a, b):
    return git(root, "merge-base", "--is-ancestor", a, b).returncode == 0


def ships(root):
    """[(app, workflow file, dispatch event, push patterns)] of every ship whose gate judges one app."""
    out = []
    for wf in sorted(glob.glob(os.path.join(root, "1_cicd/src/cicd/ship-*.yml"))):
        text = open(wf).read()
        app, ev = fan.work_dir(wf), EVENT.search(text)
        kind, patterns = fan.triggers(wf)
        if app and ev and kind == "paths" and CALL.search(text):
            out.append((app, os.path.basename(wf), ev.group(1), patterns))
    return out


def assets(root, app):
    try:
        rel = json.load(open(os.path.join(root, app, "build.json"))).get("release") or {}
    except (OSError, ValueError):
        return [], "latest"
    gh = rel.get("gh_release") or {}
    names = [v["gh_asset"] for v in rel.get("variants") or [] if isinstance(v, dict) and v.get("gh_asset")]
    return names or ([gh["asset_name"]] if gh.get("asset_name") else []), gh.get("rolling_tag") or "latest"


def stale(root, app, patterns, sidecars, identity, paths, decide):
    """(state, latest commit touching what is missed): state is stale / current / no-baseline."""
    worst = None
    for body in sidecars:
        lines = (body or "").split()
        base = lines[1] if len(lines) > 1 else ""
        if not re.fullmatch(r"[0-9a-f]{40}", base) or git(root, "cat-file", "-e", base + "^{commit}").returncode:
            return "no-baseline", None
        if lines[0] == identity:
            continue
        diff = git(root, "diff", "--name-only", base, "HEAD").stdout.splitlines()
        mine = [f for f in diff if fan.fires("paths", patterns, [f]) and fan.under([f], paths)]
        if not mine or not decide(base):
            continue
        latest = git(root, "log", "-1", "--format=%H", f"{base}..HEAD", "--", *mine).stdout.strip()
        if latest and (worst is None or ancestor(root, worst, latest)):
            worst = latest
    if not sidecars:
        return "no-baseline", None
    return ("stale", worst) if worst else ("current", None)


def oldest_first(root, rows, built):
    """Queue order: the app published longest ago first (built = {app: its sidecars}). In name order, apps made stale again by
    each new push refill every wave and the ones at the end of the list are never dispatched."""
    def age(row):
        return min((int(git(root, "rev-list", "--count", b.split()[1]).stdout or 0)
                    for b in built.get(row[0], []) if b and len(b.split()) > 1), default=0)
    return sorted(rows, key=age)


def judged(runs, contains, off):
    """The verdict run (module doc) or None; contains(sha) = that head holds the change, off(id) = publishing was off."""
    for r in sorted(runs, key=lambda r: r["id"], reverse=True):
        if not contains(r["head_sha"]):
            continue
        if r["conclusion"] == "success" and r["event"] != "push":
            return r
        if r["conclusion"] in RED and not (r["event"] == "workflow_dispatch" and off(r["id"])):
            return r
    return None


def verdict(runs, contains, off=lambda run_id: False):
    """What to do about a stale app, from its ship workflow's runs on main."""
    if any(r["status"] != "completed" for r in runs):
        return "busy"
    run = judged(runs, contains, off)
    if run and run["conclusion"] in RED:
        cuts = sum(r["conclusion"] == "timed_out" and contains(r["head_sha"]) for r in runs)
        return "dispatch" if run["conclusion"] == "timed_out" and cuts <= RETRIES else "failed"
    if run and run["event"] == "repository_dispatch":
        return "attempted"
    return "dispatch"


def rerun_due(runs, head):
    """#2307: (due, why) from one verify workflow's runs on main."""
    runs = sorted(runs, key=lambda r: r["id"], reverse=True)
    if any(r["status"] != "completed" for r in runs):
        return False, "a run is already active"
    done = [r for r in runs if r["conclusion"] in RED + ("success",)]
    if not done or done[0]["conclusion"] == "success":
        return False, "last run is not red"
    if done[0]["head_sha"] == head:
        return False, "red on head: a real failure"
    for r in done:
        if r["conclusion"] == "success":
            break
        if r["event"] == "workflow_dispatch":
            return False, "already re-run once since the last green"
    return True, f"red on {done[0]['head_sha'][:9]}, head is {head[:9]}"


def api(*args):
    r = subprocess.run(["gh", "api", *args], capture_output=True)
    return r.stdout.decode(errors="replace") if r.returncode == 0 else None


def runs_of(repo, wf):
    body = api(f"repos/{repo}/actions/workflows/{wf}/runs?branch=main&per_page=30")
    return None if body is None else json.loads(body)["workflow_runs"]


def outcome(conclusion, notes):
    """#2451 (conclusion, cause): a run GitHub cancelled because a job hit its timeout FAILED; a cancel for anything else (a newer
    push superseding it) stays cancelled and is queued again."""
    cut = sorted((n for n in notes if "timed out at" in n or "exceeded the maximum execution time" in n), key=lambda n: "timed out at" not in n)
    return ("timed_out", cut[0]) if conclusion == "cancelled" and cut else (conclusion, "")


def notes_of(repo, run_id):
    body = api(f"repos/{repo}/actions/runs/{run_id}/jobs?per_page=100")
    out = []
    for job in json.loads(body)["jobs"] if body else []:
        if job["conclusion"] == "cancelled":
            notes = api(f"repos/{repo}/check-runs/{job['id']}/annotations")
            out += [f"{job['name']}: {n['message']}" for n in json.loads(notes or "[]")]
    return out


def read_cuts(repo, runs, contains):
    """#2451 a run cut by its timeout is failed for every later pass too, not only for the wave that waited for it."""
    return [dict(r, conclusion=outcome(r["conclusion"], notes_of(repo, r["id"]))[0])
            if r["conclusion"] == "cancelled" and contains(r["head_sha"]) else r for r in runs]


def publishing_off(repo, run_id):
    """Did this dispatch turn publishing off? An unreadable answer is no: the run stays a red verdict."""
    body = api(f"repos/{repo}/actions/runs/{run_id}/jobs?per_page=100")
    for job in json.loads(body)["jobs"] if body else []:
        if job["conclusion"] == "failure":
            notes = api(f"repos/{repo}/check-runs/{job['id']}/annotations")
            if any(n.get("title") == OFF for n in json.loads(notes or "[]")):
                return True
    return False


def report(rows):
    text = "\n".join(rows)
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as fh:
            fh.write("```\n" + text + "\n```\n")


def survey(root, repo):
    """(rows [(app, workflow, event, state, latest)], reads that failed) of every queueable ship."""
    usage = _load("cloud-android-lib-usage")
    cache, rows, built, bad = {}, [], {}, 0
    for app, wf, event, patterns in ships(root):
        names, tag = assets(root, app)
        if tag not in cache:
            raw = api(f"repos/{repo}/releases/tags/{tag}")
            cache[tag] = None if raw is None else {a["name"]: a["id"] for a in json.loads(raw)["assets"]}
        if cache[tag] is None:
            rows.append((app, wf, event, "unread", None))
            bad += 1
            continue
        ids = [cache[tag].get(n + ".source") for n in names]
        sidecars = [api("-H", "Accept: application/octet-stream", f"repos/{repo}/releases/assets/{i}") if i else None for i in ids]
        ident = subprocess.run(["sh", os.path.join(root, fan.IDENTITY), "compute", app], capture_output=True, text=True, cwd=root)
        paths = fan.identity_paths(root, app)
        if ident.returncode or not paths:
            rows.append((app, wf, event, "unread", None))
            bad += 1
            continue
        state, latest = stale(root, app, patterns, sidecars, ident.stdout.strip(), paths,
                              lambda base: usage.decide(root, list(paths), base)[0])
        if state == "stale":
            runs = runs_of(repo, wf)
            if runs is None:
                state, bad = "unread", bad + 1
            else:
                has = lambda sha: ancestor(root, latest, sha)
                state = verdict(read_cuts(repo, runs, has), has, lambda i: publishing_off(repo, i))
        rows.append((app, wf, event, state, latest))
        built[app] = sidecars
    return oldest_first(root, rows, built), bad


def drive(look, ship, size, pause):
    """The wave dispatcher. look() = survey rows; ship(wave) dispatches one wave and returns {app: conclusion} once every run
    of it has finished. The next wave starts only when the previous one is green; a red wave ends the run. An app already
    failed is never queued and does not hold the others. Returns (waves started, [failed apps to raise])."""
    waves, tries, cut = [], {}, {}
    while True:
        rows = look()
        failed = [r[0] for r in rows if r[3] == "failed"]
        if any(r[3] == "busy" for r in rows):
            pause()
            continue
        wave = [r for r in rows if r[3] == "dispatch"][:size]
        if not wave:
            return waves, failed
        for r in wave:
            tries[r[0]] = tries.get(r[0], 0) + 1
        lost = [r[0] for r in wave if tries[r[0]] > 2]
        if lost:
            return waves, failed + lost
        waves.append([r[0] for r in wave])
        red = []
        for app, concl in ship(wave).items():
            cut[app] = cut.get(app, 0) + (concl == "timed_out")
            if concl not in ("success", "cancelled") and not (concl == "timed_out" and cut[app] <= RETRIES):
                red.append(app)
        if red:
            return waves, failed + red


def budget(root):
    return json.load(open(os.path.join(root, BUDGET_DATA)))["budget"]


def hold(root, files):
    """(go, apps): a change set that starts more app ships than the budget starts none of them; the dispatcher queues all."""
    apps = [app for app, _, _, patterns in ships(root) if fan.fires("paths", patterns, files)]
    return len(apps) <= budget(root), apps


def ship_wave(repo, wave, limit=5400, step=60):
    """Dispatch one wave and wait for its runs; {app: conclusion}."""
    last = {r[1]: max([x["id"] for x in runs_of(repo, r[1]) or []], default=0) for r in wave}
    done, waiting = {}, {}
    for app, wf, event, _, _ in wave:
        if api("-X", "POST", f"repos/{repo}/dispatches", "-f", f"event_type={event}") is None:
            done[app] = "not dispatched"
        else:
            waiting[app] = wf
    end = time.time() + limit
    while waiting and time.time() < end:
        time.sleep(step)
        for app, wf in list(waiting.items()):
            new = [x for x in runs_of(repo, wf) or [] if x["id"] > last[wf] and x["event"] == "repository_dispatch"]
            if new and all(x["status"] == "completed" for x in new):
                run = min(new, key=lambda x: x["id"])
                done[app], cause = outcome(run["conclusion"], notes_of(repo, run["id"]) if run["conclusion"] == "cancelled" else [])
                if cause:
                    print(f"::error title=ship wave::{app}: {cause}")
                del waiting[app]
    done.update({app: "no finished run" for app in waiting})
    return done


def raise_once(root, repo, failed, rows):
    """ONE error per failing run, however many passes see it: a commit status on its head marks it raised."""
    queued = sorted(r[0] for r in rows if r[3] in ("dispatch", "busy"))
    fresh, where = [], []
    for app, wf, _, state, latest in rows:
        if app not in failed:
            continue
        has = lambda sha: ancestor(root, latest, sha)
        run = judged(read_cuts(repo, runs_of(repo, wf) or [], has), has, lambda i: publishing_off(repo, i))
        if not run or run["conclusion"] not in RED:
            fresh.append(app)
            continue
        context = f"ship-wave/halt/{run['id']}"
        old = api(f"repos/{repo}/commits/{run['head_sha']}/statuses?per_page=100")
        if old is not None and any(s["context"] == context for s in json.loads(old)):
            continue
        fresh.append(app)
        where.append(run.get("html_url") or str(run["id"]))
        api("-X", "POST", f"repos/{repo}/statuses/{run['head_sha']}", "-f", "state=failure", "-f", f"context={context}",
            "-f", "description=ship failed here")
    if not fresh:
        print(f"::notice::ship still failed: {' '.join(failed)} (already raised); {len(queued)} app(s) queued")
        return 0
    print(f"::error::ship FAILED: {' '.join(fresh)}, {len(queued)} app(s) not started {' '.join(where)}")
    return 1


def reconcile_apps(root, repo, size, dry):
    state = {}

    def look():
        if git(root, "symbolic-ref", "-q", "HEAD").returncode == 0:
            git(root, "pull", "-q", "--ff-only")
        rows, bad = survey(root, repo)
        state.update(rows=rows, bad=state.get("bad", 0) + bad)
        report([f"{r[0]:40} {r[3]:11} {(r[4] or '')[:9]}" for r in rows])
        return rows

    if dry:
        rows = look()
        queue = [r[0] for r in rows if r[3] == "dispatch"]
        report([f"wave {i // size + 1}: {' '.join(queue[i:i + size])}" for i in range(0, len(queue), size)]
               + [f"-- {len(queue)} queued, {size} a wave (dry run) --"])
        return 1 if state["bad"] else 0
    waves, failed = drive(look, lambda wave: ship_wave(repo, wave), size, lambda: time.sleep(60))
    report([f"wave {i + 1}: {' '.join(w)}" for i, w in enumerate(waves)] + [f"-- {len(waves)} wave(s) of at most {size} --"])
    if failed:
        return raise_once(root, repo, failed, state["rows"])
    return 1 if state["bad"] else 0


def reconcile_verify(root, repo, dry):
    head = git(root, "rev-parse", "HEAD").stdout.strip()
    rows, bad = [], 0
    for wf in json.load(open(os.path.join(root, VERIFY_DATA)))["workflows"]:
        runs = runs_of(repo, wf)
        if runs is None:
            rows.append(f"{wf:48} unread")
            bad += 1
            continue
        due, why = rerun_due(runs, head)
        if due and not dry and api("-X", "POST", f"repos/{repo}/actions/workflows/{wf}/dispatches", "-f", "ref=main") is None:
            why, bad = "FAILED to dispatch: " + why, bad + 1
        rows.append(f"{wf:48} {'re-run' if due else 'leave'}: {why}")
    report(rows)
    return 1 if bad else 0


def main(argv):
    if not argv or argv[0] not in ("apps", "verify", "hold"):
        print(__doc__.strip(), file=sys.stderr)
        return 2
    cmd, a = argv[0], argv[1:]
    root = a[a.index("--root") + 1] if "--root" in a else "."
    if cmd == "hold":
        go, apps = hold(os.path.abspath(root), fan.changed(a[a.index("--range") + 1], root))
        print(f"{len(apps)} app ship(s) started by this change; " + ("within budget" if go else "held, the wave dispatcher ships them"))
        out = f"go={'true' if go else 'false'}"
        print(out)
        if os.environ.get("GITHUB_OUTPUT"):
            with open(os.environ["GITHUB_OUTPUT"], "a") as fh:
                fh.write(out + "\n")
        return 0
    cap = int(a[a.index("--max") + 1]) if "--max" in a else budget(os.path.abspath(root))
    repo, dry = os.environ.get("GITHUB_REPOSITORY"), "--dry-run" in a
    if not repo or not os.environ.get("GH_TOKEN"):
        print("::error::GITHUB_REPOSITORY and GH_TOKEN must be set and non-empty", file=sys.stderr)
        return 1
    root = os.path.abspath(root)
    return reconcile_apps(root, repo, cap, dry) if cmd == "apps" else reconcile_verify(root, repo, dry)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
