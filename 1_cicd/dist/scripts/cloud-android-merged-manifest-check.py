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
import struct
import subprocess
import sys
import zipfile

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


# binary AndroidManifest.xml reader (string pool + start-element chunks): the built APK is read without aapt2 when the runner has none
def axml_read(data):
    # binary AndroidManifest: string pool + xml nodes
    off=8; strings=[]; out=[]; pkg=None
    while off<len(data):
        t,hs,sz=struct.unpack_from('<HHI',data,off)
        if t==0x0001:
            n,ns,flags,sstart,_=struct.unpack_from('<IIIII',data,off+8)
            offs=struct.unpack_from('<%dI'%n,data,off+28)
            base=off+sstart
            for o in offs:
                p=base+o
                if flags&0x100:
                    l=data[p]; 
                    if l&0x80: p+=1; l=((l&0x7f)<<8)|data[p]
                    p+=1; 
                    l2=data[p]
                    if l2&0x80: p+=1; l2=((l2&0x7f)<<8)|data[p]
                    p+=1; strings.append(data[p:p+l2].decode('utf8','replace'))
                else:
                    l=struct.unpack_from('<H',data,p)[0]; p+=2
                    if l&0x8000: l=((l&0x7fff)<<16)|struct.unpack_from('<H',data,p)[0]; p+=2
                    strings.append(data[p:p+2*l].decode('utf16','replace'))
        elif t==0x0102:
            ln,cm,ns,name,astart,asize,ac=struct.unpack_from('<IIIIHHH',data,off+8)
            tag=strings[name] if name<len(strings) else ''
            if tag=='manifest':
                ap=off+16+astart
                for i in range(ac):
                    ans,an,raw,vs,res,dt,dd=struct.unpack_from('<IIIHBBI',data,ap+i*20)
                    if strings[an]=='package' and raw!=0xffffffff: pkg=strings[raw]
            if tag in('uses-permission','uses-permission-sdk-23'):
                a=off+8+20+0
                ap=off+16+astart
                for i in range(ac):
                    ans,an,raw,vs,res,dt,dd=struct.unpack_from('<IIIHBBI',data,ap+i*20)
                    if strings[an]=='name': out.append(strings[raw] if raw!=0xffffffff and raw<len(strings) else strings[dd])
        off+=sz
    return pkg, out


def apk_permissions(apk):
    tools = sorted(glob.glob(os.path.join(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "", "build-tools", "*", "aapt2")))
    if not tools:
        pkg, ps = axml_read(zipfile.ZipFile(apk).read("AndroidManifest.xml"))
        return pkg, set(ps)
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
    if entry is None and pkg in policy.get("apk_check_exempt", {}):
        print("skip %s: %s" % (pkg, policy["apk_check_exempt"][pkg]))
        return 0
    if entry is None:
        print("FAIL %s has no entry in data/fleet/app-perms.json (no Perms page declaration)" % pkg)
        return 1
    needs = set(entry.get("needs", []))
    # perms.apk_variance {id or permission: why}: where the built APK and the repo's own manifests legitimately differ (a flavor,
    # a fork tree materialised at build time); the guard (P9) demands a reason for each, this check skips them both ways
    variance = set(entry.get("apk_variance", {}))
    by_perm = {}
    adb_only = set()
    for e in cat["entries"]:
        if e.get("permission"):
            if e["kind"] == "adb_only":
                adb_only.add(e["permission"])
            else:
                by_perm.setdefault(e["permission"], e["id"])
    bad = []
    for p in sorted(perms):
        if p in adb_only or p in variance:
            continue
        if p in by_perm:
            if by_perm[p] not in needs and by_perm[p] not in variance:
                bad.append("%s: the APK asks for %s (catalogue id %s) but the Perms page (perms.needs) has no row for it" % (pkg, p, by_perm[p]))
        elif p in COVERED or p.startswith(FAMILIES):
            continue
        elif p not in reasons and not any(k.startswith("*") and p.endswith(k[1:]) for k in reasons):
            bad.append("%s: the APK asks for %s but the Perms page has no row for it (add a reason to %s)" % (pkg, p, policy["reasons_asset"]))
    implied = {"battery_opt": "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"}
    for i in sorted(needs - variance):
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
    warn = pkg in policy.get("apk_check_warn_only", {}) and not pkg.startswith("_")
    for b in bad:
        print(("::warning::" if warn else "FAIL ") + b)
    print("merged-manifest check: %s, %d APK permissions, %d findings%s" % (pkg, len(perms), len(bad), " (warn-only: " + policy["apk_check_warn_only"][pkg][:60] + "...)" if warn else ""))
    return 1 if bad and not warn else 0


if __name__ == "__main__":
    sys.exit(main())
