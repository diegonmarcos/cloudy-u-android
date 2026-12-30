# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-cancel-superseded-guard.py ───
#!/usr/bin/env python3
"""
cloud-android-cancel-superseded-guard — a newer commit on main cancels the older commits'
still-waiting or running CHECK runs, and never a Ship or deploy run.

Why (owner order 2026-12-16): ~181 runs waiting on cloudy-u-android starved the account's runner
capacity and blocked fleet deploys in cloudy-t-infra for hours. A check superseded by a newer push
has no value; a Ship (APK build/publish/release) or deploy cancelled midway loses a release.

Checks every .github/workflows/*.yml under ROOT:
  1. a push-triggered (push or workflow_run), non-Ship workflow that is not in
     1_cicd/src/data/cancel-superseded.json `exempt` has a top-level concurrency whose group
     contains github.ref (and no sha / run id, which would make every run its own group) and
     whose cancel-in-progress is true;
  2. a Ship workflow (name or file starting with "ship") never has cancel-in-progress true
     (literal, string, or any expression that mentions a push event);
  3. an `exempt` entry has a reason, names a workflow that exists, is push-triggered, and does
     not itself cancel (an exemption exists to keep a publisher or committer alive);
  4. (#2377) a push-triggered workflow whose dispatch takes a probe patch (input patch_path) keys its
     group on that input under workflow_dispatch, so no push and no other probe cancels a probe.

  5. a Ship workflow that both a push and a dispatch start keys its group on github.event_name.
     Actions keeps one PENDING run per group and cancels it when a newer one queues (cancel-in-progress
     does not govern pending runs), so in a shared group a later push replaces a dispatched Ship.

usage: cloud-android-cancel-superseded-guard.py [ROOT]      EXIT 0 ok, 1 violations, 2 usage
"""
import glob, json, os, sys
import yaml

DATA = "1_cicd/src/data/cancel-superseded.json"
# Named "Ship ..." but publishes nothing itself: every run surveys the whole fleet, so a replaced pending run loses
# nothing, and one shared group is what stops two reconcilers dispatching the same app twice.
ONE_QUEUE = {"reconcile-ships.yml"}


def triggers(d):
    on = d.get(True, d.get("on")) or {}
    if isinstance(on, str):
        return {on}
    if isinstance(on, list):
        return set(on)
    return set(on)


def is_ship(fname, d):
    return str(d.get("name", "")).strip().lower().startswith("ship") or os.path.basename(fname).startswith("ship")


def takes_patch(d):
    on = d.get(True, d.get("on")) or {}
    wd = on.get("workflow_dispatch") if isinstance(on, dict) else None
    return "patch_path" in ((wd or {}).get("inputs") or {})


def cancels_on_push(cip):
    if cip is True:
        return True
    if isinstance(cip, str):
        s = cip.strip().lower()
        return s == "true" or ("push" in s and "!=" not in s)
    return False


def main(argv):
    if len(argv) > 1:
        print(__doc__, file=sys.stderr)
        return 2
    root = argv[0] if argv else "."
    exempt = json.load(open(os.path.join(root, DATA))).get("exempt", {})
    bad, seen = [], set()
    for f in sorted(glob.glob(os.path.join(root, ".github/workflows/*.yml"))):
        base = os.path.basename(f)
        d = yaml.safe_load(open(f)) or {}
        t = triggers(d)
        c = d.get("concurrency")
        cip = c.get("cancel-in-progress") if isinstance(c, dict) else None
        group = str(c.get("group", "")) if isinstance(c, dict) else ""
        if is_ship(f, d):
            if cancels_on_push(cip):
                bad.append(f"{base}: a Ship workflow must never cancel in progress (cancel-in-progress: {cip!r})")
            if base not in ONE_QUEUE and "push" in t and t & {"workflow_dispatch", "repository_dispatch"} and group and "github.event_name" not in group:
                bad.append(f"{base}: a later push run replaces a pending dispatched Ship in group {group!r}: add ${{{{ github.event_name }}}} to it")
            continue
        if not t & {"push", "workflow_run"}:
            continue
        seen.add(base)
        if takes_patch(d) and not ("workflow_dispatch" in group and "inputs.patch_path" in group):
            bad.append(f"{base}: dispatched probes share the push group {group!r}: key the workflow_dispatch group on inputs.patch_path")
        if base in exempt:
            if cancels_on_push(cip):
                bad.append(f"{base}: listed as exempt (it publishes or pushes commits) but has cancel-in-progress: {cip!r}")
            continue
        if not isinstance(c, dict):
            bad.append(f"{base}: push-triggered check has no top-level concurrency (add group: ${{{{ github.workflow }}}}-${{{{ github.ref }}}} and cancel-in-progress: true, or list it in {DATA} with a reason)")
        elif cip is not True:
            bad.append(f"{base}: cancel-in-progress is {cip!r}, must be true so a newer push cancels the older run")
        elif "github.ref" not in group and "github.workflow" not in group:
            bad.append(f"{base}: concurrency group {group!r} does not contain github.ref, so runs never share a group")
        elif any(k in group for k in ("github.sha", "run_id", "run_number")):
            bad.append(f"{base}: concurrency group {group!r} is unique per run, so nothing is ever superseded")
    for n, why in sorted(exempt.items()):
        if not str(why).strip() or len(str(why).strip()) < 20:
            bad.append(f"{n}: exempt entry has no reason")
        if n not in seen:
            bad.append(f"{n}: exempt entry names no push-triggered non-Ship workflow in .github/workflows (stale)")
    for b in bad:
        print("FAIL  " + b, file=sys.stderr)
    print(f"cancel-superseded: {len(seen)} push-triggered non-Ship workflow(s), {len(exempt)} exempt, {len(bad)} violation(s)")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
