#!/usr/bin/env bash
# test-finterm-nav: #1399 the FinTerm navigation, statically (no build, no network, no device).
#   N1  one row: every bottom-nav section declares nav_mode horizontal_one_row, no groups, and the app's nav_ui mode draws the
#       second row (classic), so a section's sub-pages are ONE horizontally scrollable row of the fleet nav lib
#   N2  Home first: every bottom-nav section's first sub-page is `home` (label Home, icon home); the shell opens a section on it
#       (FinNavStack.initial() is the Homepage) and draws NavBarTopSecondRows
#   N3  the Homepage lists every sub-page: the pages after Home are exactly the section's ui.stacks sub-pages (a dashboard's slug,
#       or the entry's `page`), in order, labelled with the entry title, each with an icon of the libs:ui-icons catalogue and a
#       one-line description; SectionPage draws them as a grid of cards that open the sub-page
#   N4  FI Market Monitor is gone (no dashboard, stack entry, page, or feed names it) and its deep link redirects to the FI Homepage
#   N5  #1538+ the bottom nav is CB | FI | EQ | NW | PM | HG | MARKZ (#1832, formerly MY-PM), no EX/CM section, legacy EX deep links redirect to the HG Homepage, every dashboard and redirect names a live section
#   N6  #1722 FI is the bond groups only (All | Gov Bonds DM | Gov Bonds EM | AAA Bonds | AA-A Bonds | BBB Bonds | Junk, each a perf_portfolio declared in
#       data/portfolios.json with both modes), no dashboard sits under FI, every page ui.moved names lives in its `to` section, every sub-page and detail
#       page carries a unique function mnemonic (`fn`), the shell draws the command line and SectionPage draws the performance page
# then plants a mutation per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {
python3 - "$1" "$2" <<'PY'
import json, os, re, sys
app, root = sys.argv[1], sys.argv[2]
bad = []
def read(p):
    with open(p, encoding="utf-8") as f: return f.read()
ui = json.loads(read(os.path.join(app, "build.json")))["ui"]
dash = json.loads(read(os.path.join(app, "data/dashboards.json")))["dashboards"]
srcs = json.loads(read(os.path.join(app, "data/sources.json")))["sources"]
icons = set(re.findall(r'"([a-z0-9_]+)" to ', read(os.path.join(root, "ab_cloud-libs-shared/libs/ui-icons/src/commonMain/kotlin/com/diegonmarcos/superapp/uiicons/UiIcons.kt"))))
kt = os.path.join(app, "app/src/main/java/com/diegonmarcos/capitalfinterm")
cm = kt.replace("main/java", "commonMain/kotlin")  # #2490 a shared file is read from commonMain
shell, page, stack, pages_kt = (read(os.path.join(cm if os.path.isfile(os.path.join(cm, f)) else kt, f)) for f in ("ui/AppShell.kt", "ui/SectionPage.kt", "FinNavStack.kt", "Pages.kt"))
slug = lambda i: i.lower().replace("_", "-")
secs = {s["id"]: s for s in ui["sections"]}
# #2465 the sections reached from the bar: PM's rows (ui.rows) spelled out
rows = ui.get("rows", {})
BAR = [s for i in ui["bottom_nav"] for s in ([r["section"] for r in rows.get("rows", [])] if i == rows.get("into") else [i])]
# N1
if ui.get("nav_ui", {}).get("mode") != "classic": bad.append("N1 nav_ui.mode is %r: only classic draws the second row" % ui.get("nav_ui", {}).get("mode"))
for sid in BAR:
    s = secs[sid]
    # #2465 VL draws its pages as labelled rows (the mock): two rows, every page in exactly one
    if sid == "vl":
        named = [p for g in s.get("groups", []) for p in g["pages"]]
        if s.get("nav_mode") != "horizontal_two_rows" or sorted(named) != sorted(p["id"] for p in s["pages"]) or [g["label"] for g in s.get("groups", [])] != ["Cashflow", "Capital Pricing", "Business", "Real Estate"]: bad.append("N1 section vl does not draw its four rows")
        continue
    if s.get("nav_mode") != "horizontal_one_row": bad.append("N1 section %s nav_mode is %r, not horizontal_one_row" % (sid, s.get("nav_mode")))
    if s.get("groups"): bad.append("N1 section %s declares groups (more than one row)" % sid)
# N2
for sid in BAR:
    p = secs[sid].get("pages") or [{}]
    if (p[0].get("id"), p[0].get("label"), p[0].get("icon")) != (sid + "-home", "Home", "home"): bad.append("N2 section %s does not open on Home: first page %s" % (sid, p[0]))
if not re.search(r"fun initial\(\): List<String> = LIST_ONLY", stack): bad.append("N2 FinNavStack.initial() does not open the Homepage")
if "NavBarTopSecondRows(" not in shell: bad.append("N2 AppShell does not draw the one-row sub-page nav")
# N3
for sid in BAR:
    want = []
    for e in ui["stacks"].get(sid, []):
        pid = e.get("page") or (slug(e["dashboard"]) if e.get("kind") == "dashboard" and e.get("dashboard") and not e.get("detail") else "")
        if pid: want.append((pid, e.get("title"), bool(e.get("subtitle")) or e.get("kind") != "dashboard"))
    got = [(p["id"], p.get("label")) for p in secs[sid].get("pages", [])[1:]]
    if got != [(a, b) for a, b, _ in want]: bad.append("N3 section %s Homepage pages %s differ from its sub-pages %s" % (sid, got, [(a, b) for a, b, _ in want]))
    for a, _, has in want:
        if not has: bad.append("N3 sub-page %s/%s has no one-line description" % (sid, a))
    for p in secs[sid].get("pages", []):
        if p.get("icon") not in icons: bad.append("N3 page %s/%s icon %r is not in the libs:ui-icons catalogue" % (sid, p["id"], p.get("icon")))
if not re.search(r"HomeCardTile\(c, .*?\) \{ onOpen\(c\.pageId\) \}", page) or "chunked(2)" not in page: bad.append("N3 SectionPage draws no grid of cards opening the sub-page")
if "Pages.homeCards(" not in page: bad.append("N3 SectionPage does not build the Homepage from the declared pages")
# N4
if any(d["id"] == "market_monitor" for d in dash): bad.append("N4 dashboard market_monitor still declared")
if "market_monitor" in json.dumps(ui["stacks"]) or any(p["id"] == "market-monitor" for s in ui["sections"] for p in s.get("pages", [])): bad.append("N4 Market Monitor still in the nav")
if "Market Monitor" in json.dumps(srcs): bad.append("N4 a source still feeds Market Monitor")
if not any(r.get("from") == "market_monitor" and r.get("tab") == "fi" and r.get("to") == "home" for r in ui.get("redirects", [])): bad.append("N4 the market_monitor deep link does not redirect to the FI Homepage")
if "Pages.redirect(" not in shell: bad.append("N4 AppShell ignores ui.redirects")
# N5
if ui["bottom_nav"] != ["cb", "pm", "nw", "pr", "vl", "markz"]: bad.append("N5 the bottom nav is %s, not CB | PM | News | PR | VL | MK (#2499 Home is in the first row)" % ui["bottom_nav"])
if secs.get("start", {}).get("label") != "Home": bad.append("N5 the Home section is gone")
if [secs[s]["label"] for s in ui["bottom_nav"] if s in secs] != ["CB", "PM", "News", "PR", "VL", "MK"]: bad.append("N5 the bottom nav labels are %s" % [secs[s]["label"] for s in ui["bottom_nav"] if s in secs])
if rows.get("into") != "pm" or [(r["section"], r["label"]) for r in rows.get("rows", [])] != [("fi", "Fixed Income"), ("eq", "Equity"), ("hg", "Hedge"), ("pm", "Portfolios")]: bad.append("N5 PM does not hold the four rows: %s" % rows)
if "ex" in secs or "cm" in secs or "ex" in ui["stacks"]: bad.append("N5 the old EX / CM sections are still declared")
if ui.get("default_section") != ui["bottom_nav"][0]: bad.append("N5 the app does not open on the first section")
for old in ("ex", "ex-home"):
    if not any(r.get("from") == old and r.get("tab") == "hg" and r.get("to") == "home" for r in ui.get("redirects", [])): bad.append("N5 the legacy %s deep link does not redirect to the HG Homepage" % old)
for r in ui.get("redirects", []):
    if r.get("tab") not in secs: bad.append("N5 redirect %s targets the unknown section %s" % (r.get("from"), r.get("tab")))
for d in dash:
    if d.get("tab") not in secs: bad.append("N5 dashboard %s sits in the unknown section %s" % (d["id"], d.get("tab")))
# N6
port = json.loads(read(os.path.join(app, "data/portfolios.json")))
groups = {g["key"]: g for g in port["groups"]}
fi = ui["stacks"].get("fi", [])
if [e.get("title") for e in fi] != ["All", "Gov Bonds DM", "Gov Bonds EM", "AAA Bonds", "AA-A Bonds", "BBB Bonds", "Junk"]: bad.append("N6 FI is not the bond groups: %s" % [e.get("title") for e in fi])
if any(e.get("kind") != "perf_portfolio" for e in fi): bad.append("N6 an FI page is not a performance portfolio")
if any(d.get("tab") == "fi" for d in dash): bad.append("N6 a dashboard still sits under FI: %s" % [d["id"] for d in dash if d.get("tab") == "fi"])
for sid, es in ui["stacks"].items():
    for e in es:
        if e.get("kind") != "perf_portfolio": continue
        g = groups.get(e.get("view"))
        if g is None: bad.append("N6 page %s/%s names no portfolio of data/portfolios.json" % (sid, e.get("page")))
        elif g.get("section") != sid or g.get("label") != e.get("title"): bad.append("N6 portfolio %s is declared for %s/%s, not %s/%s" % (e.get("view"), g.get("section"), g.get("label"), sid, e.get("title")))
if port.get("modes") != ["table", "graphic"]: bad.append("N6 the performance pages do not declare the Table and Graphic modes: %s" % port.get("modes"))
where = {p["id"]: s["id"] for s in ui["sections"] for p in s.get("pages", [])}
for m in ui.get("moved", {}).get("pages", []):
    if where.get(m["page"]) != m["to"]: bad.append("N6 moved page %s is not under %s (it is under %s)" % (m["page"], m["to"], where.get(m["page"])))
if len([m for m in ui.get("moved", {}).get("pages", []) if m.get("from") == "fi" and m.get("to") == "cb"]) != 8: bad.append("N6 ui.moved does not send the eight rates / macro pages from FI to CB")
fns = [e.get("fn", "") for es in ui["stacks"].values() for e in es if e.get("kind") not in ("section_title", "about", "sources")]
if any(not f for f in fns): bad.append("N6 a page has no function mnemonic")
if len(fns) != len(set(fns)): bad.append("N6 a function mnemonic is used twice: %s" % sorted({f for f in fns if fns.count(f) > 1}))
if "FinCommandBar(" not in shell or "Pages.function(" not in shell: bad.append("N6 AppShell draws no command line")
if "KIND_PERF_PORTFOLIO -> PerfPortfolioPage(" not in page: bad.append("N6 SectionPage does not draw a performance portfolio")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }
echo "[$(basename "$APP")] nav rules (#1399)"
out="$(check "$APP" "$ROOT")" && ok "N1-N4 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
FOLDER="$(basename "$APP")"
mutant() {   # mutant <name> <python statements on the scratch copy, cwd = the copy> <needle>
  rm -rf "${W:?}/$FOLDER"; cp -r "$APP" "$W/$FOLDER"
  ( cd "$W/$FOLDER" && python3 -c "$2" ) || { bad "mutant '$1' could not be planted"; return; }
  if out="$(check "$W/$FOLDER" "$ROOT" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
JE="import json;L=lambda p:json.load(open(p));D=lambda p,d:json.dump(d,open(p,'w'),indent=2);SEC=lambda d,i:[s for s in d['ui']['sections'] if s['id']==i][0]"
SUB="S=lambda f,a,b:(lambda t:open(f,'w').write(t.replace(a,b)) if a in t else (_ for _ in ()).throw(SystemExit('mutation target missing: '+a)))(open(f).read())"
KT="app/src/main/java/com/diegonmarcos/capitalfinterm"
mutant "the nav goes back to clean"         "$JE;d=L('build.json');d['ui']['nav_ui']['mode']='clean';D('build.json',d)" "N1 nav_ui.mode"
mutant "a section uses two rows"            "$JE;d=L('build.json');SEC(d,'eq')['nav_mode']='horizontal_two_rows';D('build.json',d)" "N1 section eq nav_mode"
mutant "VL loses a row"                   "$JE;d=L('build.json');SEC(d,'vl')['groups'].pop();D('build.json',d)" "N1 section vl does not draw"
mutant "a section loses its Home"           "$JE;d=L('build.json');SEC(d,'hg')['pages'].pop(0);D('build.json',d)" "N2 section hg does not open on Home"
mutant "a section opens on a dashboard"     "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/FinNavStack.kt','fun initial(): List<String> = LIST_ONLY','fun initial(): List<String> = listOf(LIST, \"dash:fx\")')" "N2 FinNavStack.initial()"
mutant "the shell drops the one-row nav"    "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/AppShell.kt','NavBarTopSecondRows(','NavBarTopSecondRowz(')" "N2 AppShell does not draw"
mutant "the Homepage misses a sub-page"     "$JE;d=L('build.json');SEC(d,'fi')['pages'].pop();D('build.json',d)" "N3 section fi Homepage pages"
mutant "a sub-page has no description"      "$JE;d=L('build.json');d['ui']['stacks']['nw'][0]['subtitle']='';D('build.json',d)" "N3 sub-page nw/economic-calendar has no one-line description"
mutant "a page icon is not in the catalogue" "$JE;d=L('build.json');SEC(d,'nw')['pages'][1]['icon']='no_such_icon';D('build.json',d)" "N3 page nw/economic-calendar icon"
mutant "a card stops opening its page"      "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/SectionPage.kt','{ onOpen(c.pageId) }','{ }')" "N3 SectionPage draws no grid"
mutant "Market Monitor comes back"          "$JE;d=L('data/dashboards.json');d['dashboards'].append(dict(d['dashboards'][0],id='market_monitor'));D('data/dashboards.json',d)" "N4 dashboard market_monitor"
mutant "a source still feeds it"            "$JE;d=L('data/sources.json');d['sources'][1]['feeds'][0]['entries'].append('Market Monitor');D('data/sources.json',d)" "N4 a source still feeds"
mutant "the deep link is not redirected"    "$JE;d=L('build.json');d['ui']['redirects']=[];D('build.json',d)" "N4 the market_monitor deep link"
mutant "the bottom nav order changes"      "$JE;d=L('build.json');d['ui']['bottom_nav'].reverse();D('build.json',d)" "N5 the bottom nav is"
mutant "EX comes back"                      "$JE;d=L('build.json');d['ui']['sections'].append(dict(SEC(d,'hg'),id='ex'));D('build.json',d)" "N5 the old EX / CM sections"
mutant "the EX deep link is not redirected" "$JE;d=L('build.json');d['ui']['redirects']=[r for r in d['ui']['redirects'] if r['from']!='ex'];D('build.json',d)" "N5 the legacy ex deep link"
mutant "a dashboard sits in a dead section" "$JE;d=L('data/dashboards.json');d['dashboards'][0]['tab']='ex';D('data/dashboards.json',d)" "N5 dashboard"
mutant "the shell ignores redirects"        "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/AppShell.kt','Pages.redirect(','Pages.redirekt(')" "N4 AppShell ignores"
mutant "a rates page goes back under FI"    "$JE;d=L('build.json');s=d['ui']['stacks'];s['fi'].append(s['cb'].pop(5));D('build.json',d)" "N6 FI is not the bond groups"
mutant "a dashboard sits under FI again"    "$JE;d=L('data/dashboards.json');[x.__setitem__('tab','fi') for x in d['dashboards'] if x['id']=='credit'];D('data/dashboards.json',d)" "N6 a dashboard still sits under FI"
mutant "a portfolio page is not declared"   "$JE;d=L('data/portfolios.json');d['groups']=[g for g in d['groups'] if g['key']!='eq-momentum'];D('data/portfolios.json',d)" "N6 page eq/eq-momentum names no portfolio"
mutant "the Graphic mode is dropped"        "$JE;d=L('data/portfolios.json');d['modes']=['table'];D('data/portfolios.json',d)" "N6 the performance pages do not declare"
mutant "a moved page is not where the map says" "$JE;d=L('build.json');[m.__setitem__('to','eq') for m in d['ui']['moved']['pages'] if m['page']=='macro'];D('build.json',d)" "N6 moved page macro"
mutant "two pages share a mnemonic"         "$JE;d=L('build.json');d['ui']['stacks']['fi'][1]['fn']='TOP';D('build.json',d)" "N6 a function mnemonic is used twice"
mutant "a page loses its mnemonic"          "$JE;d=L('build.json');d['ui']['stacks']['nw'][0].pop('fn');D('build.json',d)" "N6 a page has no function mnemonic"
mutant "the shell drops the command line"   "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/AppShell.kt','FinCommandBar(','FinCommandBarz(')" "N6 AppShell draws no command line"
mutant "the performance page is not drawn"  "$SUB;S('app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/SectionPage.kt','KIND_PERF_PORTFOLIO -> PerfPortfolioPage(','KIND_PERF_PORTFOLIO -> PerfPortfolioPagez(')" "N6 SectionPage does not draw"

[ "$FAILS" -eq 0 ] && echo "ALL GREEN" || { echo "$FAILS FAILED"; exit 1; }
