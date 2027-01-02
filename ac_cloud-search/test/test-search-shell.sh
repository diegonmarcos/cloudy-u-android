#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════════════╗
# ║ #779 Cloud Search — the declaration and the code that renders it agree,   ║
# ║ the network and the AI token each have one door, and no sample data ships   ║
# ╚══════════════════════════════════════════════════════════════════════════╝
#
#   S1  core/…/tax/Lohnsteuer2026.kt is exactly what core/tools/pap2kt.py makes of the BMF's
#       core/pap/Lohnsteuer2026.xml: the payroll tax cannot be hand-edited or drift from the
#       ministry's PAP it claims to be.
#   S2  the subpage kinds build.json::search.subpages declares and the kinds SearchShell's
#       `when (kind)` dispatches are the same set, both ways; every vertical's subpage is declared.
#   S3  every declared icon (vertical, engine, calculator) has a branch in IconCatalog — a misspelt
#       name would draw the fallback — and every declared colour name (engine accent, vertical
#       chart_color) is a colors.xml entry (#797).
#   S4  every enabled api source names a parser Parsers.parse dispatches, every declared calculator
#       is a Calculators.run branch, every declared series names a Series.parse branch (#797), and
#       no dispatch has a branch nothing declares.

#   S5  one network door: only core/Engine.kt (UrlHttp) opens a connection; no app or other core
#       source names java.net, HttpURLConnection, OkHttp or a socket, and the app declares INTERNET.
#   S6  one token door: only data/Account.kt calls revealAiKey; it and data/SearchAi.kt never log,
#       and Account.kt writes nothing (no SharedPreferences, no file) — the fleet Account is the
#       only store of the OpenRouter token.
#   S7  /api/<group>/verticals, query, agents, runs, reports, report and cloud are documented and answered under
#       build.json::ui.debug_api.group, and no op is named `state` (GET /api/state's key).
#   S8  no sample data ships: no placeholder image host, lorem ipsum or `mock` identifier in app or
#       core sources, and no Kotlin colour literal (colours are res/values/colors.xml).
#   S9  (#797) the Phosphor icon set is one list: app/tools/phosphor.json, the generated
#       res/drawable/ph_*.xml (each carrying the generator's header) and every R.drawable.ph_* the
#       Kotlin names agree, both ways.
#   S10 (#797, #868, #1161) Cloud Search draws its OWN glass theme and pages, so the fleet kit (libs:ui-kit)
#       is not linked or imported; its chrome is the fleet's shared nav pattern: libs:bottomnav is linked
#       (NavDecl), Glass.kt draws no BottomNav/SubNav, SearchShell draws NavBarBottomHost (libs:ui-nav-bars),
#       NavBarTopFirstRowScaffold (libs:ui-nav-bars, Profile on the fleet Account launcher) and the
#       strips with NavBarTopSecondRow (libs:ui-nav-bars) from the NavDecl build.json::ui bakes, the app
#       bakes UI_BOTTOM_NAV/UI_SECTIONS_B64/UI_DEFAULT_SECTION/UI_STYLE (style fleet: the search-html variant is gone).
#       #1472: the island is exactly Scrappers, Research, CGC Search, Image, Videos, 3D Models; Image's, Videos' and the parked Media's
#       pages are search.verticals (less the assistant), each exactly once (CGC is horizontal_two_rows, every page in a group);
#       the parked Search (id chat) is the assistant vertical (AI Chat), Engines, Apps, Messages, Code; Research is Reports, Models and
#       Agents (with its four pages); and every section icon is a branch of the libs:ui-icons catalog.
#   S15 (#1197) the Engines page is declared real data: the major engines are https URLs with {q}, the media sources are enabled keyless https APIs that need a search term and state
#       their terms, and the shell opens Engines.
#   S14 (#1184) the code indexes are DATA and honest: search.cgc.indexes are the cgc and mecgc sections, each
#       with Semantic and Graph RAG pages, each naming a service ac_cloud-account's fleet_endpoints declares (the private
#       one mesh_only, no public address, behind the Account sign-in; no repository in both indexes); app/build.gradle bakes the endpoints; the shell dispatches Research and the code sections; both
#       modes call the service's two tools; Search is a fleet-nsc.json app with its manifest pointing at the generated
#       network security config; no fleet host is spelled in the new sources; and no new page nests a vertical scroller.
#   S11 (#803) the app icon is the mockup's central nav icon: res/drawable/ic_launcher_foreground.xml
#       and ic_launcher_monochrome.xml are exactly what app/tools/phosphor2vd.py makes of
#       phosphor.json::launcher (the Phosphor glyph, the .ai-nav-icon gradient from colors.xml), and
#       both adaptive icons declare the foreground and the monochrome layer.
#   S12 (#803) the Search tab is ONE page, as the owner's renderUnifiedSearchChat: exactly one
#       vertical holds the `assistant` subpage and it declares no other (so no sub-nav, no second
#       page); AssistantPage draws it through libs:ai's AiChatPage (#823, shared with
#       Cloud Browser, Cloud Drive and Cloud Tools Small LLMs) with every declared engine, each filled by
#       Templates.fill and opened through SearchAi's opener = Browser.open; AiChatPage itself draws the engine boxes (Welcome, a
#       box per engine) and the chat (Conversation + Composer); and SearchShellTest keeps the UI test
#       that asserts both parts inside that one page.
#   S16 (#1472, reversed for the verticals by #2502 on owner direction) News, Shopping and Brokers do not return as sections, island
#       items, sub-page screens (analysis, feed, calculators, Things), debug routes, location permission or strings; their verticals are
#       listed by the API section's pages and nowhere else.
#   MUT each property, broken on a copy (and the edit proven to have landed), goes red.
#
# Reads ac_cloud-search and, for S12, the one lib it hosts its Search page from
# (ab_cloud-libs-shared/libs/ai). python3 + grep.
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
LIB="$(cd "$APP/../ab_cloud-libs-shared/libs/ai" && pwd)"
K='app/src/main/java/com/diegonmarcos/cloudsearch'
S='app/src/commonMain/kotlin/com/diegonmarcos/cloudsearch'
# #2353 the core is split: src/commonMain (compiled by the APK and for the browser), src/main (what only the JVM has), src/wasmJsMain.
C='core/src/commonMain/kotlin/com/diegonmarcos/cloudsearch/core'
M='core/src/main/kotlin/com/diegonmarcos/cloudsearch/core'
for f in build.json app/src/main/AndroidManifest.xml core/pap/Lohnsteuer2026.xml core/tools/pap2kt.py \
         "$M/tax/Lohnsteuer2026.kt" "$C/Listing.kt" "$M/Calculators.kt" "$M/Engine.kt" "$C/Market.kt" \
         "$S/ui/SearchShell.kt" "$S/ui/IconCatalog.kt" "$K/data/Account.kt" "$K/debugapi/SearchDebugApi.kt"; do
    [ -f "$APP/$f" ] || { echo "ERROR missing source: $APP/$f — this tester is unrun, not passing"; exit 1; }
done

export ACCT_JSON="$APP/../aa_cloud-superapp/data/fleet-endpoints.json"
export NSC_JSON="$APP/../1_cicd/src/data/fleet-nsc.json"
export KG_JSON="$APP/../data/fleet/app/com.diegonmarcos.cloudsearch/kg.json"
CHECK="$(mktemp)"
trap 'rm -f "$CHECK"; rm -rf "${WORK:-}"' EXIT
cat > "$CHECK" <<'PY'
import glob, json, os, re, subprocess, sys

app = sys.argv[1]
splib = sys.argv[2]
bad = []
src = os.path.join(app, "app", "src", "main", "java", "com", "diegonmarcos", "cloudsearch")
# #2502 the app's Kotlin lives in four roots: the phone's (src/main, src/androidMain), the shared commonMain, and src/assistant (libs:ai, both targets)
roots = [src] + [os.path.join(app, "app", "src", s, "kotlin", "com", "diegonmarcos", "cloudsearch") for s in ("commonMain", "assistant", "androidMain")]

def af(*rel):
    """An app file by its package path, in whichever root holds it."""
    return next((p for p in (os.path.join(r, *rel) for r in roots) if os.path.isfile(p)), os.path.join(src, *rel))
core = os.path.join(app, "core", "src", "main", "kotlin", "com", "diegonmarcos", "cloudsearch", "core")

def code(p):
    """The file with comment lines dropped: prose may NAME what code must not do."""
    return "\n".join(l for l in open(p, encoding="utf-8").read().split("\n")
                     if not re.match(r"\s*(\*|//|/\*)", l))

kts = sorted(p for d in roots for p in glob.glob(os.path.join(d, "**", "*.kt"), recursive=True))
common, browser = [os.path.join(app, "core", "src", s, "kotlin", "com", "diegonmarcos", "cloudsearch", "core") for s in ("commonMain", "wasmJsMain")]
cks = sorted(p for d in (core, common, browser) for p in glob.glob(os.path.join(d, "**", "*.kt"), recursive=True))

def cf(rel):
    """A core file by name, in whichever of the two source sets holds it."""
    p = os.path.join(common, rel)
    return p if os.path.isfile(p) else os.path.join(core, rel)
bj = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))
S = bj["search"]

# S1
gen = subprocess.run([sys.executable, os.path.join(app, "core", "tools", "pap2kt.py"), os.path.join(app, "core", "pap", "Lohnsteuer2026.xml")],
                     capture_output=True, text=True)
committed = open(os.path.join(core, "tax", "Lohnsteuer2026.kt"), encoding="utf-8").read()
if gen.returncode != 0:
    bad.append("S1 pap2kt.py failed: %s" % gen.stderr.strip()[-200:])
elif gen.stdout.rstrip("\n") != committed.rstrip("\n"):
    bad.append("S1 tax/Lohnsteuer2026.kt differs from what pap2kt.py makes of core/pap/Lohnsteuer2026.xml — regenerate it, never edit it")

# S2
shell = code(af("ui", "SearchShell.kt"))
m = re.search(r"when \(kind\) \{(.*?)\n        \}", shell, re.S)
dispatched = set(re.findall(r'^\s*"(\w+)" ->', m.group(1), re.M)) if m else set()
if not dispatched:
    bad.append("S2 SearchShell has no `when (kind)` this tester can read")
# #1472 the kinds the shown verticals use: the verticals in ui.not_shown stay declared for Cloud KG Store and are drawn by no page here
not_shown = set(((bj.get("ui") or {}).get("not_shown") or {}).get("verticals") or [])
# #2502 the sub-pages this app draws no screen for (ui.not_shown.subpages; S16 holds the list)
undrawn = set(((bj.get("ui") or {}).get("not_shown") or {}).get("subpages") or [])
declared = {p["kind"] for v in S["verticals"] if v["id"] not in not_shown for p in S["subpages"] if p["id"] in v["subpages"] and p["id"] not in undrawn}
for k in sorted(declared - dispatched):
    bad.append("S2 subpage kind %s is declared but no page draws it" % k)
for k in sorted(dispatched - declared):
    bad.append("S2 SearchShell draws kind %s, which no subpage declares — dead page" % k)
sub_ids = {p["id"] for p in S["subpages"]}
for v in S["verticals"]:
    for p in v["subpages"]:
        if p not in sub_ids:
            bad.append("S2 vertical %s names subpage %s, which is not declared" % (v["id"], p))

# S3
ic = code(af("ui", "IconCatalog.kt"))
icons = set(re.findall(r'^\s*"([\w-]+)" ->', ic, re.M))
declared_icons = [("vertical", v["id"], v.get("icon")) for v in S["verticals"]]
declared_icons += [("engine", e["id"], e.get("icon")) for e in S["engines"]]
declared_icons += [("calculator", k, c.get("icon")) for k, c in S["calculators"].items() if not k.startswith("_")]
for kind, ident, icon in declared_icons:
    if icon not in icons:
        bad.append("S3 %s %s icon %r has no IconCatalog branch — it would draw the fallback" % (kind, ident, icon))
# #1160 the island draws its glyphs from the fleet's catalog (libs:ui-icons), not from this app's IconCatalog
uic_path = sys.argv[3]
uic_names = set(re.findall(r'"([\w-]+)" to ', code(uic_path))) if os.path.isfile(uic_path) else set()
if not uic_names:
    bad.append("S3 the libs:ui-icons catalog (%s) holds no names — this tester is unrun, not passing" % uic_path)
for x in (bj.get("ui") or {}).get("sections") or []:
    if x.get("icon") not in uic_names:
        bad.append("S3 ui.sections %s icon %r is not in the libs:ui-icons catalog — the island would draw the fallback" % (x.get("id"), x.get("icon")))
colors = set(re.findall(r'<color name="([\w]+)"', open(os.path.join(app, "app", "src", "main", "res", "values", "colors.xml"), encoding="utf-8").read()))
declared_colors = [("engine", e["id"], e.get("accent")) for e in S["engines"]]
declared_colors += [("vertical", v["id"], v.get("chart_color")) for v in S["verticals"] if v.get("analysis", "none") != "none"]
for kind, ident, name in declared_colors:
    if name not in colors:
        bad.append("S3 %s %s colour %r is not in colors.xml — it would draw the accent instead" % (kind, ident, name))

# S4
def branches(path, fn):
    t = code(path)
    m = re.search(r"fun %s\(.*?when \((\w+)\) \{(.*?)\n        else ->" % fn, t, re.S)
    return set(re.findall(r'^\s*"([\w-]+)" ->', m.group(2), re.M)) if m else set()
parsers = branches(cf("Listing.kt"), "parse")
used = {s["parser"] for s in S["sources"].values() if s.get("kind") == "api" and s.get("enabled") and s.get("parser")}
if not parsers:
    bad.append("S4 Parsers.parse has no dispatch this tester can read")
for p in sorted(used - parsers):
    bad.append("S4 a source uses parser %s, which Parsers.parse does not have" % p)
for p in sorted(parsers - used):
    bad.append("S4 Parsers.parse has parser %s, which no enabled source uses — dead parser" % p)
calcs = branches(os.path.join(core, "Calculators.kt"), "run")
declared_calcs = {k for k in S["calculators"] if not k.startswith("_")}
for c in sorted(declared_calcs - calcs):
    bad.append("S4 calculator %s is declared but Calculators.run does not compute it" % c)
for c in sorted(calcs - declared_calcs):
    bad.append("S4 Calculators.run computes %s, which no calculator declares — dead branch" % c)
sparsers = branches(cf("Market.kt"), "parse")
sused = {x["parser"] for k, x in S.get("series", {}).items() if not k.startswith("_")}
if not sparsers:
    bad.append("S4 Series.parse has no dispatch this tester can read")
for p in sorted(sused - sparsers):
    bad.append("S4 a series uses parser %s, which Series.parse does not have" % p)
for p in sorted(sparsers - sused):
    bad.append("S4 Series.parse has parser %s, which no series uses — dead parser" % p)

# S5
net = re.compile(r"java\.net\.|HttpURLConnection|okhttp3|\bSocket\(|\bURL\(")
for p in kts + cks:
    hit = net.search(code(p))
    if hit and os.path.relpath(p, core) != "Engine.kt":
        bad.append("S5 %s uses the network (%s) — core/Engine.kt UrlHttp is the only door" % (os.path.basename(p), hit.group(0)))
manifest = open(os.path.join(app, "app", "src", "main", "AndroidManifest.xml"), encoding="utf-8").read()
if "android.permission.INTERNET" not in manifest:
    bad.append("S5 the manifest does not declare INTERNET — no source could be read")

# S6
# #1801 the key is the AI-key owner engine's: nothing in this app reads it, the chat is relayed there.
holders = sorted(os.path.relpath(p, src) for p in kts if "revealAiKey" in code(p))
if holders:
    bad.append("S6 revealAiKey must be called by nothing in this app (the AI-key owner engine holds the key), found in %s" % holders)
if "DecisionsLink.relay(ctx, USE, ENDPOINT, body)" not in code(af("data", "Account.kt")):
    bad.append("S6 data/Account.kt does not relay the chat through the AI-key owner engine")
for rel in ("data/Account.kt", "data/SearchAi.kt"):
    t = code(os.path.join(src, rel))
    if re.search(r"\bLog\.[a-z]\(|println\(|printStackTrace", t):
        bad.append("S6 %s logs — the token must never reach logcat" % rel)
acct = code(af("data", "Account.kt"))
if re.search(r"SharedPreferences|getSharedPreferences|putString|writeText|FileOutputStream", acct):
    bad.append("S6 data/Account.kt stores something — the fleet Account is the token's only store")

# S7
api = code(os.path.join(src, "debugapi", "SearchDebugApi.kt"))
if "BuildConfig.DEBUG_API_GROUP" not in api:
    bad.append("S7 SearchDebugApi does not register under build.json::ui.debug_api.group")
for op in ("verticals", "query", "agents", "runs", "reports", "report", "cloud"):
    if not re.search(r'AppDebugServer\.Op\("%s"' % op, api) or not re.search(r'"%s" ->' % op, api):
        bad.append("S7 /api/<group>/%s is not both documented and answered" % op)
for op in ("calc", "analysis", "feed", "things"):
    if re.search(r'AppDebugServer\.Op\("%s"' % op, api) or re.search(r'"%s" ->' % op, api):
        bad.append("S7 /api/<group>/%s is back - the Calculators, Analysis, Feed and Things pages left with News, Shopping and Brokers (#1472)" % op)
if re.search(r'"state"', api):
    bad.append("S7 SearchDebugApi names an op state — that key is GET /api/state's (update-ack guard)")
if not bj.get("ui", {}).get("debug_api", {}).get("group"):
    bad.append("S7 build.json::ui.debug_api.group is missing")

# S8
mock = re.compile(r"placehold\.co|picsum\.photos|lorem ipsum|\bmock\w*", re.I)
for p in kts + cks:
    hit = mock.search(code(p))
    if hit:
        bad.append("S8 %s carries sample data (%s) — the shipped app shows real sources only" % (os.path.basename(p), hit.group(0)))
    if re.search(r"Color\(0x", code(p)):
        bad.append("S8 %s names a colour literal — colours are res/values/colors.xml" % os.path.basename(p))

# S9
ph = json.load(open(os.path.join(app, "app", "tools", "phosphor.json"), encoding="utf-8"))
listed = {"ph_" + n.replace("-", "_") for n in ph["regular"]} | {"ph_" + n.replace("-", "_") + "_fill" for n in ph["fill"]}
draw = os.path.join(app, "app", "src", "main", "res", "drawable")
on_disk = {f[:-4] for f in os.listdir(draw) if f.startswith("ph_") and f.endswith(".xml")}
for d in sorted(listed - on_disk):
    bad.append("S9 phosphor.json lists %s but res/drawable has no %s.xml — run app/tools/phosphor2vd.py" % (d, d))
for d in sorted(on_disk - listed):
    bad.append("S9 res/drawable/%s.xml is not in phosphor.json — an icon nothing regenerates" % d)
for d in sorted(on_disk):
    if "GENERATED by app/tools/phosphor2vd.py" not in open(os.path.join(draw, d + ".xml"), encoding="utf-8").read():
        bad.append("S9 res/drawable/%s.xml was not written by phosphor2vd.py — hand-drawn icons drift from the set" % d)
named = set()
for p in kts:
    named |= set(re.findall(r'"(ph_\w+)"', code(p)))
for d in sorted(named - on_disk):
    bad.append("S9 Kotlin draws R.drawable.%s, which phosphor.json does not generate" % d)

# S10 (#868: the app's chrome is its own glass theme and top bar, but its bottom nav and sub-page strips are the fleet's)
deps = bj["modules"]["app"]["depends_on"]
# #2502 libs:ui-kit is in the module graph for libs:git-ui (Me) only: the app itself neither depends on it nor imports it
if "libs:ui-kit" in deps or "project(':libs:ui-kit')" in open(os.path.join(app, "app", "build.gradle"), encoding="utf-8").read():
    bad.append("S10 build.json links libs:ui-kit — Cloud Search draws its own chrome from the owner's mockup")
if "libs:bottomnav" not in deps or "libs:bottomnav" not in bj["modules"]:
    bad.append("S10 build.json does not link libs:bottomnav — the bottom nav and sub-page strips are the fleet's")
for p in kts:
    hit = re.search(r"import com\.diegonmarcos\.superapp\.uikit\.", code(p))
    if hit:
        bad.append("S10 %s imports the fleet uikit — the app's own Glass.kt draws its chrome" % os.path.basename(p))
glass = code(af("ui", "Glass.kt"))
if re.search(r"fun\s+(BottomNav|SubNav)\b", glass):
    bad.append("S10 Glass.kt draws its own BottomNav/SubNav — the bar is libs:bottomnav's BottomNavIsland, the strip its PageTabs")
# #1161 the bar is libs:ui-nav-bars's NavBarBottomHost (the shared pattern, no variant), fed by the baked NavDecl.
if not re.search(r"NavBarBottomHost\(\s*entries = NAV\.islandEntries", shell):
    bad.append("S10 SearchShell does not draw NavBarBottomHost from the baked NavDecl (NAV.islandEntries)")
if re.search(r"\b(BottomNavIsland|SearchHtmlIsland)\s*\(", shell):
    bad.append("S10 SearchShell also draws BottomNavIsland / SearchHtmlIsland - one bar, the shared NavBarBottomHost")
if not re.search(r"NavBarTopFirstRowScaffold\(", shell) or "rememberAccountLauncher()" not in shell:
    bad.append("S10 SearchShell does not draw the shared first row (NavBarTopFirstRowScaffold) with Profile on the fleet Account launcher")
if "NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION, BuildConfig.UI_STYLE)" not in code(af("ui", "NavAndroid.kt")):
    bad.append("S10 SearchShell's NAV is not NavDecl.fromBuildConfig of the four baked fields")
if (bj.get("ui") or {}).get("style") not in (None, "", "fleet"):
    bad.append("S10 build.json ui.style is not fleet - Cloud Search wears the shared nav pattern (#1161), no variant")
vpages = code(af("ui", "VerticalPages.kt"))
if not re.search(r"NavBarTopSecondRow\(\s*pages = NAV\.section\(state\.sectionOf\(v\.id\)\)\?\.page\(v\.id\)", vpages):
    bad.append("S10 the vertical pages do not draw their sub-pages with NavBarTopSecondRow from the vertical's page in the NavDecl")
if not re.search(r"NavSectionLayout\(\s*section = decl,\s*selectedId = state\.vertical", shell) or not re.search(r"in state\.verticalSections -> VerticalsSection\(state, state\.section, v\)", shell):
    bad.append("S10 SearchShell does not draw Image's, Videos' and Media's verticals with NavSectionLayout from NAV.section(section)")
# #913b Chat holds Search and the fleet searches that were the Cloud page: its strip is NavBarTopSecondRow, its pages dispatch to CloudPage.
if not re.search(r"NavBarTopSecondRow\(\s*pages = NAV\.section\(\"chat\"\)", shell) or "else CloudPage(state, state.chatPage)" not in shell:
    bad.append("S10 SearchShell does not draw Chat's strip (Search + Apps, Messages, Code) with NavBarTopSecondRow and CloudPage")
cloudp = code(af("ui", "CloudPages.kt"))
for kind, fn in (("messages", "MessagesPage"), ("code", "CodePage")):
    if not re.search(r'"%s" -> %s\(state, cloud\)' % (kind, fn), cloudp):
        bad.append("S10 CloudPage does not open %s (%s) - a moved Cloud page is unreachable" % (kind, fn))
if not re.search(r"else -> AppsPage\(state, cloud\)", cloudp):
    bad.append("S10 CloudPage does not open apps (AppsPage) - a moved Cloud page is unreachable")
# #937 + #913b a query from outside lands on Chat > Search whatever page Chat was on.
ask = re.search(r"fun ask\(q: String, scope: CoroutineScope\) \{\s*openSection\(\"chat\"\)\s*chatPage = chatVertical", shell)
if not ask:
    bad.append("S10 SearchState.ask does not open Chat on Search (openSection(\"chat\"); chatPage = chatVertical)")
gradle = open(os.path.join(app, "app", "build.gradle"), encoding="utf-8").read()
for field in ("UI_BOTTOM_NAV", "UI_SECTIONS_B64", "UI_DEFAULT_SECTION", "UI_STYLE"):
    if field not in gradle:
        bad.append("S10 app/build.gradle does not bake %s" % field)
# #1472 the declaration: six island tabs, Scrappers, Research, CGC Search, Image, Videos, 3D Models, then the parked Search (id chat) and
# Media. Every vertical but the assistant is a page of Media; Search is AI Chat (the assistant vertical),
# Engines, Apps, Messages and Code; Research is Reports, Models and Agents (Agents, Runs, Templates, Settings one strip lower); CGC is
# Cloud CGC and Me CGC, one horizontal_two_rows group each. News, Shopping and Brokers do not exist (S16).
ui, vs = bj.get("ui") or {}, bj["search"]["verticals"]
secs = {x.get("id"): x for x in ui.get("sections") or []}
# #1472 the island is exactly the six tabs; chat and media stay declared as parked sections, off the island
if ui.get("bottom_nav") != ["scrapers", "cgc", "websearch", "media", "models3d"]:
    bad.append("S10 ui.bottom_nav is not scrapers, cgc, websearch, media, models3d")
if [x.get("id") for x in ui.get("sections") or []][:5] != ui.get("bottom_nav"):
    bad.append("S10 ui.sections do not start with the island's items, in order")
if [secs.get(i, {}).get("label") for i in ui.get("bottom_nav") or []] != ["Web KG Store", "Cloud CGC", "Search", "Media", "3D Models"]:
    bad.append("S10 the island's labels are not Web KG Store, Cloud CGC, Search, Media, 3D Models")
# #2502 Web KG Store is two rows: today's four pages, and Fetching, which the build fills from search.sources
wk = secs.get("scrapers") or {}
if wk.get("nav_mode") != "horizontal_two_rows" or [(g.get("id"), g.get("pages")) for g in wk.get("groups") or []] != [("scrappers", ["sitefiles", "apify", "cloudflare", "selfhosted"]), ("fetching", ["fetch_all"])]:
    bad.append("S10 ui.sections[scrapers] is not the two rows Scrappers and Fetching, Fetching with no hand-listed site")
if "def fetchSources = buildJson.search.sources.findAll" not in gradle:
    bad.append("S10 app/build.gradle does not build the Fetching pages from search.sources")
samples = bj.get("sample_pages", {}).get("pages") or {}
for sid, ids in (("scrapers", ["sitefiles", "apify", "cloudflare", "selfhosted"]), ("models3d", ["models3d"])):
    if [q.get("id") for q in (secs.get(sid) or {}).get("pages") or [] if q.get("id") != "fetch_all"] != ids:
        bad.append("S10 ui.sections[%s] pages are not %s" % (sid, ", ".join(ids)))
    for i in ids:
        if i == "selfhosted":
            continue   # #2502 generated from the container declarations, held below
        rows = (samples.get(i) or {}).get("rows") or []
        if not rows or not all(r.get("title") and r.get("meta") and r.get("badge") for r in rows):
            bad.append("S10 build.json::sample_pages[%s] has no complete title/meta/badge rows" % i)
# #2502 SelfHosted is the container declarations' own list, never rows typed here
if "selfhosted" in samples or "data/selfhosted.json" not in gradle:
    bad.append("S10 SelfHosted is not built from data/selfhosted.json")
hosted = json.load(open(os.path.join(app, "data", "selfhosted.json"), encoding="utf-8")).get("services") or []
if not {"cloudy-browser-headless", "steel-browser", "cloudy-browser-scrapper-api"} <= {x.get("service") for x in hosted} or not all(x.get(k) for x in hosted for k in ("title", "engine", "proxy", "stealth", "output")):
    bad.append("S10 data/selfhosted.json lost a declared service or one of its KG Store fields")
if "SAMPLE_PAGES_B64" not in gradle:
    bad.append("S10 app/build.gradle does not bake SAMPLE_PAGES_B64")
labels = {q["id"]: q["label"] for q in bj["search"]["subpages"]}
chat_v = [v for v in vs if any(kinds_.get(x) == "assistant" for x in v["subpages"])] if (kinds_ := {sp["id"]: sp["kind"] for sp in S["subpages"]}) else []
# #2502 the verticals an API page lists (media apart: those stay the Image, Videos and Media sections') are no section's page
api_only = {v for k, p in json.load(open(os.environ["KG_JSON"], encoding="utf-8"))["pages"].items() if k != "web_media" for v in p.get("verticals") or []}
rest_v = [v for v in vs if v not in chat_v and v["id"] not in not_shown and v["id"] not in api_only]
VSEC = ("media",)
vert_pages = [q for sid in VSEC for q in (secs.get(sid) or {}).get("pages") or []]
if sorted(q.get("id") for q in vert_pages) != sorted(v["id"] for v in rest_v):
    bad.append("S10 ui.sections[media] pages are not search.verticals (less the assistant), each exactly once")
for sid in VSEC:
    if not (secs.get(sid) or {}).get("pages"):
        bad.append("S10 ui.sections[%s] has no vertical" % sid)
byid = {v["id"]: v for v in rest_v}
for q in vert_pages:
    v = byid.get(q.get("id"))
    if v is None:
        continue
    # a page's label is its own; a vertical with subpages says which
    if len(v["subpages"]) > 1:
        # #1199 a nav page id is unique in the app: "<vertical>-<subpage>" (jobs-listing), never the bare shared subpage id
        if [z.get("id") for z in q.get("pages") or []] != ["%s-%s" % (v["id"], x) for x in v["subpages"]]:
            bad.append("S10 ui.sections page %s subpages differ from search.verticals[%s]" % (q.get("id"), v["id"]))
        for z in q.get("pages") or []:
            if z.get("label") != labels.get(z.get("id")[len(v["id"]) + 1:]):
                bad.append("S10 ui.sections page %s/%s label differs from search.subpages" % (q.get("id"), z.get("id")))
    elif q.get("pages"):
        bad.append("S10 ui.sections page %s declares a second strip for a vertical with one subpage" % q.get("id"))
want_v = {"media": ["image", "video", "movies", "books"]}
for sid, ids in want_v.items():
    if [q.get("id") for q in (secs.get(sid) or {}).get("pages") or []] != ids:
        bad.append("S10 ui.sections[%s] pages are not %s" % (sid, ", ".join(ids)))
# CGC is a two-row section: every page in exactly one group
for sid, groups in (("cgc", [("cloud_cgc", ["cloud_semantic", "cloud_graph"]), ("me_cgc", ["me_semantic", "me_graph"]), ("repos", ["cgc_repos"])]),):
    sec_ = secs.get(sid) or {}
    if sec_.get("nav_mode") != "horizontal_two_rows":
        bad.append("S10 ui.sections[%s] is not horizontal_two_rows" % sid)
    if [(g.get("id"), g.get("pages")) for g in sec_.get("groups") or []] != groups:
        bad.append("S10 ui.sections[%s] groups are not %s" % (sid, [g[0] for g in groups]))
chat = secs.get("chat") or {}
cpages = [q.get("id") for q in chat.get("pages") or []]
if len(chat_v) != 1 or cpages[:1] != [chat_v[0]["id"]] or chat.get("icon") != chat_v[0].get("icon"):
    bad.append("S10 ui.sections[chat] does not open on the assistant vertical (its id and icon)")
if cpages[1:] != ["engines", "apps", "messages", "code"]:
    bad.append("S10 ui.sections[chat] pages after AI Chat are not engines, apps, messages, code")
rpages = (secs.get("research") or {}).get("pages") or []
if [q.get("id") for q in rpages] != ["reports", "models", "agenthub"]:
    bad.append("S10 ui.sections[research] pages are not reports, models, agenthub")
if [z.get("id") for q in rpages if q.get("id") == "agenthub" for z in q.get("pages") or []] != ["agents", "runs", "templates", "settings"]:
    bad.append("S10 ui.sections[research] agenthub pages are not agents, runs, templates, settings")
# field parity: every page (section/page[/sub]) of before Image and Videos merged into Media is still declared; only an owner removal shrinks this
PARITY = """scrapers/sitefiles scrapers/apify scrapers/cloudflare scrapers/selfhosted scrapers/fetch_all research/reports research/models research/agenthub research/agenthub/agents research/agenthub/runs research/agenthub/templates research/agenthub/settings cgc/cloud_semantic cgc/cloud_graph cgc/me_semantic cgc/me_graph cgc/cgc_repos media/image media/video models3d/models3d chat/search chat/engines chat/apps chat/messages chat/code media/movies media/books api/web_news api/web_media api/web_shopping api/web_realestate api/web_jobs api/web_business me/me_library cloud/app_binary cloud/app_debug cloud/app_mcp cloud/app_api_data cloud/app_api_debug cloud/repo_code cloud/repo_cgc cloud/repo_mcp cloud/repo_semantic cloud/repo_graph cloud/kg_ask cloud/kg_models cloud/kg_backend phone/phone_apps""".split()
def paths(pre, pages):
    for q in pages or []:
        yield pre + "/" + q.get("id", "")
        yield from paths(pre + "/" + q.get("id", ""), q.get("pages"))
have = {x for sid, x_ in secs.items() for x in paths(sid, x_.get("pages"))}
for gone_page in sorted(set(PARITY) - have):
    bad.append("S10 parity: page %s is lost" % gone_page)
if ui.get("default_section") != "scrapers":
    bad.append("S10 ui.default_section is not scrapers, the first tab")

# S17 (#2400) the Search tab: declared raised at the centre, its page and profile declared and baked, no host in any source
ws = bj.get("web_search") or {}
if [i for i, x in secs.items() if x.get("center_emphasis")] != ["websearch"]:
    bad.append("S17 the websearch section is not the one with center_emphasis")
if not str(ws.get("url", "")).startswith("https://") or ws.get("profile") != "search":
    bad.append("S17 build.json::web_search does not declare an https url and the search profile")
for field in ("WEB_SEARCH_URL", "WEB_SEARCH_PROFILE"):
    if field not in gradle:
        bad.append("S17 app/build.gradle does not bake %s" % field)
host = str(ws.get("url", "")).split("//")[-1].split("/")[0]
for p in kts:
    if host and host in code(p):
        bad.append("S17 %s spells the search host: it comes from build.json::web_search" % os.path.basename(p))

# S14 (#1184, #1197) the code indexes: data, declared services, honest, no host in the sources
acct = json.load(open(os.environ["ACCT_JSON"], encoding="utf-8"))["fleet_endpoints"]["services"]
fsvc = {x["id"]: x for x in acct}
cg = S.get("cgc") or {}
ixs = cg.get("indexes") or []
if [x.get("id") for x in ixs] != ["cgc", "mecgc"]:
    bad.append("S14 search.cgc.indexes are not the cgc and mecgc indexes")
cgc_pages = {q.get("id") for q in (secs.get("cgc") or {}).get("pages") or []}
for x in ixs:
    if {x.get("semantic_page"), x.get("graph_page")} - cgc_pages or x.get("semantic_page") == x.get("graph_page"):
        bad.append("S14 search.cgc index %s names semantic_page / graph_page that ui.sections[cgc] does not hold" % x.get("id"))
for x in ixs:
    sv = fsvc.get(x.get("service"))
    if sv is None:
        bad.append("S14 search.cgc index %s names service %s, which fleet_endpoints does not declare" % (x.get("id"), x.get("service")))
    elif x.get("needs_account") and (sv.get("policy") != "mesh_only" or sv.get("public_domain")):
        bad.append("S14 the private index %s is not mesh_only without a public address in fleet_endpoints" % x.get("id"))
    if x.get("id") == "mecgc" and not x.get("needs_account"):
        bad.append("S14 the private index mecgc does not wait for the Cloud Account sign-in")
if len(ixs) == 2 and set(ixs[0].get("repos") or []) & set(ixs[1].get("repos") or []):
    bad.append("S14 a repository is in both the public and the private index")
if "FLEET_ENDPOINTS_B64" not in gradle:
    bad.append("S14 app/build.gradle does not bake FLEET_ENDPOINTS_B64")
if not all(re.search(r'"%s" -> %s\(state\)' % (k, f), shell) for k, f in (("research", "ResearchSection"), ("cgc", "CgcSection"))):
    bad.append("S14 SearchShell does not dispatch Research and the CGC section")
fcalls = code(af("data", "FleetCalls.kt"))
if "Cgc.SEARCH_TOOL" not in fcalls or "Cgc.GRAPH_TOOL" not in fcalls:
    bad.append("S14 FleetCalls does not call both tools (Semantic and Graph RAG)")
if "if (ix.needsAccount && token == null)" not in fcalls:
    bad.append("S14 FleetCalls does not hold the private index behind the Account sign-in")
nsc = json.load(open(os.environ["NSC_JSON"], encoding="utf-8"))["apps"]
mine = [a for a in nsc if a["nsc"].startswith("ac_cloud-search/")]
if not mine or not {"cgc-pub-mcp", "cgc-pvt-mcp", "browser-headless", "scrapper-api", "steel-browser", "ai-gateway", "embeddings-api", "c3-infra-api", "cloud-me-api", "c3-public-api"} == set(mine[0]["services"]):
    bad.append("S14 fleet-nsc.json does not list Cloud Search with exactly its two code indexes, three SelfHosted services and the Cloud pages' five")
if "android:networkSecurityConfig=\"@xml/network_security_config\"" not in open(os.path.join(app, "app/src/main/AndroidManifest.xml"), encoding="utf-8").read():
    bad.append("S14 the manifest does not point at the generated network security config")
for rel in ("core/Cgc.kt", "core/Endpoints.kt", "app/data/FleetCalls.kt", "app/ui/CgcPages.kt"):
    path = cf(rel[5:]) if rel.startswith("core/") else af(*rel[4:].split("/"))
    t = code(path) if os.path.isfile(path) else ""
    if not t:
        bad.append("S14 %s is missing" % rel)
    elif re.search(r"[a-z0-9-]+\.(mesh\.)?diegonmarcos\.com", t):
        bad.append("S14 %s spells a fleet host: the address comes from fleet_endpoints" % rel)
    elif rel.startswith("app/ui/") and re.search(r"verticalScroll\(|rememberScrollState\(\)\)\.verticalScroll", t):
        bad.append("S14 %s nests a verticalScroll in a page that scrolls" % rel)
    elif rel.startswith("app/ui/") and "LazyColumn(" not in t:
        bad.append("S14 %s has no LazyColumn: the page must be the one scroller the shared collapse reads" % rel)

# S15 (#1197) Search > Engines is declared data the shell draws, honest and real: every major engine is an
# https URL with {q}; the media sources are
# real keyless APIs (https, a parser, a search term required) and say so in their terms; the shell opens Engines and the feed pages.
engines_major = S.get("engines_major") or []
if len(engines_major) < 6:
    bad.append("S15 search.engines_major declares fewer than six engines")
for e in engines_major:
    if not str(e.get("url", "")).startswith("https://") or "{q}" not in e.get("url", ""):
        bad.append("S15 major engine %s has no https url with {q}" % e.get("id"))
for must in ("google", "bing", "duckduckgo", "brave", "qwant", "kagi", "perplexity"):
    if must not in [e.get("id") for e in engines_major]:
        bad.append("S15 search.engines_major does not declare %s" % must)
for v in vs:
    if v["id"] in ("image", "video", "movies", "books"):
        for sid in v["sources"]:
            src_ = S["sources"][sid]
            if src_.get("kind") != "api" or not src_.get("enabled") or not str(src_.get("url", "")).startswith("https://") or not src_.get("query_required") or not src_.get("terms"):
                bad.append("S15 media source %s is not an enabled keyless https api that needs a search term and states its terms" % sid)
if 'state.chatPage == "engines") EnginesPage(state)' not in shell:
    bad.append("S15 SearchShell does not open the Engines page")

# S11
res = os.path.join(app, "app", "src", "main", "res")
try:
    import importlib.util
    spec_ = importlib.util.spec_from_file_location("phosphor2vd", os.path.join(app, "app", "tools", "phosphor2vd.py"))
    gen_ = importlib.util.module_from_spec(spec_)
    spec_.loader.exec_module(gen_)
    want_files = gen_.launcher_files(res, ph)
except Exception as e:  # a missing glyph, colour or key is a red, not a crash
    want_files = {}
    bad.append("S11 phosphor2vd.py cannot make the launcher icon from phosphor.json::launcher: %r" % e)
for rel, text in sorted(want_files.items()):
    p = os.path.join(res, rel)
    if not os.path.isfile(p) or open(p, encoding="utf-8").read() != text:
        bad.append("S11 res/%s is not what phosphor2vd.py makes of phosphor.json::launcher — run `python3 app/tools/phosphor2vd.py --launcher`, never edit it" % rel)
for icon in ("ic_launcher.xml", "ic_launcher_round.xml"):
    x = open(os.path.join(res, "mipmap-anydpi-v26", icon), encoding="utf-8").read()
    for layer in ('<foreground android:drawable="@drawable/ic_launcher_foreground"', '<monochrome android:drawable="@drawable/ic_launcher_monochrome"'):
        if layer not in x:
            bad.append("S11 mipmap-anydpi-v26/%s lacks %s" % (icon, layer.split()[0][1:]))

# S12
kinds = {sp["id"]: sp["kind"] for sp in S["subpages"]}
holders = [v for v in S["verticals"] if any(kinds.get(x) == "assistant" for x in v["subpages"])]
if len(holders) != 1:
    bad.append("S12 %d verticals hold the assistant subpage — the Search tab is exactly one" % len(holders))
for v in holders:
    if len(v["subpages"]) != 1:
        bad.append("S12 vertical %s declares subpages %s — the Search tab is ONE page (engines + chat), not a split" % (v["id"], v["subpages"]))
ap = code(af("ui", "AssistantPages.kt"))
lp = code(os.path.join(splib, "src", "commonMain", "kotlin", "com", "diegonmarcos", "superapp", "ai", "AiPage.kt"))
host = code(af("data", "SearchAi.kt"))
def body(fn, text):
    m = re.search(r"fun %s\(.*?\n\}" % fn, text, re.S)
    return m.group(0) if m else ""
shared, welcome = body("AiChatPage", lp), body("Welcome", lp)
# the page is SearchAssistant.Page, a member: its body ends at the class's indentation
page_ = re.search(r"fun Page\(v: SearchConfig\.Vertical\).*?\n    \}", ap, re.S)
page = page_.group(0) if page_ else ""
if "AiChatPage(" not in page:
    bad.append("S12 AssistantPage does not draw libs:ai's AiChatPage")
if not re.search(r"engines = state\.cfg\.engines\.map", page) or "Templates.fill(" not in page:
    bad.append("S12 AssistantPage does not hand the page every declared engine, filled by Templates.fill")
for call in ("Welcome(", "Conversation(", "Composer("):
    if call not in shared:
        bad.append("S12 AiChatPage does not draw %s) — both halves of the Search tab live in the one page" % call[:-1])
if not re.search(r"engines\.forEachIndexed", welcome) or "host::openUrl" not in welcome:
    bad.append("S12 Welcome does not draw a box per declared engine opening its results through the host")
if not re.search(r"opener = \{ Browser\.open\(s\.app, it\) \}", host):
    bad.append("S12 SearchAi does not open a result in cloud-browser (Browser.open)")
ui_test = open(os.path.join(app, "app", "src", "test", "java", "com", "diegonmarcos", "cloudsearch", "SearchShellTest.kt"), encoding="utf-8").read()
if not re.search(r"@Test fun theSearchTabIsOnePageWithTheEnginesAndTheChat\(\)", ui_test) \
        or 'hasAnyAncestor(hasTestTag(Tags.page("assistant")))' not in ui_test:
    bad.append("S12 SearchShellTest lost theSearchTabIsOnePageWithTheEnginesAndTheChat, the UI test of the one page")

# S16 (#1472, partly reversed by #2502) the News, Shopping and Brokers SECTIONS, with their analysis, feed, calculator and Things
# screens, cannot come back: no section, island item, page kind, menu entry,
# debug route, deep link, location permission or string of theirs. Their verticals are listed again, by the API section's pages.
GONE = ("news", "shopping", "brokers")
for sid in GONE:
    if sid in secs or sid in (ui.get("bottom_nav") or []):
        bad.append("S16 ui.bottom_nav or ui.sections names %s - News, Shopping and Brokers are removed" % sid)
# #2502 owner direction reverses #1472 for the verticals: the ten are listed by the pages of the parked API section (dataset kg),
# one page each, and by no other section; only the analysis, feed, calculator and Things screens stay excluded.
BACK = {"web_realestate": ["house", "commercial"], "web_jobs": ["jobs"], "web_shopping": ["groceries", "electronics", "clothing", "things"],
        "web_business": ["business", "suppliers", "services"], "web_media": ["image", "video", "movies", "books"]}
ns = ui.get("not_shown") or {}
if ns.get("verticals") != []:
    bad.append("S16 ui.not_shown.verticals is not empty - every vertical is shown again (#2502)")
if ns.get("subpages") != ["analysis", "feed", "calculators", "things"]:
    bad.append("S16 ui.not_shown.subpages is not analysis, feed, calculators, things")
kg = json.load(open(os.environ["KG_JSON"], encoding="utf-8"))["pages"]
if {k: p.get("verticals") for k, p in kg.items() if p.get("kind") == "verticals"} != BACK:
    bad.append("S16 the API pages do not list exactly the declared verticals (web_media, web_shopping, web_realestate, web_jobs, web_business)")
if [q.get("id") for q in (secs.get("api") or {}).get("pages") or []] != ["web_news", "web_media", "web_shopping", "web_realestate", "web_jobs", "web_business"]:
    bad.append("S16 the API section is not News, Media, Shopping, Real Estate, Jobs, Business")
hidden = {v for k, l in BACK.items() if k != "web_media" for v in l}
placed = {q.get("id") for x in ui.get("sections") or [] for q in x.get("pages") or []}
for v in hidden & placed:
    bad.append("S16 vertical %s is in a ui.sections page - it is listed by its API page only" % v)
for v in S["verticals"]:
    if v["id"] not in hidden and v["id"] not in placed and not any(kinds_.get(x) == "assistant" for x in v["subpages"]):
        bad.append("S16 vertical %s is neither shown by a section nor listed by an API page" % v["id"])
if "shownVerticals" not in shell or not re.search(r"state\.shownVerticals\.forEach \{ v ->\s*MenuItem\(v\.title, Tags\.drawer", shell):
    bad.append("S16 the categories menu does not list shownVerticals only - a removed vertical would open from the menu")
if not re.search(r"v !in shown", api):
    bad.append("S16 the debug routes answer a vertical this app does not show")
for rel in ("data/Locator.kt", "data/ThingsArea.kt", "ui/ThingsPage.kt"):
    if os.path.exists(os.path.join(src, rel)):
        bad.append("S16 %s is back - it served News, Shopping or Brokers alone" % rel)
allapp = "\n".join(code(p) for p in kts)
for sym in ("NewsSection", "FeedPage", "ThingsPage", "CalculatorsPage", "AnalysisPage", "ThingsEngine", "Locator.", "ResearchConfig", "openAgent(\"", "agentLink"):
    if sym in allapp:
        bad.append("S16 the app code names %s - News, Shopping and Brokers are removed from it" % sym)
if re.search(r'ACCESS_(COARSE|FINE|BACKGROUND)_LOCATION', open(os.path.join(app, "app", "src", "main", "AndroidManifest.xml"), encoding="utf-8").read()):
    bad.append("S16 the manifest declares a location permission - only the Things comparison used it")
if (bj.get("perms") or {}).get("needs"):
    bad.append("S16 build.json::perms.needs is not empty - the app needs no grant since the Things comparison left")
strings = open(os.path.join(app, "app", "src", "main", "res", "values", "strings.xml"), encoding="utf-8").read()
if re.search(r'name="(things_|newsfeed_|research_)', strings):
    bad.append("S16 strings.xml still carries Things, News feed or Research news strings")
nsc_search = [a for a in json.load(open(os.environ["NSC_JSON"], encoding="utf-8"))["apps"] if a["nsc"].startswith("ac_cloud-search/")]
if nsc_search and "news" in nsc_search[0]["services"]:
    bad.append("S16 fleet-nsc.json still lists the news service for Cloud Search")
if re.search(r'search\??\.(research|news)', gradle):
    bad.append("S16 app/build.gradle still reads search.research / news")

for b in bad:
    print("  FAIL  " + b)
sys.exit(1 if bad else 0)
PY

FAILURES=0
echo "── S2-S16 against the tree ──"
UIC="$APP/../ab_cloud-libs-shared/libs/ui-icons/src/commonMain/kotlin/com/diegonmarcos/superapp/uiicons/UiIcons.kt"
if python3 "$CHECK" "$APP" "$LIB" "$UIC"; then echo "  PASS  S2-S16"; else FAILURES=$((FAILURES + 1)); fi

# ── mutations: each must go red, for the right reason ─────────────────────────
WORK="$(mktemp -d)"
mutate() {  # name, file (relative to the app), python expression over s, expected message fragment
    local name="$1" rel="$2" expr="$3" want="$4" copy="$WORK/$1"
    mkdir -p "$copy"
    cp -r "$APP/build.json" "$APP/app" "$APP/core" "$APP/data" "$copy/"
    cp -r "$LIB" "$copy/ai"
    case "$rel" in
        "$J"/*) for root in "$J" "$S" "${S/commonMain/assistant}" "${S/commonMain/androidMain}"; do
                    [ -f "$copy/$root/${rel#"$J"/}" ] && { rel="$root/${rel#"$J"/}"; break; }
                done ;;
    esac
    if ! python3 - "$copy/$rel" "$expr" <<'PY'
import sys
p, expr = sys.argv[1], sys.argv[2]
s = open(p, encoding="utf-8").read()
t = eval(expr)
if t == s:
    sys.exit(1)
open(p, "w", encoding="utf-8").write(t)
PY
    then echo "  VOID  MUT $name: the edit did not land — the mutation targets text that moved"; FAILURES=$((FAILURES + 1)); return; fi
    local out
    out="$(python3 "$CHECK" "$copy" "$copy/ai" "$UIC" 2>&1)"
    if [ $? -eq 0 ]; then
        echo "  FAIL  MUT $name: the check passed a broken tree"; FAILURES=$((FAILURES + 1))
    elif [[ "$out" != *"$want"* ]]; then
        echo "  FAIL  MUT $name: red for the wrong reason: $out"; FAILURES=$((FAILURES + 1))
    else
        echo "  PASS  MUT $name"
    fi
}
J="$K"
mutate pap-hand-edited "$M/tax/Lohnsteuer2026.kt" 's.replace("GFB = bd(12348)", "GFB = bd(12000)")' "S1 tax/Lohnsteuer2026.kt differs"
mutate pap-xml-changed core/pap/Lohnsteuer2026.xml 's.replace("BigDecimal.valueOf(20350)", "BigDecimal.valueOf(20000)")' "S1 tax/Lohnsteuer2026.kt differs"
mutate subpage-undeclared build.json 's.replace("\"listing\",\n          \"analysis\",", "\"listing\",\n          \"analysiz\",")' "names subpage analysiz"
mutate calc-icon-misspelt build.json 's.replace("\"icon\": \"wallet\"", "\"icon\": \"walet\"")' "S3 calculator max_rent icon"
mutate chart-colour-missing app/src/main/res/values/colors.xml 's.replace("<color name=\"chart_jobs\">", "<color name=\"chart_job\">")' "S3 vertical jobs colour"
mutate series-parser-missing "$C/Market.kt" 's.replace("\"jsonstat\" -> jsonStat(body)", "")' "S4 a series uses parser jsonstat"
mutate dead-series-parser "$C/Market.kt" 's.replace("\"sdmx_json\" -> sdmxJson(body)", "\"sdmx_json\" -> sdmxJson(body)\n        \"csv\" -> sdmxJson(body)")' "S4 Series.parse has parser csv"
mutate calc-missing "$M/Calculators.kt" 's.replace("\"max_rent\" -> Result(", "\"max_rentx\" -> Result(")' "S4 calculator max_rent is declared"
mutate kind-without-page "$J/ui/SearchShell.kt" 's.replace("\"listing\" -> ListingPage(v)", "")' "S2 subpage kind listing is declared"
mutate dead-page "$J/ui/SearchShell.kt" 's.replace("\"assistant\" -> LocalState.current.assistant.Page(v)", "\"assistant\" -> LocalState.current.assistant.Page(v)\n            \"atlas\" -> LocalState.current.assistant.Page(v)")' "S2 SearchShell draws kind atlas"
mutate icon-misspelt build.json 's.replace("\"icon\": \"globe\"", "\"icon\": \"globz\"")' "S3 vertical image icon"
mutate engine-icon-misspelt build.json 's.replace("\"icon\": \"bird\"", "\"icon\": \"birb\"")' "S3 engine duckduckgo icon"
mutate accent-missing build.json 's.replace("\"accent\": \"engine_brave\"", "\"accent\": \"engine_bravo\"")' "S3 engine brave colour"
mutate phosphor-unlisted app/tools/phosphor.json 's.replace("\"warning\", ", "")' "S9 res/drawable/ph_warning.xml is not in phosphor.json"
mutate phosphor-listed-missing app/tools/phosphor.json 's.replace("\"wallet\",", "\"wallet\", \"rocket\",")' "S9 phosphor.json lists ph_rocket"
mutate hand-drawn-icon app/src/main/res/drawable/ph_x.xml 's.replace("GENERATED by app/tools/phosphor2vd.py", "drawn by hand")' "S9 res/drawable/ph_x.xml was not written"
mutate icon-not-generated "$J/ui/SearchShell.kt" 's.replace("\"ph_caret_down\"", "\"ph_caret_up\"")' "S9 Kotlin draws R.drawable.ph_caret_up"
mutate fleet-nav-unlinked build.json 's.replace("\"libs:decisions-link\",\n        \"libs:bottomnav\",", "\"libs:decisions-link\",")' "S10 build.json does not link libs:bottomnav"
mutate fleet-kit-linked build.json 's.replace("\"libs:decisions-link\",\n        \"libs:bottomnav\",", "\"libs:decisions-link\",\n        \"libs:bottomnav\",\n        \"libs:ui-kit\",")' "S10 build.json links libs:ui-kit"
mutate fleet-kit-imported "$J/ui/SearchTheme.kt" 's.replace("import androidx.compose.runtime.Composable\n", "import androidx.compose.runtime.Composable\nimport com.diegonmarcos.superapp.uikit.KitCard\n")' "S10 SearchTheme.kt imports the fleet uikit"
mutate own-nav-back "$J/ui/Glass.kt" 's + "\n@androidx.compose.runtime.Composable\nfun BottomNav() {}\n"' "S10 Glass.kt draws its own BottomNav/SubNav"
mutate island-dropped "$J/ui/SearchShell.kt" 's.replace("NavBarBottomHost(\n                    entries = NAV.islandEntries", "NavRail(\n                    entries = NAV.islandEntries")' "S10 SearchShell does not draw NavBarBottomHost"
mutate fleet-island-back "$J/ui/SearchShell.kt" 's + "\nfun again() { BottomNavIsland(entries = e, selectedId = null, onSelect = {}) }\n"' "S10 SearchShell also draws BottomNavIsland"
mutate style-undeclared build.json 's.replace("\"default_section\": \"scrapers\"", "\"style\": \"search-html\",\n    \"default_section\": \"scrapers\"")' "S10 build.json ui.style is not fleet"
mutate style-not-baked app/build.gradle 's.replace("\"UI_STYLE\"", "\"UI_STYL\"")' "S10 app/build.gradle does not bake UI_STYLE"
mutate strip-dropped "$J/ui/VerticalPages.kt" 's.replace("NavBarTopSecondRow(\n                pages = NAV.section(state.sectionOf", "SubNav(\n                pages = NAV.section(state.sectionOf")' "S10 the vertical pages do not draw their sub-pages with NavBarTopSecondRow"
mutate web-strip-dropped "$J/ui/SearchShell.kt" 's.replace("NavSectionLayout(\n        section = decl,\n        selectedId = state.vertical", "SubNav(\n        section = decl,\n        selectedId = state.vertical")' "S10 SearchShell does not draw Image's, Videos'"
mutate chat-strip-dropped "$J/ui/SearchShell.kt" 's.replace("NavBarTopSecondRow(\n                pages = NAV.section(\"chat\")", "SubNav(\n                pages = NAV.section(\"chat\")")' "S10 SearchShell does not draw Chat's strip"
mutate cloud-page-unreachable "$J/ui/SearchShell.kt" 's.replace("else CloudPage(state, state.chatPage)", "else Unit")' "S10 SearchShell does not draw Chat's strip"
mutate messages-unreachable "$J/ui/CloudPages.kt" 's.replace("\"messages\" -> MessagesPage(state, cloud)", "\"messagez\" -> MessagesPage(state, cloud)")' "S10 CloudPage does not open messages"
mutate ask-lands-elsewhere "$J/ui/SearchShell.kt" 's.replace("openSection(\"chat\")\n        chatPage = chatVertical", "openSection(\"chat\")")' "S10 SearchState.ask does not open Chat on Search"
mutate vertical-in-both build.json 's.replace("\"id\": \"books\",\n            \"label\": \"Books\",\n            \"icon\": \"menu_book\"\n          }", "\"id\": \"books\",\n            \"label\": \"Books\",\n            \"icon\": \"menu_book\"\n          },\n          {\n            \"id\": \"image\",\n            \"label\": \"Image\"\n          }")' "S10 ui.sections[media] pages are not search.verticals"
mutate chat-section-dropped build.json 's.replace("\"id\": \"chat\",\n        \"label\": \"Search\"", "\"id\": \"chats\",\n        \"label\": \"Search\"")' "S10 ui.sections[chat] does not open on the assistant vertical"
mutate section-icon-misspelt build.json 's.replace("\"icon\": \"reports\"", "\"icon\": \"reportz\"", 1)' "S3 ui.sections research icon"
mutate agents-page-dropped build.json 's.replace("\"id\": \"runs\",", "\"id\": \"run\",", 1)' "S10 ui.sections[research] agenthub pages are not agents, runs, templates, settings"
mutate cloud-pages-reordered build.json 's.replace("\"id\": \"apps\",\n            \"label\": \"Apps\"", "\"id\": \"appz\",\n            \"label\": \"Apps\"")' "S10 ui.sections[chat] pages after AI Chat"
mutate agents-debug-op-dropped "$J/debugapi/SearchDebugApi.kt" 's.replace("\"runs\" -> runs(", "\"runz\" -> runs(")' "S7 /api/<group>/runs"
mutate nav-not-baked app/build.gradle 's.replace("\"UI_SECTIONS_B64\"", "\"UI_SECTIONS\"")' "S10 app/build.gradle does not bake UI_SECTIONS_B64"
mutate section-reordered build.json 's.replace("\"bottom_nav\": [\n      \"scrapers\",\n      \"cgc\",", "\"bottom_nav\": [\n      \"cgc\",\n      \"scrapers\",")' "S10 ui.bottom_nav is not scrapers, cgc, websearch, media, models3d"
mutate parity-image-lost build.json 's.replace("\"id\": \"image\",\n            \"label\": \"Image\"", "\"id\": \"imagez\",\n            \"label\": \"Image\"")' "S10 parity: page media/image is lost"
mutate parity-agents-lost build.json 's.replace("\"id\": \"templates\"", "\"id\": \"templatez\"")' "S10 parity: page research/agenthub/templates is lost"
mutate parser-missing "$C/Listing.kt" 's.replace("\"tvmaze\" -> tvmaze(body, source)", "")' "S4 a source uses parser tvmaze"
mutate dead-parser "$C/Listing.kt" 's.replace("\"tvmaze\" -> tvmaze(body, source)", "\"tvmaze\" -> tvmaze(body, source)\n        \"immo\" -> tvmaze(body, source)")' "S4 Parsers.parse has parser immo"
mutate app-online "$J/ui/VerticalPages.kt" 's + "\nprivate val u = java.net.URL(\"https://example.org\")\n"' "S5 VerticalPages.kt uses the network"
mutate core-online "$C/Chat.kt" 's + "\nprivate fun leak() = java.net.Socket(\"x\", 1)\n"' "S5 Chat.kt uses the network"
mutate no-internet app/src/main/AndroidManifest.xml 's.replace("<uses-permission android:name=\"android.permission.INTERNET\" />", "")' "S5 the manifest does not declare INTERNET"
mutate token-second-door "$J/data/SearchAi.kt" 's + "\nprivate fun peek(c: com.diegonmarcos.superapp.texttools.TextToolsClient) = c.revealAiKey(\"openrouter\")\n"' "S6 revealAiKey must be called by nothing in this app"
mutate token-logged "$J/data/Account.kt" 's.replace("val k = DecisionsLink.keys(ctx)", "val k = DecisionsLink.keys(ctx)\n        android.util.Log.d(\"acct\", k.toString())")' "S6 data/Account.kt logs"
mutate token-stored "$J/data/Account.kt" 's.replace("val k = DecisionsLink.keys(ctx)", "val k = DecisionsLink.keys(ctx)\n        ctx.getSharedPreferences(\"x\", 0).edit().putString(\"t\", k.toString()).apply()")' "S6 data/Account.kt stores something"
mutate chat-not-relayed "$J/data/Account.kt" 's.replace("DecisionsLink.relay(ctx, USE, ENDPOINT, body)", "DecisionsLink.relay(ctx, USE, \"x\", body)")' "S6 data/Account.kt does not relay the chat"
mutate debug-op-dropped "$J/debugapi/SearchDebugApi.kt" 's.replace("\"query\" -> query(Services.get(app), q).toString()", "")' "S7 /api/<group>/query"
mutate debug-op-state "$J/debugapi/SearchDebugApi.kt" 's.replace("\"verticals\" -> verticals(", "\"state\" -> verticals(")' "S7 SearchDebugApi names an op state"
mutate mock-shipped "$J/ui/VerticalPages.kt" 's + "\nprivate val mockData = listOf(\"Modern Loft in Downtown\")\n"' "S8 VerticalPages.kt carries sample data"
mutate placeholder-image "$C/Listing.kt" 's + "\nprivate const val IMG = \"https://placehold.co/400x200\"\n"' "S8 Listing.kt carries sample data"
mutate colour-literal "$J/ui/SearchTheme.kt" 's + "\nprivate val x = androidx.compose.ui.graphics.Color(0xFF000000)\n"' "S8 SearchTheme.kt names a colour literal"

mutate launcher-hand-edited app/src/main/res/drawable/ic_launcher_foreground.xml 's.replace("#FFFF416C", "#FFFF0000")' "S11 res/drawable/ic_launcher_foreground.xml is not what"
mutate launcher-icon-changed app/tools/phosphor.json 's.replace("\"icon\": \"shooting-star\"", "\"icon\": \"robot\"")' "S11 res/drawable/ic_launcher_foreground.xml is not what"
mutate launcher-colour-moved app/src/main/res/values/colors.xml 's.replace("<color name=\"ai_nav_2\">#FF8A2387", "<color name=\"ai_nav_2\">#FF8A2388")' "S11 res/drawable/ic_launcher_foreground.xml is not what"
mutate launcher-glyph-missing app/tools/phosphor.json 's.replace("\"icon\": \"shooting-star\"", "\"icon\": \"comet\"")' "S11 phosphor2vd.py cannot make the launcher icon"
mutate monochrome-dropped app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml 's.replace("    <monochrome android:drawable=\"@drawable/ic_launcher_monochrome\" />\n", "")' "S11 mipmap-anydpi-v26/ic_launcher_round.xml lacks monochrome"
mutate search-split build.json 's.replace("\"subpages\": [\n          \"assistant\"\n        ]", "\"subpages\": [\n          \"assistant\",\n          \"listing\"\n        ]")' "S12 vertical search declares subpages"
SP=ai/src/commonMain/kotlin/com/diegonmarcos/superapp/ai
mutate chat-moved-out "$SP/AiPage.kt" 's.replace("        Composer(\n            chat, theme", "        NoBar(\n            chat, theme")' "S12 AiChatPage does not draw Composer"
mutate engines-moved-out "$SP/AiPage.kt" 's.replace("if (chat.session.messages.isEmpty() && !chat.sending) Welcome(", "if (chat.session.messages.isEmpty() && !chat.sending) Unit; if (false) Wx(")' "S12 AiChatPage does not draw Welcome"
mutate engine-boxes-dropped "$SP/AiPage.kt" 's.replace("engines.forEachIndexed", "emptyList<AiEngine>().forEachIndexed")' "S12 Welcome does not draw a box per declared engine"
mutate page-not-shared "$J/ui/AssistantPages.kt" 's.replace("    AiChatPage(\n", "    OwnPage(\n")' "S12 AssistantPage does not draw libs:ai"
mutate engines-not-handed "$J/ui/AssistantPages.kt" 's.replace("engines = state.cfg.engines.map", "engines = emptyList<SearchConfig.Engine>().map")' "S12 AssistantPage does not hand the page every declared engine"
mutate result-not-in-browser "$J/data/SearchAi.kt" 's.replace("opener = { Browser.open(s.app, it) }", "opener = { println(it) }")' "S12 SearchAi does not open"
mutate one-page-test-dropped app/src/test/java/com/diegonmarcos/cloudsearch/SearchShellTest.kt 's.replace("fun theSearchTabIsOnePageWithTheEnginesAndTheChat()", "fun theSearchTabComposes()")' "S12 SearchShellTest lost"


mutate calculators-page-back "$J/ui/VerticalPages.kt" 's + "\nfun CalculatorsPage() {}\n"' "S16 the app code names CalculatorsPage"
mutate things-page-back "$J/ui/SearchShell.kt" 's + "\nfun ThingsPage() {}\n"' "S16 the app code names ThingsPage"
mutate locator-back "$J/data/Account.kt" 's + "\nprivate val l = Locator.reader\n"' "S16 the app code names Locator."
mutate news-section-back "$J/ui/FeedPages.kt" 's + "\n@androidx.compose.runtime.Composable\nfun NewsSection() {}\n"' "S16 the app code names NewsSection"
mutate categories-unfiltered "$J/ui/SearchShell.kt" 's.replace("state.shownVerticals.forEach { v ->", "state.cfg.verticals.forEach { v ->")' "S16 the categories menu does not list shownVerticals only"
mutate debug-unfiltered "$J/debugapi/SearchDebugApi.kt" 's.replace("if (v !in shown)", "if (false)")' "S16 the debug routes answer a vertical this app does not show"
mutate hidden-vertical-placed build.json 's.replace("\"id\": \"books\",\n            \"label\": \"Books\",\n            \"icon\": \"menu_book\"\n          }", "\"id\": \"books\",\n            \"label\": \"Books\",\n            \"icon\": \"menu_book\"\n          },\n          {\n            \"id\": \"jobs\",\n            \"label\": \"Jobs\",\n            \"icon\": \"work\"\n          }")' "S16 vertical jobs is in a ui.sections page - it is listed by its API page only"
mutate shopping-back build.json 's.replace("\"bottom_nav\": [\n      \"scrapers\",", "\"bottom_nav\": [\n      \"shopping\",\n      \"scrapers\",")' "S10 ui.bottom_nav is not scrapers"
mutate location-permission-back app/src/main/AndroidManifest.xml 's.replace("<queries>", "<uses-permission android:name=\"android.permission.ACCESS_COARSE_LOCATION\" />\n    <queries>", 1)' "S16 the manifest declares a location permission"
mutate perms-need-back build.json 's.replace("\"needs\": []", "\"needs\": [\"coarse_location\"]", 1)' "S16 build.json::perms.needs is not empty"
mutate things-string-back app/src/main/res/values/strings.xml 's.replace("</resources>", "    <string name=\"things_blurb\">x</string>\n</resources>")' "S16 strings.xml still carries Things"
mutate debug-things-back "$J/debugapi/SearchDebugApi.kt" 's.replace("AppDebugServer.Op(\"query\"", "AppDebugServer.Op(\"things\", \"\", \"x\"),\n                AppDebugServer.Op(\"query\"", 1)' "S7 /api/<group>/things is back"
mutate vertical-hidden-again build.json 's.replace("\"verticals\": [],", "\"verticals\": [\"jobs\"],", 1)' "S16 ui.not_shown.verticals is not empty"
mutate excluded-subpage-dropped build.json 's.replace("\"analysis\",\n        \"feed\",", "\"feed\",", 1)' "S16 ui.not_shown.subpages is not"
mutate api-page-gone build.json 's.replace("\"id\": \"web_jobs\"", "\"id\": \"web_work\"", 1)' "S16 the API section is not"
mutate fetching-hand-listed build.json 's.replace("\"fetch_all\"\n            ]", "\"fetch_all\", \"fetch_x\"\n            ]")' "S10 ui.sections[scrapers] is not the two rows"
mutate cgc-service-undeclared build.json 's.replace("\"service\": \"cgc-pvt-mcp\"", "\"service\": \"cgc-ghost-mcp\"")' "S14 search.cgc index mecgc names service cgc-ghost-mcp"
mutate private-index-opened build.json 's.replace("\"needs_account\": true", "\"needs_account\": false")' "S14 the private index mecgc does not wait"
mutate repo-in-both-indexes build.json 's.replace("\"cloud-me-pvt-data\",\n            \"cloud-me-pvt-my-ai\"", "\"cloud-data\",\n            \"cloudy-u-android\"")' "S14 a repository is in both"
mutate cgc-section-undispatched "$J/ui/SearchShell.kt" 's.replace("\"cgc\" -> CgcSection(state)", "")' "S14 SearchShell does not dispatch Research and the CGC section"
mutate graph-tool-dropped "$J/data/FleetCalls.kt" 's.replace("Cgc.GRAPH_TOOL", "\"x\"")' "S14 FleetCalls does not call both tools"
mutate private-gate-dropped "$J/data/FleetCalls.kt" 's.replace("if (ix.needsAccount && token == null)", "if (false)")' "S14 FleetCalls does not hold the private index behind the Account sign-in"
mutate nsc-not-wired app/src/main/AndroidManifest.xml 's.replace("android:networkSecurityConfig=\"@xml/network_security_config\"", "")' "S14 the manifest does not point at the generated network security config"
mutate host-spelled "$J/data/FleetCalls.kt" 's + "\nval h = \"http://cloud-cgc-pvt-mcp.mesh.diegonmarcos.com:3107\"\n"' "spells a fleet host"
mutate nested-scroller "$J/ui/CgcPages.kt" 's + "\nval n = Modifier.verticalScroll(rememberScrollState())\n"' "S14 app/ui/CgcPages.kt nests a verticalScroll"
mutate engines-page-dropped "$J/ui/SearchShell.kt" 's.replace("state.chatPage == \"engines\") EnginesPage(state)", "state.chatPage == \"engines\") Unit")' "S15 SearchShell does not open the Engines page"
mutate search-host-spelled "$J/ui/WebSearchPage.kt" 's + "\nval h = \"https://search.diegonmarcos.com\"\n"' "S17 WebSearchPage.kt spells the search host"
mutate search-emphasis-dropped build.json 's.replace("\"center_emphasis\": true", "\"center_emphasis\": false")' "S17 the websearch section is not the one with center_emphasis"
mutate search-url-not-baked app/build.gradle 's.replace("\"WEB_SEARCH_URL\"", "\"WEB_URL\"")' "S17 app/build.gradle does not bake WEB_SEARCH_URL"
mutate engine-without-query build.json 's.replace("https://kagi.com/search?q={q}", "https://kagi.com/search")' "S15 major engine kagi has no https url with {q}"
mutate media-source-paid build.json 's.replace("\"query_required\": true,\n        \"url\": \"https://api.openverse.org", "\"query_required\": false,\n        \"url\": \"https://api.openverse.org")' "S15 media source openverse-images"

echo "── S2-S16 + mutations: $FAILURES failure(s) ──"
[ "$FAILURES" -eq 0 ]
