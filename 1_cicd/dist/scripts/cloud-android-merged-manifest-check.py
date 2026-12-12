# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-merged-manifest-check.py ───
#!/usr/bin/env python3
"""#2104 the BUILT APK's merged-manifest permissions against the app's Perms page declaration (both sides).

Usage: cloud-android-merged-manifest-check.py [--root DIR] (--apk FILE | --perms-file FILE) [--package PKG]
  --apk         the built APK: its `uses-permission` names come from `aapt2 dump permissions` (ANDROID_HOME build-tools)
  --perms-file  the same names, one per line or in aapt2's `uses-permission: name='...'` form (tests)
Reads data/fleet/app-perms.json (the Perms page declaration of the package), fleet-private-data/perms-catalogue.json and
the reasons asset named by 1_cicd/src/data/perms-guard.json::reasons_asset. Exit 1 when:
  - an APK permission is on no Perms row: not a catalogue row of the app's perms.needs, not a covered family, no reason row;
  - a catalogue id the APK's permissions imply is missing from perms.needs;
  - a perms.needs id backed by a manifest permission that the APK does not ask for (the page would show a row for nothing).
The static twin (guard rule P9, source manifests of the app and its linked libs) runs on every push; this one runs on the
artefact, so a lib or a Gradle manifest placeholder that adds a permission at merge time is caught too.
"""
import glob
import json
import os
import re
import subprocess
import sys

ARGV = sys.argv[1:]


def opt(name, default=None):
    return ARGV[ARGV.index(name) + 1] if name in ARGV else default


ROOT = opt("--root", ".")
FAMILIES = ("android.permission.health.", "android.permission.BIND_")
COVERED = {"android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "android.permission.USE_EXACT_ALARM", "android.permission.SCHEDULE_EXACT_ALARM"}
SERVICE_IDS = {"notification_listener", "accessibility", "device_admin", "vpn"}


def load(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return json.load(f)


def apk_permissions(apk):
    tools = sorted(glob.glob(os.path.join(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "", "build-tools", "*", "aapt2")))
    if not tools:
        raise SystemExit("merged-manifest check: no aapt2 under ANDROID_HOME/build-tools")
    out = subprocess.run([tools[-1], "dump", "permissions", apk], capture_output=True, text=True, check=True).stdout
    pkg = (re.search(r"^package: (\S+)", out, re.M) or [None, None])[1]
    return pkg, set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", out))


def file_permissions(path):
    text = open(path, encoding="utf-8").read()
    names = set(re.findall(r"name='([^']+)'", text)) or {l.strip() for l in text.splitlines() if l.strip() and not l.startswith("#")}
    return None, names


def main():
    pkg, perms = apk_permissions(opt("--apk")) if "--apk" in ARGV else file_permissions(opt("--perms-file"))
    pkg = opt("--package", pkg)
    if not pkg:
        raise SystemExit("merged-manifest check: no package")
    cat = load("fleet-private-data/perms-catalogue.json")
    policy = load("1_cicd/src/data/perms-guard.json")
    reasons = {k: v for k, v in load(policy["reasons_asset"]).items() if not k.startswith("_")}
    entry = load("data/fleet/app-perms.json")["apps"].get(pkg)
    if entry is None:
        print("FAIL %s has no entry in data/fleet/app-perms.json (no Perms page declaration)" % pkg)
        return 1
    needs = set(entry.get("needs", []))
    by_perm = {}
    for e in cat["entries"]:
        if e.get("permission") and e["kind"] != "adb_only":
            by_perm.setdefault(e["permission"], e["id"])
    bad = []
    for p in sorted(perms):
        if p in by_perm:
            if by_perm[p] not in needs:
                bad.append("%s: the APK asks for %s (catalogue id %s) but the Perms page (perms.needs) has no row for it" % (pkg, p, by_perm[p]))
        elif p in COVERED or p.startswith(FAMILIES):
            continue
        elif p not in reasons and not any(k.startswith("*") and p.endswith(k[1:]) for k in reasons):
            bad.append("%s: the APK asks for %s but the Perms page has no row for it (add a reason to %s)" % (pkg, p, policy["reasons_asset"]))
    implied = {"battery_opt": "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"}
    for i in sorted(needs):
        e = next((x for x in cat["entries"] if x["id"] == i), None)
        if not e or i in SERVICE_IDS or e["kind"] == "adb_only" or e.get("check") in ("manual", "standby_bucket"):
            continue
        if i == "health_connect":
            ok = any(p.startswith("android.permission.health.") for p in perms)
        elif i == "exact_alarm":
            ok = bool({"android.permission.SCHEDULE_EXACT_ALARM", "android.permission.USE_EXACT_ALARM"} & perms)
        else:
            want = implied.get(i) or e.get("permission")
            ok = not want or want in perms
        if not ok:
            bad.append("%s: the Perms page lists %s but the APK does not ask for its permission" % (pkg, i))
    for b in bad:
        print("FAIL " + b)
    print("merged-manifest check: %s, %d APK permissions, %d findings" % (pkg, len(perms), len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
