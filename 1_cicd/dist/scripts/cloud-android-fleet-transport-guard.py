# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-fleet-transport-guard.py ───
#!/usr/bin/env python3
"""cloud-android-fleet-transport-guard -- an app that links libs:core runs the fleet transport, or is declared not to.

libs:core uploads logs and crashes to c3-infra-api. Without the fleet transport the public leg carries no bearer and answers 401.
Every app that links libs:core is exactly one of (1_cicd/src/data/fleet-transport.json):
  wired      its main sources start the transport (FleetBoot.start, or FleetEndpointsRuntime.start for the credential owner)
             and build.json::perms.grants holds fleet.endpoints and fleet.bearer
  excluded   third-party fork or runs arbitrary code: a reason, and NEVER the fleet.bearer grant
  pending    first-party, still to be wired (only shrinks: a wired app must leave the list)

USAGE  cloud-android-fleet-transport-guard.py [ROOT]     exit 0 clean, 1 on a violation
"""
import glob, json, os, re, sys

DATA = "1_cicd/src/data/fleet-transport.json"
START = re.compile(r"\b(?:FleetBoot|FleetEndpointsRuntime)\.start\b")
INSTALL = re.compile(r"\bFleetHttpInstall\.install\(")
CORE = re.compile(r"""project\(\s*['"]:libs:core['"]""")
GRANTS = ("fleet.endpoints", "fleet.bearer")


def links_core(app, build):
    if "libs:core" in (build.get("modules") or {}):
        return True
    for g in glob.glob(os.path.join(app, "**", "*.gradle*"), recursive=True):
        if "/build/" not in g and os.path.isfile(g) and CORE.search(open(g, errors="ignore").read()):
            return True
    return False


def calls(app, rx):
    for ext in ("kt", "java"):
        for f in glob.glob(os.path.join(app, "**", "src", "*", "**", "*." + ext), recursive=True):
            sourceset = f.split("/src/", 1)[1].split("/", 1)[0]
            if "/build/" in f or sourceset.lower().endswith("test"):
                continue
            code = re.sub(r"(?m)^\s*(?://[^\n]*$|/\*(?s:.*?)\*/)", "", open(f, errors="ignore").read())
            if rx.search(code):
                return True
    return False


def check(root):
    cfg = json.load(open(os.path.join(root, DATA)))
    excluded, pending, own = cfg["excluded"], cfg["pending"], cfg["own_registration"]
    bad, seen = [], set()
    for path in sorted(glob.glob(os.path.join(root, "a[acd]_*", "build.json"))):
        app = os.path.dirname(path)
        name = os.path.basename(app)
        build = json.load(open(path))
        grants = (build.get("perms") or {}).get("grants") or []
        if name in excluded:
            seen.add(name)
            if "fleet.bearer" in grants:
                bad.append("%s is excluded (%s) and must never be granted fleet.bearer" % (name, excluded[name]))
            if not str(excluded[name]).strip():
                bad.append("%s is excluded with no reason" % name)
            continue
        if not links_core(app, build):
            continue
        seen.add(name)
        started = calls(app, INSTALL if name in own else START)
        wired = started and all(g in grants for g in GRANTS)
        if name in pending:
            if wired:
                bad.append("%s is wired: remove it from pending" % name)
        elif not started:
            bad.append("%s links libs:core and never starts the fleet transport" % name)
        elif not wired:
            bad.append("%s starts the fleet transport without the grants %s" % (name, ", ".join(g for g in GRANTS if g not in grants)))
    for name in list(excluded) + list(pending) + list(own):
        if not os.path.isfile(os.path.join(root, name, "build.json")):
            bad.append("%s is declared in %s and is no app" % (name, DATA))
    return bad, len(seen)


if __name__ == "__main__":
    problems, n = check(os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else "."))
    for p in problems:
        print("FAIL   " + p)
    print("fleet transport: %d app(s), %d problem(s)" % (n, len(problems)))
    sys.exit(1 if problems else 0)
