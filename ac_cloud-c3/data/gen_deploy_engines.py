#!/usr/bin/env python3
"""#2464 Derive data/deploy_engines.json (Stores > Deploys > Actions and the run watcher) from the declarations; nothing here is typed.

Engines: every workflow data/ci_taxonomy.json files under PIPELINE/Ship, Deploy or Build, every reconcile / render / regen workflow, the
Dagu jobs that sync, deploy, stop or notify, the waker and configs-sync containers, and every app that declares libs:updater (its update
notifier). Trigger and schedule are read from the workflow or DAG file.

  python3 data/gen_deploy_engines.py --repo cloudy-u-android=<dir> --repo cloudy-t-infra=<dir> --repo cloudy-u-containers=<dir> ...
"""
import argparse, glob, json, os, re

import yaml

HERE = os.path.dirname(os.path.abspath(__file__))
APPS = os.path.join(HERE, "..", "..")
WEB_REPOS = ("cloudy-u-android", "cloud-me-pub-stack", "cloudy-h-webapps-mob", "cloudy-h-webapps-desk")
BOT = re.compile(r"reconcile|render|regen|configs-sync|bump-pages")
DAGU = re.compile(r"idle|deploy|sync|notif")


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def triggers(path):
    """(trigger words, cron list) of one workflow file; ("", []) when it cannot be read."""
    if not os.path.exists(path):
        return "", []
    with open(path, encoding="utf-8") as f:
        doc = yaml.safe_load(f)
    on = doc.get("on", doc.get(True)) or {}
    if isinstance(on, str):
        on = {on: None}
    if isinstance(on, list):
        on = {k: None for k in on}
    words = {"push": "push", "schedule": "schedule", "workflow_dispatch": "manual", "workflow_run": "after a run", "repository_dispatch": "dispatch"}
    crons = [s["cron"] for s in (on.get("schedule") or []) if isinstance(s, dict) and "cron" in s]
    return " \u00b7 ".join(words.get(k, k) for k in on), crons


PUBLISH = ("create_release", "push_oras", "publish", "push")


def dispatch_inputs(path):
    """None when the workflow cannot be run by hand (no workflow_dispatch, or a required input without a default); else its publish
    inputs, every one "true": a Run now never dispatches with publishing off."""
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as f:
        doc = yaml.safe_load(f)
    on = doc.get("on", doc.get(True))
    if not (isinstance(on, (dict, list, str)) and "workflow_dispatch" in on):
        return None
    inputs = ((on["workflow_dispatch"] or {}).get("inputs") or {}) if isinstance(on, dict) else {}
    if any(v.get("required") and v.get("default") in (None, "") for v in inputs.values()):
        return None
    return {k: "true" for k in PUBLISH if k in inputs}


def engine_type(name, category):
    if re.search(r"notif|updater", name):
        return "alerts"
    if re.search(r"reconcile|configs-sync|waker|idle", name):
        return "applies"
    return "deploys"


def workflow_engines(taxonomy, checkouts):
    out = []
    for repo, files in sorted(taxonomy["workflows"].items()):
        for file, category in sorted(files.items()):
            stage = category.split("/", 1)[1]
            ship = category in ("PIPELINE/Ship", "PIPELINE/Deploy", "PIPELINE/Build")
            if not ship and not (category.split("/")[0] in ("PIPELINE", "DATA") and BOT.search(file)):
                continue
            words, crons = triggers(os.path.join(checkouts.get(repo, "/nonexistent"), ".github", "workflows", file))
            build = stage == "Build" or (stage == "Ship" and repo in WEB_REPOS)
            group = ("Reconcile" if "reconcile" in file else "Render and regen bots" if BOT.search(file)
                     else "Build workflows \u00b7 " + repo if stage == "Build" else "Ship workflows \u00b7 " + repo)
            out.append({"name": file[:-4], "repo": repo, "file": file, "group": group, "type": engine_type(file, category),
                        "kind": "web" if repo in WEB_REPOS else "vm", "build": build, "deploy": stage != "Build",
                        "trigger": words, "cron": crons, "hosts": "Releases \u00b7 GitHub Pages" if repo in WEB_REPOS else "VMs",
                        "changes": category, "source": "%s/.github/workflows/%s" % (repo, file)})
            run = dispatch_inputs(os.path.join(checkouts.get(repo, "/nonexistent"), ".github", "workflows", file))
            # an Android Ship with no publish input cannot be told to publish: no Run now for it
            if run is not None and not (repo == "cloudy-u-android" and file.startswith("ship") and not run):
                out[-1].update(dispatch=True, inputs=run)
    return out


def dagu_engines(taxonomy, checkouts):
    out = []
    root = checkouts.get("cloudy-u-containers", "/nonexistent")
    for file, meta in sorted(taxonomy.get("dagu", {}).items()):
        if not DAGU.search(file):
            continue
        path = os.path.join(root, "infra-obs_dagu", "src", "dags", file)
        dag = {}
        if os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                dag = yaml.safe_load(f) or {}
        sched = dag.get("schedule")
        crons = [s for s in (sched if isinstance(sched, list) else [sched]) if isinstance(s, str)]
        name = file[:-5]
        kind = engine_type(name, "")
        group = "Update notifiers" if kind == "alerts" else "Waker and stopper" if "idle" in name else "Dagu jobs"
        out.append({"name": name, "repo": "cloudy-u-containers", "file": "dagu:" + name, "group": group, "type": kind, "kind": "vm",
                    "build": False, "deploy": True, "trigger": "schedule" if crons else "manual", "cron": crons, "hosts": "VMs",
                    "changes": str(dag.get("description", "")).split("\n")[0][:120], "source": "cloudy-u-containers/infra-obs_dagu/src/dags/" + file})
    return out


def service_engines(checkouts):
    """The waker and configs-sync services of the containers repository, read from their own build.json."""
    out = []
    root = checkouts.get("cloudy-u-containers", "/nonexistent")
    for f in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        folder = os.path.basename(os.path.dirname(f))
        if not re.search(r"waker|configs-sync", folder):
            continue
        b = load(f)
        waker = "waker" in folder
        out.append({"name": b.get("name") or folder, "repo": "cloudy-u-containers", "file": "service:" + folder,
                    "group": "Waker and stopper" if waker else "Reconcile", "type": "applies", "kind": "vm", "build": False, "deploy": True,
                    "trigger": "request" if waker else "declaration change", "cron": [], "hosts": (b.get("deploy") or {}).get("host", ""),
                    "changes": str(b.get("description", ""))[:120], "source": "cloudy-u-containers/" + folder + "/build.json"})
    return out


def notifier_engines(apps):
    return [{"name": (b.get("name") or folder) + " update notice", "repo": "cloudy-u-android", "file": "app:" + folder, "group": "Update notifiers",
             "type": "alerts", "kind": "web", "build": False, "deploy": False, "trigger": "new release", "cron": [], "hosts": "phones",
             "changes": "nothing: offers the update", "source": "cloudy-u-android/%s/build.json" % folder}
            for folder, b in sorted(apps.items()) if '"libs:updater"' in json.dumps(b)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", action="append", default=[], help="name=checkout")
    ap.add_argument("--out", default=os.path.join(HERE, "deploy_engines.json"))
    a = ap.parse_args()
    checkouts = dict(r.split("=", 1) for r in a.repo)
    tax = load(os.path.join(HERE, "ci_taxonomy.json"))
    apps = {os.path.basename(os.path.dirname(f)): load(f) for f in glob.glob(os.path.join(APPS, "a*_*", "build.json"))}
    doc = {"_warning": "DO NOT EDIT - generated by data/gen_deploy_engines.py",
           "engines": workflow_engines(tax, checkouts) + dagu_engines(tax, checkouts) + service_engines(checkouts) + notifier_engines(apps)}
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print("engines: %d" % len(doc["engines"]))


if __name__ == "__main__":
    main()
