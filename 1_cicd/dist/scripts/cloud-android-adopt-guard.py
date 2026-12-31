# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-adopt-guard.py ───
#!/usr/bin/env python3
"""Adopt guard: every APK of the fleet carries the adopt capability (Cloud Store "Adopt all": silent install and update, no adb).

The capability is ONE flag, <meta-data android:name="com.diegonmarcos.cloud.feature.ADOPT" android:value="true"/>, declared in
libs:core's manifest, so manifest merge gives it to every APK whose build links libs:core. An APK with no code to link it with
(a payload APK, an upstream fork without the shared libs) declares it in its own manifest instead.

The roster is every row of constellation-fleet.json that is not blocked or retired: the file the c3 API's declared-apks.json is
generated from. Inputs read per row are the merged-manifest inputs: the APK module's gradle file (or upstream patch) and manifest.

RED  A1 libs:core no longer declares the flag
     A2 an APK neither links libs:core nor declares the flag itself
     A3 an APK turns the flag off or removes it at merge time
     A4 an APK links libs:core AND carries its own copy of the flag
     A5 an empty roster (nothing checked)
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
FLAG = "com.diegonmarcos.cloud.feature.ADOPT"
FLEET = "aa_cloud-superapp/data/constellation-fleet.json"
CORE = "ab_cloud-libs-shared/libs/core/src/main/AndroidManifest.xml"
LINK = re.compile(r"""^\+?\s*(?:implementation|api|add\(.*Implementation["'],)[\s(]*project\(\s*["']:libs:core["']\s*\)""", re.M)
# a row whose APK is one module of an app directory, not the app itself
MODULE = {"lib-rootfs-termux": "rootfs-lib", "lib-rootfs-nixdroid": "rootfs-lib"}


def flag_tags(text):
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    return [t for t in re.findall(r"<meta-data\b[^>]*>", text) if '"%s"' % FLAG in t]


def on(tag):
    return 'android:value="true"' in tag and 'tools:node="remove"' not in tag


def inputs(base, patterns):
    for pattern in patterns:
        for f in sorted(base.rglob(pattern)):
            rel = f.relative_to(base).parts
            # build output, test source sets and nested libraries are not this APK's manifest inputs
            if not {"build", "dist", "node_modules", "test", "androidTest", "libs", "rootfs-lib"} & set(rel[:-1]):
                yield f.read_text(errors="replace")


def main():
    bad = []
    core = ROOT / CORE
    if not (core.is_file() and any(on(t) for t in flag_tags(core.read_text()))):
        bad.append("A1 %s does not declare %s=true" % (CORE, FLAG))
    rows = [r for r in json.loads((ROOT / FLEET).read_text())["apps"] if not (r.get("blocked") or r.get("retired"))]
    for r in rows:
        where = r["repo_url"].split("/main/", 1)[-1]
        name = "%s (%s, %s)" % (r["id"], r.get("package"), where)
        base = ROOT / where / MODULE.get(r["id"], "")
        linked = any(LINK.search(t) for t in inputs(base, ("*.gradle", "*.gradle.kts", "*.patch")))
        tags = [t for text in inputs(base, ("AndroidManifest.xml",)) for t in flag_tags(text)]
        if any(not on(t) for t in tags):
            bad.append("A3 %s turns the adopt flag off or removes it" % name)
        elif linked and tags:
            bad.append("A4 %s links libs:core and also declares the flag itself: drop the copy" % name)
        elif not linked and not tags:
            bad.append("A2 %s lacks the adopt capability: it neither links libs:core nor declares %s" % (name, FLAG))
    if not rows:
        bad.append("A5 %s has no rows: nothing was checked" % FLEET)
    for line in bad:
        print("FAIL " + line)
    if not bad:
        print("adopt guard OK: %d fleet APKs carry %s" % (len(rows), FLAG))
    return 1 if bad else 0


sys.exit(main())
