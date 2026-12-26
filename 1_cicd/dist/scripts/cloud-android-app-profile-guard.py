# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-app-profile-guard.py ───
#!/usr/bin/env python3
"""#2140 app-profile guard: every app's Settings > Profile is the shared in-app credential Profile.

AP0 the shared launcher (libs:bottomnav AccountLaunch.kt) registers its Profile route, its returned lambda opens it, the fleet scaffold draws
    it as a page (#2326) and a launcher no scaffold hosts shows AppProfileDialog; the view shows the
    fields the parity list names and requests no secret value.
AP1 every `onAccount =` in an app's main sources is rememberAccountLauncher(...) or a pass-through of the app's own `onAccount`; an app
    listed in app-profile.json "exempt" is skipped (stale when it already complies). No app opens Cloud Account straight from Profile
    (AccountLaunch.open outside the lib) and none passes an empty handler.
AP3 an app listed in app-profile.json "hosted" (the SuperApp: Setup > Apps > Account) declares the Profile page under its parent page's tabs, routes it
    to its fragment, and that fragment imports and calls the shared AppProfileView embedded and draws no credential Profile of its own.
AP2 every app whose build.json declares libs:bottomnav declares libs:fleet-endpoints and libs:fleet-endpoints-android too (the view's modules).
usage: cloud-android-app-profile-guard.py [ROOT]"""
import json, os, re, sys

root = sys.argv[1] if len(sys.argv) > 1 else "."
data = json.load(open(os.path.join(root, "1_cicd/src/data/app-profile.json")))
exempt = data["exempt"]
fails = []


def fail(rule, msg):
    fails.append(f"FAIL {rule}: {msg}")


def read(rel):
    try:
        return open(os.path.join(root, rel), encoding="utf-8", errors="replace").read()
    except OSError:
        return None


# AP0 ------------------------------------------------------------------------------------------------
launcher = read(data["launcher_file"])
view = read(data["view_file"])
if launcher is None or "AppProfileDialog(" not in launcher or "route.open()" not in launcher or "ProfileRoutes.add(" not in launcher:
    fail("AP0", "rememberAccountLauncher no longer opens the shared Profile route (with its AppProfileDialog fallback) from its returned handler")
elif re.search(r"return\s+remember\([^)]*\)\s*\{\s*\{?\s*(if\s*\(\s*!?AccountLaunch\.open|AccountLaunch\.open)", launcher):
    fail("AP0", "the launcher's returned handler opens Cloud Account directly again")
scaffold = read(data["scaffold_file"]) or ""
if "ProfileRoutes.of(onAccount)" not in scaffold or not re.search(r"^\s*if \(profile != null && profileOpen\) ProfilePageLayer\(profile\)", scaffold, re.M):
    fail("AP0", "the fleet scaffold no longer draws the Profile route as a page")
if view is None:
    fail("AP0", "AppProfileView is gone")
else:
    for field in ('"name" to', '"scope" to', '"audience" to', '"issuer" to', '"created" to', '"expires" to', '"last used" to', '"last synced" to', '"received by" to', '"fingerprint" to', '"state" to'):
        if field not in view:
            fail("AP0", f"AppProfileView lost the field {field.split(chr(34))[1]}")
    if re.search(r"AccountClient\.credential\(|\.value\b", view):
        fail("AP0", "AppProfileView reads a credential value; it may only read metadata")

# AP1 / AP2 ------------------------------------------------------------------------------------------
apps = sorted(d for d in os.listdir(root) if re.match(r"a[acd]_", d) and os.path.isdir(os.path.join(root, d)))
for app in apps:
    users = []
    for dp, dn, fn in os.walk(os.path.join(root, app)):
        dn[:] = [d for d in dn if d not in (".git", "build", "node_modules", "test", "androidTest", "assets")]
        # #2216 an app whose wasm is the app keeps its UI in src/commonMain (compiled into the APK too): that is the app's main code as well
        if not any(ss in dp.replace(os.sep, "/") + "/" for ss in ("/src/main", "/src/androidMain", "/src/commonMain")):
            continue
        for f in fn:
            if not f.endswith(".kt"):
                continue
            t = read(os.path.relpath(os.path.join(dp, f), root)) or ""
            rel = os.path.relpath(os.path.join(dp, f), root)
            for m in re.finditer(r"\bonAccount\s*=\s*([^\n]*)", t):
                v = m.group(1).strip().rstrip(",")
                users.append((rel, v))
            if "AccountLaunch.open(" in t and "AccountLaunch.kt" not in rel:
                fail("AP1", f"{rel}: opens Cloud Account straight from the app; Profile must go through rememberAccountLauncher")
    ok = [u for u in users if re.match(r"(com\.diegonmarcos\.superapp\.bottomnav\.)?rememberAccountLauncher\(", u[1]) or u[1] == "onAccount" or re.match(r"account\b", u[1])]
    bad = [u for u in users if u not in ok]
    if app in exempt:
        if users and not bad:
            fail("AP1", f"{app} is exempt but already routes through the shared launcher: drop the exemption")
    else:
        for rel, v in bad:
            fail("AP1", f"{rel}: onAccount = {v[:60]} is not the shared launcher")
    bj = read(f"{app}/build.json")
    if bj and '"libs:bottomnav"' in bj and app != "aa_cloud-superapp":
        for mod in ("libs:fleet-endpoints", "libs:fleet-endpoints-android"):
            if not re.search(r'"%s"\s*:\s*\{' % re.escape(mod), bj):
                fail("AP2", f"{app}/build.json links libs:bottomnav but does not declare {mod}")

# AP3 ------------------------------------------------------------------------------------------------
for app, h in data.get("hosted", {}).items():
    try:
        pages = {pg["id"]: pg for sec in json.loads(read(h["build_json"]) or "{}")["ui"]["sections"] if sec["id"] == h["section"] for pg in sec["pages"]}
    except (KeyError, ValueError):
        pages = {}
    parent, page = pages.get(h["parent"], {}), pages.get(h["page"])
    if h["page"] not in (parent.get("tabs") or []):
        fail("AP3", f"{app}: {h['parent']} no longer declares the tab {h['page']}")
    if not page or not page.get("hidden"):
        fail("AP3", f"{app}: the page {h['page']} is not declared as a hidden tab page")
    router = read(h["router"]) or ""
    if 'pageId == "%s"' % h["page"] not in router:
        fail("AP3", f"{app}: {h['page']} is not routed")
    frag = read(h["fragment"]) or ""
    if h["import"] not in frag or h["call"] not in frag or h["embedded"] not in frag:
        fail("AP3", f"{app}: the Profile page does not draw the shared AppProfileView embedded")
    if re.search(r"AppProfileContract|AccountClient\.appProfile|CredCard", frag):
        fail("AP3", f"{app}: the Profile page draws a credential Profile of its own beside the shared one")

if fails:
    print("\n".join(fails)); sys.exit(1)
print(f"app-profile guard: {len(apps)} app dirs checked, shared Profile launcher and modules in place")
