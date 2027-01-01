#!/usr/bin/env bash
# Tester (#2058): Cloud Me's bottom nav gains a fifth named page Data (Text, Media, Bin) before Configs, and nothing of the #2050 nav is lost.
#   D1 bar       ui.bottom_nav_paging is Lnktree | Buro | Vault | Data | Configs; Data holds text, media, bin; the pages still wrap
#   D2 parity    against test/fixtures/nav-before-2058.json (main before the change): every old bar id is still on the bar, every old page keeps
#                its ids in order and its name, every old section is still declared with every page id of its tree (rule 16: add-only)
#   D3 pages     every Data subpage is data/ui/<section>/<page>.json holding ONE fleet_data block: a declared source app (ui.external_apps), only
#                known routes (via), a title key per source, never empty (a source or a missing route), every missing route a string in
#                values/ and values-es/; Text = Browser, Nav, Tasks, Mail, Notes; Media = Gallery; Bin = Drive, Installers
#   D4 routes    every route a source names EXISTS in its app, read-only: Cloud Browser browser/history|bookmarks|downloads, Cloud Nav
#                tracker/timeline|places|trips, Cloud Tasks projects/list, Cloud Store store/cache, Cloud Mail's agentmail provider (messages)
#   D5 wired     SectionScreen hands fleet_data to DataPageScreen; DataPage.kt's strings are in values/ and values-es/; the manifest queries the
#                source packages; ui.external_apps packages equal the fleet manifest's; all_files is marked used
#   D6 proofs    DataModel2058Test and DataPage2058Test hold the rules (names pinned)
# Every check is then broken on a copy and must turn red.   Usage: test-data-page-2058.sh   |   test-data-page-2058.sh --check APPDIR
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; root = os.path.dirname(app)
def E(c, m): print("%s\t%s" % (c, m))
def T(p, base=None):
    try: return open(os.path.join(base or app, p), encoding="utf-8").read()
    except OSError: return ""
bj = json.loads(T("build.json")); ui = bj["ui"]
secs = {s["id"]: s for s in ui["sections"]}
pg = ui.get("bottom_nav_paging") or {}
pages, names = pg.get("pages") or [], pg.get("names") or []
# D1
if names != ["Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"]: E("D1", "the page names are %r" % names)
elif pages[names.index("Data")] != ["text", "media", "bin"]: E("D1", "the Data page holds %r" % pages[names.index("Data")])
if pages and pages[-2:] != [["cfg-android", "cfg-desktop", "cfg-infra"], ["me-connect", "me-repos", "me-sync"]]: E("D1", "Configs and Profile are not the last two pages: %r" % pages)   # #2091 Profile after Configs
if pg.get("wrap", True) is not True: E("D1", "the pages stop wrapping")
if sorted(sum(pages, [])) != sorted(ui.get("bottom_nav", [])): E("D1", "the pages do not hold exactly ui.bottom_nav")
for i in ("text", "media", "bin"):
    if i not in secs: E("D1", "section %s is not declared" % i)
# D2 parity with the snapshot
base = json.loads(T("test/fixtures/nav-before-2058.json"))
# #2172 Configs and Profile broke out into three bar pages each: the old bar ids declarative and me-profile are hosts now (not on the bar), their bar pages hold the new sections
HOSTED = {"declarative": ["cfg-android", "cfg-desktop", "cfg-infra"], "me-profile": ["me-connect", "me-repos", "me-sync"]}
for i in base["bottom_nav"]:
    if i in HOSTED:
        if not all(h in ui.get("bottom_nav", []) for h in HOSTED[i]) or i in ui.get("bottom_nav", []): E("D2", "the bar lost %s (its broken-out pages %r are not all on the bar)" % (i, HOSTED[i]))
    elif ui.get("renamed", {}).get("sections", {}).get(i, i) not in ui.get("bottom_nav", []): E("D2", "the bar lost %s" % i)   # #2529 money -> pay
for k, (old, nm) in enumerate(zip(base["pages"], base["names"])):
    old = HOSTED[old[0]] if len(old) == 1 and old[0] in HOSTED else old
    if old == ["id", "secrets", "money"]: old = ["id", "pay", "secrets"]   # #2529 the Vault page: Money renamed Pay and put second
    if nm not in names: E("D2", "the page %s is gone" % nm); continue
    if pages[names.index(nm)] != old: E("D2", "the page %s changed: %r -> %r" % (nm, old, pages[names.index(nm)]))
if [n for n in names if n in base["names"]] != base["names"]: E("D2", "the old pages are reordered: %r" % names)
def ids(n):
    out = []
    for p in n.get("pages", []) or []: out.append(p["id"]); out += ids(p)
    return out
for s in base["sections"]:
    sid = ui.get("renamed", {}).get("sections", {}).get(s["id"], s["id"])   # #2529 Money is the section Pay now (ui.renamed)
    if sid not in secs: E("D2", "section %s is gone" % s["id"]); continue
    lost = [i for i in ids(s) if i not in ids(secs[sid]) + [d["id"] for d in secs[sid].get("details", [])]]   # #2403 a subpage that became a section of its tab's page is a detail
    # #2089 a page that MOVED (Pers > Health, Geo > Timeline) is not lost while ui.renamed names a live page for it
    _rp = ui.get("renamed", {}).get("pages", {})
    lost = [i for i in lost if not ("/" in _rp.get("%s/%s" % (s["id"], i), "") and _rp["%s/%s" % (s["id"], i)].split("/", 1)[1] in ids(secs.get(_rp["%s/%s" % (s["id"], i)].split("/", 1)[0], {})) + [d["id"] for d in secs.get(_rp["%s/%s" % (s["id"], i)].split("/", 1)[0], {}).get("details", [])])]
    if lost: E("D2", "section %s lost pages %s" % (s["id"], lost))
    if secs[sid].get("label") != {"money": "Pay"}.get(s["id"], s["label"]): E("D2", "section %s is relabelled %r -> %r" % (s["id"], s["label"], secs[s["id"]].get("label")))
# D3 pages
VIAS = {"ipc", "provider", "engine", "mediastore", "drive_tree", "downloads"}
apps = {a["id"]: a["package"] for a in ui.get("external_apps", [])}
en, es = T("app/src/main/res/values/strings.xml"), T("app/src/main/res/values-es/strings.xml")
want = {"text": ["data-browser", "data-nav", "data-tasks", "data-mail", "data-notes"], "media": ["data-gallery"], "bin": ["data-drive", "data-installers"]}
decl = {}
for s, pl in want.items():
    got = [p["id"] for p in secs.get(s, {}).get("pages", []) if p["id"] != "data-repo"]   # #2172 the repo viewer page (repo_folders) is not a fleet_data page
    if got != pl: E("D3", "%s pages are %r, want %r" % (s, got, pl))
    for p in got:
        try: arr = json.loads(T("data/ui/%s/%s.json" % (s, p)))
        except ValueError: E("D3", "%s/%s has no page file" % (s, p)); continue
        if len(arr) != 1 or arr[0].get("kind") != "fragment" or arr[0].get("id") != "fleet_data": E("D3", "%s/%s is not one fleet_data block" % (s, p)); continue
        b = arr[0]; decl[p] = b
        if b.get("app") not in apps: E("D3", "%s/%s names app %r, not in ui.external_apps" % (s, p, b.get("app")))
        if not b.get("sources") and not b.get("missing"): E("D3", "%s/%s would be an empty page" % (s, p))
        for src in b.get("sources", []):
            if src.get("via") not in VIAS: E("D3", "%s/%s reads through %r" % (s, p, src.get("via")))
            if not src.get("title"): E("D3", "%s/%s source %r names no title key" % (s, p, src.get("label")))
            if src.get("app") and src["app"] not in apps: E("D3", "%s/%s source app %r is not declared" % (s, p, src["app"]))
        for m in b.get("missing", []):
            if 'name="%s"' % m not in en or 'name="%s"' % m not in es: E("D3", "missing route %s is not a string in values/ and values-es/" % m)
# D4 routes exist in the apps
def src(p): return [(x.get("via"), x.get("op"), x.get("app") or decl.get(p, {}).get("app")) for x in decl.get(p, {}).get("sources", [])]
bro = T("ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/debugapi/BrowserDebugApi.kt", root)
nav = T("ac_cloud-nav/app/src/main/java/com/diegonmarcos/cloudnav/tracker/TrackerDebugApiProvider.kt", root)
tsk = T("ac_cloud-tasks/app/src/main/java/com/diegonmarcos/cloudagenda/ipc/ProjectsDebugApiProvider.kt", root)
sto = T("ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreDebugApi.kt", root)
mal = T("ac_cloud-mail/app/src/main/kotlin/app/sterna/agentapi/AgentMailContract.kt", root)
bgroup = (json.loads(T("ac_cloud-browser/build.json", root) or "{}").get("ui", {}).get("debug_api") or {}).get("group")
code = {"browser": (bro if bgroup == "browser" else ""), "tracker": nav if 'GROUP = "tracker"' in nav else "", "projects": tsk if 'route("projects"' in tsk else "", "store": sto if 'route("store"' in sto else ""}
for p, b in decl.items():
    for via, op, a in src(p):
        if via != "ipc": continue
        g, o = op.split("/", 1)
        if not re.search(r'Op\("%s"' % re.escape(o), code.get(g, "")): E("D4", "%s: %s answers no op %s (fleet IPC)" % (p, a, op))
        if set(o.split("/")) & {"clear", "remove", "delete", "set", "add", "install", "download", "pull", "clone", "enqueue", "open", "close", "pin", "act", "import", "run", "wake", "stage", "auto", "downloadAll", "updateAll"}: E("D4", "%s: %s is not a read-only op" % (p, op))
mail = [x for x in decl.get("data-mail", {}).get("sources", []) if x.get("via") == "provider"]
if not mail or 'AUTHORITY_SUFFIX = "%s"' % mail[0].get("authority") not in mal or 'PATH_MESSAGES = "%s"' % mail[0].get("op") not in mal: E("D4", "Cloud Mail publishes no %r provider path" % (mail[:1],))
if [x.get("via") for x in decl.get("data-gallery", {}).get("sources", [])] != ["mediastore"]: E("D4", "Gallery is not read from MediaStore")
inst = decl.get("data-installers", {}).get("sources", [])
if [x.get("via") for x in inst] != ["drive_tree", "downloads", "ipc"] or any("apk" not in x.get("ext", []) for x in inst[:2]): E("D4", "Installers are not Drive, Downloads and the Store cache cut to installers")
# D5 wiring
K = "app/src/main/java/com/diegonmarcos/cloudme/"
if "DataDecl.FRAGMENT -> DataPageScreen(single, modifier)" not in T(K + "SectionScreen.kt"): E("D5", "SectionScreen does not draw fleet_data pages")
if 'const val FRAGMENT = "fleet_data"' not in T(K + "DataModel.kt"): E("D5", "DataDecl.FRAGMENT is not fleet_data")
for k in sorted(set(re.findall(r"R\.string\.(data_[a-z_]+)", T(K + "DataPage.kt")))):
    if 'name="%s"' % k not in en or 'name="%s"' % k not in es: E("D5", "string %s is not in values/ and values-es/" % k)
man = T("app/src/main/AndroidManifest.xml"); q = man.split("<queries>", 1)[-1].split("</queries>", 1)[0]
fleet = {r["package"] for r in json.loads(T("aa_cloud-superapp/data/constellation-fleet.json", root) or '{"apps":[]}').get("apps", [])}
for b in decl.values():
    for a in {b.get("app")} | {x.get("app") for x in b.get("sources", []) if x.get("app")}:
        pk = apps.get(a)
        if pk and '<package android:name="%s" />' % pk not in q: E("D5", "the manifest does not query %s (%s)" % (pk, a))
        if pk and fleet and pk not in fleet: E("D5", "%s's package %s is not in the fleet manifest" % (a, pk))
if any(e.get("id") == "all_files" and e.get("used") is False for e in ui["permissions"]["entries"]): E("D5", "all_files is still marked unused")
# D6 proofs
t1 = T("app/src/test/java/com/diegonmarcos/cloudme/DataModel2058Test.kt"); t2 = T("app/src/test/java/com/diegonmarcos/cloudme/DataPage2058Test.kt")
for nm in ("the Data page holds Text, Media and Bin before Configs", "every Data subpage is a valid fleet_data page that is never empty", "each subpage reads its app through the app's own route", "a source app without a route says so on its page", "a broken answer is an error, never an empty list"):
    if nm not in t1: E("D6", "DataModel2058Test lost %r" % nm)
for nm in ("Text Notes has no route and says so", "Media Gallery asks for all files access", "Bin Drive asks for the Drive folder", "never nothing"):
    if nm not in t2: E("D6", "DataPage2058Test lost %r" % nm)
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP"); if [ -z "$out" ]; then ok "D1-D6 the Data page is declared before Configs, nothing of the old nav is lost, every subpage reads a real route, wired and proven"; else bad "$out"; fi
ROOT="$(dirname "$APP")"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
FILES="ac_cloud-me/build.json ac_cloud-me/test/fixtures/nav-before-2058.json ac_cloud-me/app/src/main/AndroidManifest.xml
 ac_cloud-me/app/src/main/res/values/strings.xml ac_cloud-me/app/src/main/res/values-es/strings.xml
 ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/DataModel.kt
 ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/DataPage.kt
 ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/DataModel2058Test.kt ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/DataPage2058Test.kt
 ac_cloud-me/data/ui/text/data-browser.json ac_cloud-me/data/ui/text/data-nav.json ac_cloud-me/data/ui/text/data-tasks.json
 ac_cloud-me/data/ui/text/data-mail.json ac_cloud-me/data/ui/text/data-notes.json ac_cloud-me/data/ui/media/data-gallery.json
 ac_cloud-me/data/ui/bin/data-drive.json ac_cloud-me/data/ui/bin/data-installers.json
 ac_cloud-browser/build.json ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/debugapi/BrowserDebugApi.kt
 ac_cloud-nav/app/src/main/java/com/diegonmarcos/cloudnav/tracker/TrackerDebugApiProvider.kt
 ac_cloud-tasks/app/src/main/java/com/diegonmarcos/cloudagenda/ipc/ProjectsDebugApiProvider.kt
 ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreDebugApi.kt
 ac_cloud-mail/app/src/main/kotlin/app/sterna/agentapi/AgentMailContract.kt aa_cloud-superapp/data/constellation-fleet.json"
mut() { # name, expected key, python edit (argv[1] = the copied app dir; its parent is the copied repo root)
  rm -rf "$T/r"
  for f in $FILES; do [ -f "$ROOT/$f" ] || continue; mkdir -p "$T/r/$(dirname "$f")"; cp "$ROOT/$f" "$T/r/$f"; done
  python3 -I -c "$3" "$T/r/ac_cloud-me"; r=$(check "$T/r/ac_cloud-me" | cut -f1 | sort -u | tr '\n' ' ')
  case " $r" in *" $2 "*) ok "mutation red ($2): $1";; *) bad "mutation stayed green: $1 (wanted $2, got '$r')";; esac; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));U=d["ui"];G=U["bottom_nav_paging"];S={s["id"]:s for s in U["sections"]};'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
ED='import sys,os;p=os.path.join(sys.argv[1],"%s");s=open(p,encoding="utf-8").read();'
WS=';open(p,"w",encoding="utf-8").write(s)'
PJ='import json,sys,os;p=os.path.join(sys.argv[1],"data/ui/%s.json");a=json.load(open(p,encoding="utf-8"));b=a[0];'
WJ=';json.dump(a,open(p,"w",encoding="utf-8"))'
mut "Data is placed after Configs" D1 "${BJ}G['pages'].append(G['pages'].pop(3));G['names'].append(G['names'].pop(3));$WB"
mut "the Data page is named Files" D1 "${BJ}G['names'][3]='Files';$WB"
mut "Bin leaves the Data page" D1 "${BJ}G['pages'][3].remove('bin');U['bottom_nav'].remove('bin');$WB"
mut "the Vault page loses Pay" D2 "${BJ}G['pages'][2].remove('pay');U['bottom_nav'].remove('pay');G['pages'][3].append('pay');U['bottom_nav'].append('pay');$WB"
mut "a Buro page is dropped" D2 "${BJ}S['buro']['pages'].pop(0);$WB"
mut "Configs is relabelled" D2 "${BJ}S['declarative']['label']='Files';$WB"
mut "the Notes page becomes empty" D3 "$(printf "$PJ" text/data-notes)b.pop('missing')$WJ"
mut "a source reads through an unknown route" D3 "$(printf "$PJ" text/data-mail)b['sources'][0]['via']='telepathy'$WJ"
mut "a missing route has no Spanish string" D3 "$(printf "$ED" app/src/main/res/values-es/strings.xml)s=s.replace('name=\"data_missing_notes\"','name=\"x\"')$WS"
mut "Browser asks an op Cloud Browser does not answer" D4 "$(printf "$PJ" text/data-browser)b['sources'][0]['op']='browser/everything'$WJ"
mut "a source names a destructive op" D4 "$(printf "$PJ" text/data-browser)b['sources'][0]['op']='browser/history/clear'$WJ"
mut "Cloud Nav loses its timeline op" D4 "$(printf "$ED" ../ac_cloud-nav/app/src/main/java/com/diegonmarcos/cloudnav/tracker/TrackerDebugApiProvider.kt)s=s.replace('Op(\"timeline\"','Op(\"tl\"')$WS"
mut "Installers stop cutting to APKs" D4 "$(printf "$PJ" bin/data-installers)b['sources'][1]['ext']=['txt']$WJ"
mut "SectionScreen forgets fleet_data" D5 "$(printf "$ED" app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt)s=s.replace('DataDecl.FRAGMENT -> DataPageScreen(single, modifier)','')$WS"
mut "a DataPage string is English only" D5 "$(printf "$ED" app/src/main/res/values-es/strings.xml)s=s.replace('name=\"data_reason_no_door\"','name=\"x\"')$WS"
mut "the manifest stops querying Cloud Browser" D5 "$(printf "$ED" app/src/main/AndroidManifest.xml)s=s.replace('<package android:name=\"com.diegonmarcos.cloudbrowser\" />','')$WS"
mut "all files access is marked unused again" D5 "${BJ}[e.__setitem__('used',False) for e in U['permissions']['entries'] if e['id']=='all_files'];$WB"
mut "a proof test is dropped" D6 "$(printf "$ED" app/src/test/java/com/diegonmarcos/cloudme/DataPage2058Test.kt)s=s.replace('Text Notes has no route and says so','x')$WS"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
