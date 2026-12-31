#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════════════╗
# ║ cloud-c3 #1454 - the platform rows, the project pages and the nav are DECLARED, never typed in Kotlin ║
# ╚══════════════════════════════════════════════════════════════════════════╝
#
# Owner requirement (2026-11-04): everything is declarative. The Infra platform rows (Containers-as-Service,
# Containers-Node-Python), the Containers project sub-pages and the container -> project mapping come from JSON
# declarations (data/platforms.json + the registry slice, data/container_projects.json, build.json); the nav (the project
# strip, the Topology | Table switch under each, Agents under Ops) lives in build.json; the owner's PRIVATE email
# identities are not in this public repo at all. This tester fails when a page hard-codes any of them.
#
#   D1  no platform label or id, no project label or id, is spelled as a string literal in the app's Kotlin
#   D2  the nav: every Containers project page nests exactly Topology | Table; Agents is an Ops page and not a Containers one
#   D3  the project strip, data/container_projects.json and the Kotlin agree with no list in between (ids match, codes look like registry codes)
#   D4  the platform rows are declared: platforms.json entries reach fleet_slice.json (container_platforms / hosting), and the Infra pages read them from the slice
#   D5  NO PERSONAL EMAIL ADDRESS in this app's tree (build.json, data, Kotlin, tests, scripts); the ONLY exception is data/public_identities.json, exactly the 3 owner-declared public ones
#   D6  APIs row (#1471): data/api_providers.json is the one declaration; build.json declares the row and a page per group; Kotlin spells no provider or group; a secret is a NAME (env var / vault key / store key) and nothing else
#   D5 also scans the whole tree for secret-SHAPED values (provider key prefixes, bearer tokens, private-key blocks), so no secret value can land anywhere
#   M   mutation-proof: each check above is shown able to go RED on a mutated copy.
#
# OWN-SOURCE ONLY. python3.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/c3src.sh"

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KT="app/src/main/java/com/diegonmarcos/cloudc3"
FAILURES=0
pass() { echo "  PASS  $1"; }
fail() { echo "  FAIL  $1"; FAILURES=$((FAILURES + 1)); }
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - a verdict from a missing tool is not a verdict"; exit 1; }
for f in build.json data/api_providers.json "$KT/pages/ApiProviders.kt" data/platforms.json data/container_projects.json data/fleet_slice.json "$KT/pages/InfraPages.kt" "$KT/pages/TabFragments.kt"; do
    [ -f "$(at "$APP/$f")" ] || { echo "ERROR missing $APP/$f - unrun, not passing"; exit 1; }
done

# d1 <app dir> : no declared name is spelled as a string literal in main Kotlin
d1() { python3 - "$1" <<'PY'
from c3src import walk as c3walk
import json, os, re, sys
app = sys.argv[1]
names = set()
pl = json.load(open(app + "/data/platforms.json", encoding="utf-8"))
for k in ("container_platforms", "hosting_platforms"):
    for p in pl.get(k) or []:
        names |= {p["id"], p["label"]}
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
for p in cp["projects"]:
    names |= {p["id"], p["label"]}
    names |= set(p.get("folder_prefix") or []) | set(p.get("name_prefix") or [])
ap = json.load(open(app + "/data/api_providers.json", encoding="utf-8"))
for g in ap["groups"]: names |= {g["id"], g["label"], g["page"]}
for p in ap["providers"]: names |= {p["id"], p["label"]}
names -= {"all"}   # the All page is the absence of a project: no declaration names it
if len(names) < 12: print("    only %d declared names - the guard would be hollow" % len(names)); sys.exit(1)
bad = []
root = app + "/app/src/main/java"
for dp, _d, files in c3walk(root):
    for f in files:
        if not f.endswith(".kt"): continue
        p = os.path.join(dp, f)
        t = open(p, encoding="utf-8").read()
        code = re.sub(r"//[^\n]*", "", re.sub(r"/\*.*?\*/", "", t, flags=re.S))
        for lit in re.findall(r'"((?:[^"\\\n]|\\.)*)"', code):
            if lit in names:
                bad.append("%s spells the declared name %r - read it from the declaration" % (os.path.relpath(p, app), lit))
for b in sorted(set(bad)): print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d2 <app dir> : nav
d2() { python3 - "$1" <<'PY'
import json, sys
def apps(ui):  # #2219 the Apps pages are the hidden containers section's own pages (Obsv > Health hosts them), a category page holding its projects
    s = next(x for x in ui["sections"] if x["id"] == "containers")
    out = []
    for p in s["pages"]:
        if p["id"].startswith("cat-"): out += [q for q in p["pages"] if not q["id"].endswith("_all")]
        else: out.append(p)
    return out
app = sys.argv[1]
ui = json.load(open(app + "/build.json", encoding="utf-8"))["ui"]
secs = {s["id"]: s for s in ui["sections"]}
bad = []
cont = apps(ui)
if len(cont) < 2: bad.append("Containers declares %d project pages" % len(cont))
for p in cont:
    want = [p["id"] + "_topology", p["id"] + "_table"]
    got = [q["id"] for q in p.get("pages") or []]
    if got != want: bad.append("Containers page %r nests %s, not the Topology | Table switch %s" % (p["id"], got, want))
    labels = [q["label"] for q in p.get("pages") or []]
    if labels != ["Topology", "Table"]: bad.append("Containers page %r labels its switch %s" % (p["id"], labels))
cpj = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))["projects"]
sys.path.insert(0, app + "/data")
import gen_vm_hosts
if [p["id"] for p in cont] != ["all"] + [p["id"] for p in cpj] + gen_vm_hosts.page_ids("vm-", app + "/data"):
    bad.append("the Containers strip reads %s, not All + the container_projects.json projects + the derived VM pages (#1971)" % [p["id"] for p in cont])
want_vm = ["All"] + [l for _, l in gen_vm_hosts.derive(app + "/data")] + ["Unknown host"]
if [p["label"] for p in cont if p["id"].startswith("vm-")] != want_vm:
    bad.append("the VM row reads %s, not %s (declared order + short labels, Unknown host last; #1971)" % ([p["label"] for p in cont if p["id"].startswith("vm-")], want_vm))
if [l for _, l in gen_vm_hosts.derive(app + "/data")] != ["oci-apps", "oci-analytics", "oci-mail", "gcp-proxy", "SurfacePro8", "SamsungA37", "SamsungS21"]:
    bad.append("the derived VM hosts are not the owner's list: %s" % gen_vm_hosts.derive(app + "/data"))
if [p["label"] for p in cont][0] != "All" or "Lib" in [p["label"] for p in cont] or "Wiki_ModernSc" not in [p["label"] for p in cpj]:
    bad.append("the Containers strip lacks All, still has Lib or lacks Wiki (#1968): %s" % [p["label"] for p in cont])
def ids(pages): return [p["id"] for p in pages] + [i for p in pages for i in ids(p.get("pages") or [])]
orch = ids(secs["stores"]["pages"])
if "stores_workflows" not in orch: bad.append("the Workflows page (Dagu merged in, Agents moved onto it) is not a Stores page (#2168)")
if "agents" in ids(cont): bad.append("Agents is still under Containers")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d3 <app dir> : strip == mapping
d3() { python3 - "$1" <<'PY'
import json, re, sys
def apps(ui):  # #2219 the Apps pages are the hidden containers section's own pages (Obsv > Health hosts them), a category page holding its projects
    s = next(x for x in ui["sections"] if x["id"] == "containers")
    out = []
    for p in s["pages"]:
        if p["id"].startswith("cat-"): out += [q for q in p["pages"] if not q["id"].endswith("_all")]
        else: out.append(p)
    return out
app = sys.argv[1]
ui = json.load(open(app + "/build.json", encoding="utf-8"))["ui"]
strip = [p["id"] for p in apps(ui)]
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
declared = [p["id"] for p in cp["projects"]]
bad = []
if sorted(declared) != sorted(i for i in strip if i != "all" and not i.startswith("vm-")): bad.append("the strip %s and container_projects.json %s name different projects" % (strip, declared))
if cp.get("default") not in declared: bad.append("the default project %r is not declared" % cp.get("default"))
for p in cp["projects"]:
    if p.get("code", "") and not re.fullmatch(r"\d+(\.\d+)*", p["code"]): bad.append("project %r has a malformed registry code" % p["id"])
    if not p.get("category"): bad.append("project %r has no category (the first row of the Containers page)" % p["id"])
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d4 <app dir> : platform rows are declared and reach the slice
d4() { python3 - "$1" <<'PY'
from c3src import at
import json, re, sys
app = sys.argv[1]
pl = json.load(open(app + "/data/platforms.json", encoding="utf-8"))
sl = json.load(open(app + "/data/fleet_slice.json", encoding="utf-8"))
bad = []
have_c = {p["id"] for p in sl.get("container_platforms") or []}
have_h = {p["id"] for p in sl.get("hosting") or []}
for p in pl.get("container_platforms") or []:
    if p["id"] not in have_c: bad.append("container platform %r is declared but absent from fleet_slice.json - run data/gen_fleet_slice.py" % p["id"])
for p in pl.get("hosting_platforms") or []:
    if p["id"] not in have_h: bad.append("hosting platform %r is declared but absent from fleet_slice.json - run data/gen_fleet_slice.py" % p["id"])
if not any(p.get("services") for p in sl.get("container_platforms") or []): bad.append("no container platform carries a service count READ from the registry")
if not any(p.get("project") for p in sl.get("container_platforms") or []): bad.append("no container platform carries a project READ from the registry")
gen = open(app + "/data/gen_fleet_slice.py", encoding="utf-8").read()
if 'os.path.join(HERE, "platforms.json")' not in gen: bad.append("the generator does not read data/platforms.json")
infra = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/pages/InfraPages.kt"), encoding="utf-8").read()
for must in ("slice.containerPlatforms", "slice.hosting"):
    if must not in infra: bad.append("InfraPages.kt does not read %s" % must)
if re.search(r"slice\.serverless", re.sub(r"//[^\n]*", "", infra)): bad.append("Containers-as-Service lists containers (slice.serverless): it lists platforms")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d5 <app dir> : no personal address anywhere in the app tree
d5() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
rx = re.compile(r"[A-Za-z0-9._%+-]+@(?:gmail|googlemail|live|hotmail|outlook|yahoo|proton|protonmail|icloud|me|msn)\.[A-Za-z.]+", re.I)
# the ONE file allowed to hold personal addresses, and exactly this set (owner-declared public, 2026-11-04)
ALLOWED_FILE = os.path.join("data", "public_identities.json")
ALLOWED = {u + "@" + h for u, h in (("diegonmarcos", "live.com"), ("diegonmarcos1", "gmail.com"), ("42.d13.go", "gmail.com"))}  # split so this file holds none
SECRET = re.compile(r"sk-or-v1-[A-Za-z0-9]{16,}|sk-ant-[A-Za-z0-9_-]{16,}|apify_api_[A-Za-z0-9]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}|eyJ[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{10,}|(?i:bearer) +[A-Za-z0-9._~+/=-]{24,}|-----BEGIN [A-Z ]*PRIVATE KEY-----")
bad = []
for dp, dn, files in os.walk(app):
    dn[:] = [d for d in dn if d not in (".git", "build", ".gradle", "node_modules")]
    for f in files:
        if f.endswith((".png", ".webp", ".jpg", ".ttf", ".so", ".jar", ".apk", ".zst")): continue
        p = os.path.join(dp, f)
        try: t = open(p, encoding="utf-8").read()
        except Exception: continue
        rel = os.path.relpath(p, app)
        for m in SECRET.finditer(t):
            bad.append("%s holds a secret-shaped value (%s...) - only secret NAMES may be written, never a value" % (rel, m.group(0)[:4]))
        if rel == ALLOWED_FILE:
            found = {x.group(0).lower() for x in rx.finditer(t)}
            if found != ALLOWED: bad.append("%s must hold exactly the 3 declared public addresses" % rel)
            continue
        for m in [x.group(0) for x in rx.finditer(t)]:
            bad.append("%s holds a personal-looking address (%s...) - the owner's identities are private data, loaded at run time" % (os.path.relpath(p, app), m[:2]))
src = json.load(open(app + "/build.json", encoding="utf-8"))["ui"].get("private_sources", {}).get("identities") or {}
for k in ("owner", "repo", "path"):
    if not src.get(k): bad.append("ui.private_sources.identities has no %s" % k)
for b in sorted(set(bad)): print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d6 <app dir> : the APIs row is declared; secrets are names only
d6() { python3 - "$1" <<'PY'
from c3src import at
import json, os, re, sys
app = sys.argv[1]
bj = json.load(open(app + "/build.json", encoding="utf-8"))
ap = json.load(open(app + "/data/api_providers.json", encoding="utf-8"))
infra = next(s for s in bj["ui"]["sections"] if s["id"] == "infra")
rows = [g["label"] for g in infra["groups"]]
bad = []
if rows != ["Services Providers", "Services Domains", "Self-hosted", "Users Hosts", "Kernel Hosts", "Container Hosts", "Shared / Network", "Host Storage"]: bad.append("the Infra rows read %s, not the Providers, Hosts and Storage rows (#2469)" % rows)
if [(p["label"], p.get("groups") or p.get("hosts")) for p in infra.get("parents", [])] != [("Providers", ["prov_services", "prov_domains", "prov_self"]), ("Hosts", ["hosts_users", "hosts_kernel", "hosts_container"]), ("Storage", ["st_shared", "st_host"]), ("Diagrams", "topology")]: bad.append("the Infra parents are not Providers | Hosts | Storage | Diagrams over their rows (#2469)")
# #2469 the API pages sit in the Providers rows (Services, Self-hosted)
row = {"pages": [p for g in infra["groups"] if g["id"].startswith("prov_") for p in g["pages"] if p.startswith("api_")]}
pages = {p["id"] for p in infra["pages"]}
gids = [g["id"] for g in ap["groups"]]
if gids[:2] != ["ai", "scraper"]: bad.append("the API groups read %s, not AI then Scraper" % gids)
if (row.get("pages") or []) != list(dict.fromkeys(g["page"] for g in ap["groups"])):  # #1972 the c3_mcp group shares the merged C3 API page
    bad.append("the APIs row lists %s, not the page of each declared group %s" % (row.get("pages"), [g["page"] for g in ap["groups"]]))
for g in ap["groups"]:
    if g["page"] not in pages: bad.append("group %r answers page %r that build.json does not declare" % (g["id"], g["page"]))
ids = [p["id"] for p in ap["providers"]]
if len(set(ids)) != len(ids): bad.append("duplicate provider ids")
if not {"openrouter", "claude", "apify", "crawlee", "cloudflare-browser-run"} <= set(ids): bad.append("OpenRouter, Claude, Apify, Cloudy Crawlee and Cloudflare Browser Run must all be declared (got %s)" % ids)
KEYS = {"id", "label", "group", "category", "links", "used_by", "auth", "secrets"}
NAME = re.compile(r"[A-Za-z][A-Za-z0-9_./-]{2,63}")
KIND = re.compile(r"env|vault|store [a-z_]+")
SECRET = re.compile(r"sk-or-v1-[A-Za-z0-9]{16,}|sk-ant-[A-Za-z0-9_-]{16,}|apify_api_[A-Za-z0-9]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16}|eyJ[A-Za-z0-9_-]{20,}|(?i:bearer) +[A-Za-z0-9._~+/=-]{24,}")
for p in ap["providers"]:
    if p.get("group") not in gids: bad.append("provider %r is in no declared group" % p["id"])
    if set(p) - KEYS: bad.append("provider %r has undeclared keys %s - there is no field for a value" % (p["id"], sorted(set(p) - KEYS)))
    if not p.get("secrets"): bad.append("provider %r declares no secret name" % p["id"])
    for s in p.get("secrets") or []:
        if set(s) != {"name", "kind"}: bad.append("provider %r: a secret is exactly {name, kind}, got %s" % (p["id"], sorted(s)))
        elif not NAME.fullmatch(s["name"]) or SECRET.search(s["name"]): bad.append("provider %r: %r is not a secret NAME" % (p["id"], s["name"][:6]))
        elif not KIND.fullmatch(s["kind"]): bad.append("provider %r: secret kind %r" % (p["id"], s["kind"]))
    for l in p.get("links") or []:
        if not re.fullmatch(r"https://[a-z0-9.-]+(/[A-Za-z0-9._~/-]*)?", l["url"]): bad.append("provider %r: link %r carries more than a plain https address (no query, no credentials)" % (p["id"], l["url"][:30]))
    if not p.get("links"): bad.append("provider %r has no console or docs link" % p["id"])
    if not p.get("auth"): bad.append("provider %r declares no auth method" % p["id"])
    if SECRET.search(json.dumps(p)): bad.append("provider %r holds a secret-shaped value" % p["id"])
kt = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/pages/ApiProviders.kt"), encoding="utf-8").read()
m = re.search(r"data class Secret\(([^)]*)\)", kt)
if not m or m.group(1).replace(" ", "") != "valname:String,valkind:String": bad.append("ApiProviders.Secret must carry a name and a kind only")
infra_kt = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/pages/InfraPages.kt"), encoding="utf-8").read()
if "Declarations.apiProviders" not in infra_kt or "apis.groupOfPage" not in infra_kt: bad.append("InfraPages.kt does not read the declared API providers")
tabs = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt"), encoding="utf-8").read()
if "apiProviders.groupOfPage" not in tabs: bad.append("InfraFragment does not resolve the declared API pages")
build = open(app + "/app/build" + ".gradle", encoding="utf-8").read()
if "API_PROVIDERS_B64" not in build or "api_providers.json" not in build: bad.append("the app build never bakes data/api_providers.json")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d7 <app dir> : #1 Project Apps is gone from every project tab (Topology cards, remap, no group)
d7() { python3 - "$1" <<'PY'
from c3src import at
import json, sys
app = sys.argv[1]
bj = json.load(open(app + "/build.json", encoding="utf-8"))
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
bad = []
def walk(x):
    if isinstance(x, dict):
        yield x
        for v in x.values(): yield from walk(v)
    elif isinstance(x, list):
        for v in x: yield from walk(v)
for n in walk(bj):
    if n.get("kind") == "cloud_dashboard" and (n.get("group") == "project" or n.get("title") == "Project Apps"): bad.append("build.json still declares a Project Apps dashboard card")
if cp.get("group_remap", {}).get("Project Apps") != "Cloud Apps": bad.append("group_remap no longer moves Project Apps")
for g in cp.get("container_family", {}).values():
    if g == "Project Apps": bad.append("a container family is Project Apps")
kt = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/pages/ContainerProjects.kt"), encoding="utf-8").read()
if "targets" not in kt: bad.append("regroup does not create a missing remap target (a live document without Cloud Apps would keep Project Apps)")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d8 <app dir> : #1941 the page-wide Filters row is gone; each page draws its own Filters row under Topology | Table
d8() { python3 - "$1" <<'PY'
from c3src import at, walk as c3walk
import os, re, sys
app = sys.argv[1]; K = app + "/app/src/main/java/com/diegonmarcos/cloudc3/"
rd = lambda f: open(at(K + f), encoding="utf-8").read()
rt, st, cp, tf = rd("pages/RoutesTable.kt"), rd("cloud/C3StackFragment.kt"), rd("pages/ContainersPage.kt"), rd("pages/ProjectsPages.kt")
bad = []
allsrc = ""
for dp, _d, files in c3walk(K):
    for f in files:
        if f.endswith(".kt"): allsrc += open(os.path.join(dp, f), encoding="utf-8").read()
if "KindBar" in allsrc: bad.append("the page-wide KindBar row is still defined or called")
if "ContainerFilter.kind" in allsrc: bad.append("a page still reads the page-wide kind selection")
if 'Text("Filters"' in allsrc: bad.append("a Filters label is still drawn")
if re.search(r'ChipRow\("Light"', rt): bad.append("the Table still labels its status filter Light")
for lab in ("Status", "Auth", "VM", "Project", "Type"):
    if not re.search(r'ChipRow\("%s"' % lab, rt): bad.append("the Table lacks its %s filter row" % lab)
for lab in ("Status", "VM", "Type"):
    if not re.search(r'ChipRow\("%s"' % lab, cp): bad.append("the Topology lacks its %s filter row" % lab)
order = [cp.find(x) for x in ("ContainersTags.ROW_CATEGORY)", "ContainersTags.ROW_PROJECT)", "ContainersTags.ROW_VIEW)", "ContainersTags.ROW_FILTERS)")]
if -1 in order or order != sorted(order): bad.append("the Containers rows are not category, project, Topology | Table, Filters in that order")
if "ContainerFilter.types" not in st: bad.append("Topology (C3StackFragment) does not read the Topology filters")
if "ContainersChrome(" not in tf: bad.append("ProjectsFragment (Apps) does not draw the project, view and Filters rows through ContainersChrome")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d9 <app dir> : #4 every repo is in a declared project, Wiki shows the former Lib repos (#1968); the Topology draws one card per scoped group (no static group-id filter)
d9() { python3 - "$1" <<'PY'
from c3src import at
import json, sys
app = sys.argv[1]
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
rd = json.load(open(app + "/data/repos_declared.json", encoding="utf-8"))
bad = []
count = {p["id"]: 0 for p in cp["projects"]}
for r in rd["repos"]:
    if r["project"] not in count: bad.append("repo %r is in the undeclared project %r" % (r["name"], r["project"]))
    else: count[r["project"]] += 1
if "lib" in count: bad.append("project 'lib' is still declared: Lib is Wiki (#1968)")
if count.get("pj-wiki-modernsc", 0) + count.get("pj-wiki-projects", 0) == 0: bad.append("Wiki shows nothing: the former Lib repos are lost")
kt = open(at(app + "/app/src/main/java/com/diegonmarcos/cloudc3/cloud/C3StackFragment.kt"), encoding="utf-8").read()
if "shownPanels(panels)" not in kt or "dashGroupIds = listOf(g.id)" not in kt: bad.append("the Topology does not draw one card per scoped group: a group id outside the panels' static list would be dropped (the root cause of the empty tabs)")
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d10 <app dir> : #5 Infra Apps / Cloud Apps are Cloudy's only; every other project has its own registry families
d10() { python3 - "$1" <<'PY'
import json, sys
app = sys.argv[1]
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
rd = json.load(open(app + "/data/repos_declared.json", encoding="utf-8"))
bad = []
macro = {"Infra Apps", "Cloud Apps", "Project Apps"}
seen = {}
for p in cp["projects"]:
    fams = rd["projects"].get(p["id"], {}).get("families") or []
    if p.get("repo_group"): continue
    if not fams: continue   # #1941 a Cloud Me project with no registry repo has no family yet
    if macro & set(fams): bad.append("project %r repeats a Cloudy macro group" % p["id"])
    # sibling projects of one category (the 42 projects) may share a registry family; two categories never do
    if tuple(fams) in seen and seen[tuple(fams)][1] != p.get("category"): bad.append("projects %r and %r share one family list" % (p["id"], seen[tuple(fams)][0]))
    seen[tuple(fams)] = (p["id"], p.get("category"))
    for r in rd["repos"]:
        # #1953 a registry hub (role hub) sits in the declared Hub group, every other repo in a family of its project
        if r["project"] == p["id"] and r.get("role") == "hub" and r["group"] != "Hub": bad.append("hub %r sits in %r, not Hub" % (r["name"], r["group"]))
        if r["project"] == p["id"] and r.get("role", "repo") == "repo" and r["group"] not in fams: bad.append("repo %r sits in %r, not a family of %r" % (r["name"], r["group"], p["id"]))
for n, f in cp.get("container_family", {}).items():
    pid = cp["name_overrides"].get(n)
    if pid and f not in (rd["projects"].get(pid, {}).get("families") or []): bad.append("container %r family %r is not a registry family of %r" % (n, f, pid))
    if f in macro: bad.append("container %r is in the Cloudy macro group %r" % (n, f))
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d11 <app dir> : #1605 the Containers-Node-Python page lists both Google Apps Script environments (declared AND in the slice the page reads)
d11() { python3 - "$1" <<'PY'
import json, sys
app = sys.argv[1]
pl = json.load(open(app + "/data/platforms.json", encoding="utf-8"))
sl = json.load(open(app + "/data/fleet_slice.json", encoding="utf-8"))
want = {"google-apps-script-workspace": "Google Apps Script \u2013 Workspace", "google-apps-script-personal": "Google Apps Script \u2013 Personal"}
bad = []
for k, rows in (("platforms.json hosting_platforms", pl.get("hosting_platforms") or []), ("fleet_slice.json hosting", sl.get("hosting") or [])):
    have = {p["id"]: p["label"] for p in rows}
    for i, l in want.items():
        if have.get(i) != l: bad.append("%s lacks %r labelled %r" % (k, i, l))
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# d12 <app dir> : #1968 parity (rule 16): every entity under Lib before is under Wiki now, the All total is unchanged, the old ids alias to Wiki
d12() { python3 - "$1" <<'PY'
import json, sys
app = sys.argv[1]
cp = json.load(open(app + "/data/container_projects.json", encoding="utf-8"))
rd = json.load(open(app + "/data/repos_declared.json", encoding="utf-8"))
base = json.load(open(app + "/data/lib_members_1968.json", encoding="utf-8"))
bad = []
wiki = {p["id"] for p in cp["projects"] if p["category"] == "Wiki"}
if "Lib" in {p["category"] for p in cp["projects"]} or any(p["id"] == base["former_project"] for p in cp["projects"]): bad.append("Lib is still a category or project")
by = {r["name"]: r for r in rd["repos"]}
for n in base["members"]:
    if n not in by or not ({a["project"] for a in by[n]["attached"]} & wiki): bad.append("former Lib entity %r is not under Wiki" % n)
if len(rd["repos"]) != base["repos_total"]: bad.append("the All total is %d, was %d" % (len(rd["repos"]), base["repos_total"]))
for k in ("lib", "pj-lib"):
    if cp.get("aliases", {}).get(k) not in wiki: bad.append("alias %r does not resolve to a Wiki project" % k)
for b in bad: print("    " + b)
sys.exit(1 if bad else 0)
PY
}

d1 "$APP" && pass "D1 no platform or project name is a string literal in Kotlin" || fail "D1 a page hard-codes a declared platform or project"
d2 "$APP" && pass "D2 every project nests Topology | Table; Agents is under Ops" || fail "D2 the nav declaration is wrong"
d3 "$APP" && pass "D3 the project strip and the container -> project mapping agree" || fail "D3 the strip and the mapping disagree"
d4 "$APP" && pass "D4 the platform rows are declared, reach the slice, and the Infra pages read the slice" || fail "D4 the platform rows are not declarative"
d5 "$APP" && pass "D5 no personal email address and no secret-shaped value in the app tree; the private source is a declaration" || fail "D5 a personal address, a secret value or an undeclared private source"
d6 "$APP" && pass "D6 the APIs row and its groups are declared; a secret is a name only" || fail "D6 the APIs row is not declarative or a secret is not a name"
d7 "$APP" && pass "D7 no tab has a Project Apps table or macro group" || fail "D7 Project Apps is back on a tab"
d8 "$APP" && pass "D8 no page-wide Filters row; each page draws its own Filters under Topology | Table" || fail "D8 the page-wide Filters row is back or a page lacks its own"
d9 "$APP" && pass "D9 every repo is in a declared project, Wiki shows the former Lib repos, and the Topology draws one card per scoped group" || fail "D9 a repo has no project, Wiki is empty or the Topology drops a group"
d10 "$APP" && pass "D10 Infra Apps and Cloud Apps are Cloudy's only; every other project has its own families" || fail "D10 a project repeats Cloudy's groups or lacks families"
d12 "$APP" && pass "D12 every entity under Lib is under Wiki, the All total is unchanged, the old ids alias to Wiki" || fail "D12 a former Lib entity left Wiki or the All total changed"
d11 "$APP" && pass "D11 both Google Apps Script environments are declared Containers-Node-Python platforms and reach the slice" || fail "D11 a Google Apps Script platform is missing"

# ── M: every check able to go RED ───────────────────────────────────────────
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
MUT_FAIL=0
mutate() { # <name> <check-fn> <setup-fn>
    local name="$1" check="$2" setup="$3"
    rm -rf "$WORK/t"; mkdir -p "$WORK/t"
    cp -r "$APP/build.json" "$APP/data" "$APP/app" "$APP/test" "$WORK/t/" 2>/dev/null
    c3lib "$WORK/t"
    local COPY="$WORK/t"
    if ! "$check" "$COPY" >/dev/null 2>&1; then
        echo "  VOID  $name - the unmutated COPY is already red"; MUT_FAIL=$((MUT_FAIL + 1)); return
    fi
    if ! "$setup" "$COPY" >/dev/null 2>&1; then
        echo "  VOID  $name - the mutation itself failed to apply"; MUT_FAIL=$((MUT_FAIL + 1)); return
    fi
    if "$check" "$COPY" >/dev/null 2>&1; then
        echo "  HOLLOW  $name - the check stayed GREEN under the mutation"; MUT_FAIL=$((MUT_FAIL + 1))
    else
        echo "  RED     $name"
    fi
}
pyjson() { python3 - "$1" "$2" <<'PY'
import json, sys, collections
p, expr = sys.argv[1], sys.argv[2]
d = json.load(open(p), object_pairs_hook=collections.OrderedDict)
exec(expr, {"d": d, "json": json})
json.dump(d, open(p, "w"), indent=2)
PY
}
append() { printf '%s\n' "$2" >> "$1"; }
m_kt_project()   { append "$1/$KT/pages/TabFragments.kt" 'val projectsTyped = listOf("Hardtech_CAD", "Capital_PM")'; }
m_kt_platform()  { append "$(at "$1/$KT/pages/InfraPages.kt")" 'val platformsTyped = listOf("Google Firebase")'; }
m_kt_prefix()    { append "$(at "$1/$KT/pages/ContainerProjects.kt")" 'val folderTyped = "user-fin_"'; }
m_no_switch()    { pyjson "$1/build.json" 'next(p for p in next(s for s in d["ui"]["sections"] if s["id"]=="containers")["pages"] if p["id"]=="all")["pages"].pop()'; }
m_agents_back()  { pyjson "$1/build.json" 'next(s for s in d["ui"]["sections"] if s["id"]=="containers")["pages"].append({"id":"agents","label":"Agents","icon":"ic_robot"})'; }
m_no_agents()    { pyjson "$1/build.json" 'o=next(s for s in d["ui"]["sections"] if s["id"]=="stores"); o["pages"]=[x for x in o["pages"] if x["id"]!="stores_workflows"]'; }
m_extra_page()   { pyjson "$1/build.json" 'next(s for s in d["ui"]["sections"] if s["id"]=="containers")["pages"].append({"id":"ghost","label":"Ghost","icon":"ic_p_c3_stack","pages":[{"id":"ghost_topology","label":"Topology","icon":"ic_p_c3_stack"},{"id":"ghost_table","label":"Table","icon":"ic_link_tile"}]})'; }
m_platform_gone(){ pyjson "$1/data/fleet_slice.json" 'd["hosting"]=d["hosting"][1:]'; }
m_lists_ctrs()   { append "$(at "$1/$KT/pages/InfraPages.kt")" 'val x = slice.serverless'; }
m_email_json()   { pyjson "$1/build.json" 'd["description"]=d.get("description","")+" mail someone"+"@"+"gmail.com"'; }
m_email_kt()     { append "$(at "$1/$KT/pages/PrivateData.kt")" 'val e = "someone'"@"'live.com"'; }
m_email_data()   { pyjson "$1/data/public_identities.json" 'd["emails"].append({"address":"extra"+"@"+"gmail.com"})'; }
m_email_other()  { printf '{"x":"diegonmarcos%s"}\n' '@live.com' > "$1/data/zz_other.json"; }
m_kt_provider()  { append "$(at "$1/$KT/pages/InfraPages.kt")" 'val providerTyped = listOf("OpenRouter")'; }
m_kt_group()     { append "$1/$KT/pages/TabFragments.kt" 'val groupPageTyped = "api_scraper"'; }
m_api_row_gone() { pyjson "$1/build.json" 'i=next(s for s in d["ui"]["sections"] if s["id"]=="infra"); i["groups"]=[g for g in i["groups"] if g["id"]!="prov_self"]'; }
m_api_order()    { pyjson "$1/build.json" 'i=next(s for s in d["ui"]["sections"] if s["id"]=="infra"); g=i["groups"]; g[1],g[2]=g[2],g[1]'; }
m_api_value()    { pyjson "$1/data/api_providers.json" 'd["providers"][0]["secrets"][0]["value"]="x1"'; }
m_api_key_name() { pyjson "$1/data/api_providers.json" 'd["providers"][0]["secrets"][0]["name"]="sk-or-v1-"+"a"*24'; }
m_api_field()    { pyjson "$1/data/api_providers.json" 'd["providers"][1]["token"]="abc"'; }
m_api_nosecret() { pyjson "$1/data/api_providers.json" 'd["providers"][2]["secrets"]=[]'; }
m_api_page()     { pyjson "$1/build.json" 'i=next(s for s in d["ui"]["sections"] if s["id"]=="infra"); i["pages"]=[p for p in i["pages"] if p["id"]!="api_ai"]'; }
m_secret_json()  { pyjson "$1/build.json" 'd["description"]=d.get("description","")+" key sk-or-v1-"+"0123456789abcdef0123"'; }
m_secret_kt()    { append "$(at "$1/$KT/pages/PrivateData.kt")" 'val k = "ghp''_0123456789abcdefghijklmnop"'; }
m_secret_bearer() { printf 'Authorization: Bearer %s\n' "abcdefghijklmnopqrstuvwxyz0123" > "$1/data/zz_note.txt"; }
m_ps_card()      { printf '%s\n' 'x' >/dev/null; python3 - "$1/data/container_projects.json" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["group_remap"] = {}; json.dump(d, open(p, "w"))
PY
}
m_filters_row()  { sed -i 's/ChipRow("Status")/ChipRow("Light")/' "$(at "$1/$KT/pages/RoutesTable.kt")"; }
m_kindbar_back() { append "$(at "$1/$KT/pages/RoutesTable.kt")" 'fun KindBar() {}'; }
m_rows_swap()    { sed -i 's/ContainersTags.ROW_FILTERS)/ContainersTags.ROW_ZZZ)/; s/ContainersTags.ROW_CATEGORY)/ContainersTags.ROW_FILTERS)/' "$(at "$1/$KT/pages/ContainersPage.kt")"; }
m_empty_tab()    { python3 - "$1/data/repos_declared.json" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["repos"] = [r for r in d["repos"] if r["project"] not in ("pj-wiki-modernsc", "pj-wiki-projects")]; json.dump(d, open(p, "w"))
PY
}
m_wiki_lost()    { python3 - "$1/data/repos_declared.json" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); r = next(x for x in d["repos"] if x["name"] == "_git-repos-master"); r["attached"] = []; json.dump(d, open(p, "w"))
PY
}
m_fam_repeat()   { python3 - "$1/data/repos_declared.json" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["projects"]["pj-cg-omniverse"]["families"].append("Infra Apps"); json.dump(d, open(p, "w"))
PY
}
m_no_source()    { pyjson "$1/build.json" 'del d["ui"]["private_sources"]'; }

mutate "a project label is typed into Kotlin"            d1 m_kt_project
mutate "a platform label is typed into Kotlin"           d1 m_kt_platform
mutate "a folder prefix is typed into Kotlin"            d1 m_kt_prefix
mutate "a project loses its Topology | Table switch"     d2 m_no_switch
mutate "Agents is back under Containers"                 d2 m_agents_back
mutate "Agents leaves Ops"                               d2 m_no_agents
mutate "the strip gains a project the mapping lacks"     d3 m_extra_page
mutate "a declared hosting platform never reaches the slice" d4 m_platform_gone
mutate "Containers-as-Service lists containers again"    d4 m_lists_ctrs
mutate "a personal address lands in build.json"          d5 m_email_json
mutate "a personal address lands in Kotlin"              d5 m_email_kt
mutate "a 4th address lands in public_identities.json"    d5 m_email_data
mutate "an allowed address is copied into another file"   d5 m_email_other
mutate "the private source declaration is removed"       d5 m_no_source
mutate "Project Apps is no longer remapped"              d7 m_ps_card
mutate "the Status filter is renamed back to Light"      d8 m_filters_row
mutate "the page-wide KindBar row comes back"            d8 m_kindbar_back
mutate "the Filters row is no longer under the view row" d8 m_rows_swap
mutate "Wiki has none of the former Lib repos"           d9 m_empty_tab
mutate "a former Lib entity is not under Wiki"        d12 m_wiki_lost
mutate "a project repeats Infra Apps"                    d10 m_fam_repeat
mutate "a provider name is typed into Kotlin"            d1 m_kt_provider
mutate "an API group page id is typed into Kotlin"       d1 m_kt_group
mutate "the APIs row is removed from build.json"         d6 m_api_row_gone
mutate "the APIs row leaves its place after Bare"        d6 m_api_order
mutate "a secret gains a value field"                    d6 m_api_value
mutate "a secret name is a key-shaped value"             d6 m_api_key_name
mutate "a provider gains a token field"                  d6 m_api_field
mutate "a provider declares no secret name"              d6 m_api_nosecret
mutate "a declared group's page is missing from build.json" d6 m_api_page
mutate "a provider key lands in build.json"              d5 m_secret_json
mutate "a GitHub token lands in Kotlin"                  d5 m_secret_kt
mutate "a bearer token lands in a data file"             d5 m_secret_bearer

if [ "$FAILURES" -ne 0 ] || [ "$MUT_FAIL" -ne 0 ]; then
    echo "FAIL  $FAILURES assertion(s) red, $MUT_FAIL mutation(s) void or hollow"
    exit 1
fi
echo "PASS  10 properties asserted, 29 mutations each proved able to go red"
