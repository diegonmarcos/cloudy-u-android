# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-ship-reconcile.py ───
#!/usr/bin/env python3
"""
cloud-android-ship-reconcile -- #2304: after a shared-lib fan-out, ship only the apps whose published APK misses a change;
#2307: re-run a red verify workflow once on a newer head.

STALE, per app, mirrors the publish gate so a dispatch never meets a gate that skips: the release's <asset>.source sidecar
names the identity (line 1) and the commit (line 2) the bytes were built from. An app is stale when the identity at HEAD
differs, a file changed since that commit is BOTH watched by its ship workflow and hashed by the gate, and the lib usage
decision (#2181) does not say skip. A stale app is dispatched unless a run is already active (busy), a run containing the
change failed (failed: a re-run of the same source fails again) or already succeeded (attempted).

VERIFY: for each workflow of 1_cicd/src/data/verify-rerun.json whose newest finished run on main is red on a commit that is
no longer HEAD, one workflow_dispatch, unless the current red streak already holds one.

USAGE
  cloud-android-ship-reconcile.py apps   [--root DIR] [--max N] [--dry-run]
  cloud-android-ship-reconcile.py verify [--root DIR] [--dry-run]
EXIT 0 ok, 1 a dispatch or a read failed, 2 usage. Needs GH_TOKEN and GITHUB_REPOSITORY.
"""
import glob, importlib.util, json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.dont_write_bytecode = True
import cloud_android_ci_fanout as fan  # noqa: E402

VERIFY_DATA = "1_cicd/src/data/verify-rerun.json"
RED = ("failure", "timed_out", "startup_failure")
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


def verdict(runs, contains):
    """What to do about a stale app, from its ship workflow's runs on main; contains(sha) = that head holds the change."""
    if any(r["status"] != "completed" for r in runs):
        return "busy"
    covering = [r for r in runs if contains(r["head_sha"])]
    if any(r["conclusion"] in RED for r in covering):
        return "failed"
    if any(r["conclusion"] == "success" and r["event"] != "workflow_dispatch" for r in covering):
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


def report(rows):
    text = "\n".join(rows)
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as fh:
            fh.write("```\n" + text + "\n```\n")


def reconcile_apps(root, repo, cap, dry):
    usage = _load("cloud-android-lib-usage")
    cache, rows, sent, bad = {}, [], 0, 0
    for app, wf, event, patterns in ships(root):
        names, tag = assets(root, app)
        if tag not in cache:
            raw = api(f"repos/{repo}/releases/tags/{tag}")
            cache[tag] = None if raw is None else {a["name"]: a["id"] for a in json.loads(raw)["assets"]}
        if cache[tag] is None:
            rows.append(f"{app:40} unread   release {tag}")
            bad += 1
            continue
        ids = [cache[tag].get(n + ".source") for n in names]
        sidecars = [api("-H", "Accept: application/octet-stream", f"repos/{repo}/releases/assets/{i}") if i else None for i in ids]
        ident = subprocess.run(["sh", os.path.join(root, fan.IDENTITY), "compute", app], capture_output=True, text=True, cwd=root)
        paths = fan.identity_paths(root, app)
        if ident.returncode or not paths:
            rows.append(f"{app:40} unread   identity: {ident.stderr.strip()[-120:]}")
            bad += 1
            continue
        state, latest = stale(root, app, patterns, sidecars, ident.stdout.strip(), paths,
                              lambda base: usage.decide(root, list(paths), base)[0])
        if state == "stale":
            runs = runs_of(repo, wf)
            if runs is None:
                state, bad = "unread", bad + 1
            else:
                state = verdict(runs, lambda sha: ancestor(root, latest, sha))
        if state == "dispatch":
            if sent >= cap:
                state = "deferred"
            else:
                sent += 1
                if not dry and api("-X", "POST", f"repos/{repo}/dispatches", "-f", f"event_type={event}") is None:
                    state, bad = "FAILED-dispatch", bad + 1
        rows.append(f"{app:40} {state:9} {(latest or '')[:9]}")
    report(rows + [f"-- {sent} dispatched{' (dry run)' if dry else ''} of {len(rows)} ship(s), cap {cap} --"])
    return 1 if bad else 0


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
    if not argv or argv[0] not in ("apps", "verify"):
        print(__doc__.strip(), file=sys.stderr)
        return 2
    cmd, a = argv[0], argv[1:]
    root = a[a.index("--root") + 1] if "--root" in a else "."
    cap = int(a[a.index("--max") + 1]) if "--max" in a else 6
    repo, dry = os.environ.get("GITHUB_REPOSITORY"), "--dry-run" in a
    if not repo or not os.environ.get("GH_TOKEN"):
        print("::error::GITHUB_REPOSITORY and GH_TOKEN must be set and non-empty", file=sys.stderr)
        return 1
    root = os.path.abspath(root)
    return reconcile_apps(root, repo, cap, dry) if cmd == "apps" else reconcile_verify(root, repo, dry)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
