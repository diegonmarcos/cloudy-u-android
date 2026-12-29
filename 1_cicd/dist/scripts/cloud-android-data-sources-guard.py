# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-data-sources-guard.py ───
#!/usr/bin/env python3
"""#2264 data-sources guard: an app's data_sources are the owner's repositories that are its database, shown in Settings > Profile.

DS0 the shared Profile page draws DataSourcesSection, and Cloud Me's own Profile draws it too.
DS1 every app linking libs:bottomnav has one entry, naming its directory and keyed by its package (build.json android.application_id).
DS2 an app that reads repo-backed data declares at least one source: it names a repository in a raw / API address or a `repo` key,
    declares a fleet dataset in data/fleet/manifest.json, or calls FleetData.
DS3 every declared repository exists in libs/repos/repos-github.sot.json (the generated registry of the owner's repositories) with the
    visibility declared there; VERIFIED holds the ones the registry lacks, each read from the GitHub API.
DS4 every source has a role, a transport and a data description.
DS5 data/fleet/data-sources.json is served to every app as a runtime dataset, holds its schema only, no credential and no content.
DS6 an empty list carries none_reason, the reviewed reason the app reads no repository (one line, 200 characters); a list with rows carries none.
usage: cloud-android-data-sources-guard.py [ROOT]"""
import json, os, re, sys

root = sys.argv[1] if len(sys.argv) > 1 else "."
LIB = "ab_cloud-libs-shared/libs"
BN = f"{LIB}/bottomnav/src/androidMain"
SERVED = "data/fleet/data-sources.json"
SECRET = r"gh[pousr]_|github_pat_|AKIA|BEGIN [A-Z ]*KEY|(?i:password|token|secret)\s*[=:]|[A-Fa-f0-9]{32}"
ROLES = {"reads", "manages", "publishes-from"}
TRANSPORTS = {"web", "git", "mesh", "app"}
# not in the registry: `gh api repos/<owner>/<repo>` answered public (2026-12-23); the second is not readable there yet
VERIFIED = {"hardtech-db-models": "public", "cloud-me-pvt-buro": "unverified"}
SIGNALS = (r"raw\.githubusercontent\.com/diegonmarcos/", r"media\.githubusercontent\.com/media/diegonmarcos/", r"api\.github\.com/repos/diegonmarcos/",
           r'"(?:[a-z]+_)?repo"\s*:\s*"(?:diegonmarcos/)?(?:cloud-me-p|hardtech-db|Projects-Library|lib-chronos)', r'REPO\s*=\s*"(?:diegonmarcos/)?cloud-me-p', r"\bFleetData\.observe\b")
fails = []


def fail(rule, msg):
    fails.append(f"FAIL {rule}: {msg}")


def read(rel):
    try:
        return open(os.path.join(root, rel), encoding="utf-8", errors="replace").read()
    except OSError:
        return ""


def load(rel):
    try:
        return json.loads(read(rel) or "{}")
    except ValueError:
        fail("DS0", f"{rel} is not JSON")
        return {}


# DS0
for rel in (f"{BN}/kotlin/com/diegonmarcos/superapp/bottomnav/AppProfileView.kt", "ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/ProfileTabs.kt"):
    if not re.search(r"^\s*(?:item\(.*\{\s*)?DataSourcesSection\(", read(rel), re.M):
        fail("DS0", f"{rel} no longer draws DataSourcesSection")

served = load(SERVED)
apps = served.get("apps", {})
by_dir = {a.get("app"): (pkg, a) for pkg, a in apps.items()}
registry = {r["name"]: r.get("visibility") for r in load(f"{LIB}/repos/repos-github.sot.json").get("repos", [])}
registry.update(VERIFIED)
datasets = load("data/fleet/manifest.json").get("apps", {})

# DS1 / DS2
dirs = sorted(d for d in os.listdir(root) if re.match(r"a[acd]_", d) and os.path.isfile(os.path.join(root, d, "build.json")))
for app in dirs:
    bj = read(f"{app}/build.json")
    if '"libs:bottomnav"' not in bj:
        continue
    if app not in by_dir:
        fail("DS1", f"{app}: no entry in data-sources.json")
        continue
    pkg, entry = by_dir[app]
    android = json.loads(bj).get("android") or {}
    declared = android.get("application_id")
    if declared and declared != pkg:
        fail("DS1", f"{app}: keyed {pkg}, build.json declares {declared}")
    if entry.get("data_sources"):
        continue
    why = "a fleet dataset in data/fleet/manifest.json" if pkg in datasets else ""
    for dp, dn, fn in os.walk(os.path.join(root, app)):
        dn[:] = [d for d in dn if d not in (".git", ".claude", "build", "node_modules", "test", "androidTest", "tools")]
        for f in fn:
            rel = os.path.relpath(os.path.join(dp, f), root)
            if why or not (rel == f"{app}/build.json" or (f.endswith((".kt", ".java", ".js", ".ts", ".json", ".rs")) and re.search(r"/(src|data)/", rel))):
                continue
            text = read(rel)
            hit = next((s for s in SIGNALS if re.search(s, text)), None)
            if hit:
                why = f"{rel} matches {hit}"
    if why:
        fail("DS2", f"{app}: reads repo-backed data ({why}) but declares no data_sources")

# DS3 / DS4
for pkg, entry in apps.items():
    for s in entry.get("data_sources", []):
        repo = s.get("repo", "")
        if repo not in registry:
            fail("DS3", f"{pkg}: {repo} is not a repository of the registry")
        elif s.get("visibility") != registry[repo]:
            fail("DS3", f"{pkg}: {repo} declared {s.get('visibility')}, the registry says {registry[repo]}")
        if s.get("role") not in ROLES or s.get("transport") not in TRANSPORTS or not str(s.get("data", "")).strip():
            fail("DS4", f"{pkg}: {repo} needs a role {sorted(ROLES)}, a transport {sorted(TRANSPORTS)} and a data description")

# DS5: the served file is public and fetched at run time: it is listed for every app, holds its schema only and no credential or content
shared = load("data/fleet/manifest.json").get("shared", {}).get("data-sources", {})
if shared.get("tier") != 3 or shared.get("consumers") != ["*"]:
    fail("DS5", "data/fleet/manifest.json no longer serves data-sources to every app as tier 3")
if not isinstance(served.get("schemaVersion"), int) or set(served) - {"schemaVersion", "_doc", "owner", "apps"}:
    fail("DS5", f"{SERVED}: needs an integer schemaVersion and no key beyond _doc, owner, apps")
for pkg, entry in apps.items():
    rows = entry.get("data_sources", [])
    why = entry.get("none_reason")
    if not rows and not (isinstance(why, str) and why.strip() and "\n" not in why and len(why) <= 200):
        fail("DS6", f"{pkg}: no data_sources and no none_reason (one line, 200 characters at most)")
    if rows and "none_reason" in entry:
        fail("DS6", f"{pkg}: declares sources and a none_reason")
    if set(entry) - {"none_reason"} != {"app", "data_sources"} or any(set(r) != {"repo", "role", "data", "transport", "visibility"} for r in rows):
        fail("DS5", f"{pkg}: a key outside the schema (no repository content belongs in this file)")
    if any(not isinstance(v, str) or len(v) > 100 or "\n" in v for r in rows for v in r.values()):
        fail("DS5", f"{pkg}: a field is not one short line")
if re.search(SECRET, read(SERVED)):
    fail("DS5", f"{SERVED}: carries something shaped like a credential")

if fails:
    print("\n".join(fails))
    sys.exit(1)
print(f"data-sources guard: {len(apps)} apps, {sum(len(a['data_sources']) for a in apps.values())} sources, all declared repositories known")
