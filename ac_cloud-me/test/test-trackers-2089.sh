#!/usr/bin/env bash
# Tester (#2089): Cloud Me > Pers > Trackers (Nav | Health | Money | Media), after Achieves and before Refs. Health and Geo > Timeline MOVED (not copied).
#   K1 order    Pers' rows are Profiles, Socials, Scanners (#2538), Achieves, Trackers, Refs, Connect; the Trackers row is Nav | Health | Money | Media (#2403: pages of the row, no page above them)
#   K2 children #2403 Health and Money are ONE page each (no strip below): Health's page declares health_full and holds every former subpage as a section (details: Trackers,
#               then Plan, then Performance), Money's declares the money page and holds Analytics, Statements and Portfolio (details, #2409: the three words of its hero, no tab strip); SectionScreen dispatches both and the two composables exist
#   K3 parity   field parity against test/fixtures/trackers-before-2089.json (origin/main 37b6ada61c): every page of Health (id, label, icon, group, order) is a section with its
#               page file (sha256) unchanged, Geo > Timeline's file is Trackers > Nav's; nothing is left behind in the old folders
#   K4 renamed  pers/health, pers/geo-timeline and the retired ids (trackers-top, trackers, plan) resolve to a live page or section; every other app's Cloud Me link still resolves
#   K5 money    the Money mock asset parses (date, merchant, category, amount, daily_total), says "Mock data", its daily totals add up; both pages open with the
#               Mock data note and carry by category / by day / month total (Analytics) and the rows grouped per month (Statements); generator --check is clean
#   K6 media    Trackers > Media targets extapp:cloud-gallery, a package of ui.external_apps
#   K8 bento    #2408 Health is the page's own UI: a hero bound to Health Connect (no sample data), every section a tile (HEALTH_ROWS, the mock's rows) that opens in place,
#               the record as a health-ID card, no strip of subpages anywhere on the page (drawn and parity-checked in CI by HealthBento2408Test)
#   K7 publish  ui.published_datasets declares nav, health, money, media (page + asset exist), and the app serves them: gradle writes the declaration and bundles the
#               asset folder, the provider is in the manifest and registers every dataset id on the group
# Every check is proven red by a planted defect in a copy of the tree (the tail of this file). Static, no device, no Gradle.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"; REPO="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }

check_tree() { # <repo root copy>: one "ID<TAB>problem" line per failure, nothing when green
python3 -I - "$1" <<'PY'
import hashlib, json, os, re, subprocess, sys
root = sys.argv[1]; app = os.path.join(root, "ac_cloud-me")
out = []
def bad(i, m): out.append(f"{i}\t{m}")
def J(p): return json.load(open(p, encoding="utf-8"))
ui = J(os.path.join(app, "build.json"))["ui"]
secs = {s["id"]: s for s in ui["sections"]}
pers = secs["pers"]
fx = J(os.path.join(app, "test/fixtures/trackers-before-2089.json"))
def sub(*chain):
    ps, cur = pers["pages"], {}
    for c in chain:
        cur = next((p for p in ps if p["id"] == c), {}); ps = cur.get("pages", [])
    return cur
def ids(ps):
    for p in ps or []:
        yield p["id"]; yield from ids(p.get("pages"))
def node(p): return {k: v for k, v in p.items() if k != "pages"} | ({"pages": [node(c) for c in p["pages"]]} if "pages" in p else {})
strip = [p["id"] for p in pers["pages"]]; groups = [(g["id"], g["pages"]) for g in pers["groups"]]
# K1
if [g[0] for g in groups] != ["profiles", "socials", "scanners", "achieves", "trackers", "refs", "connect"]: bad("order", f"Pers rows are {[g[0] for g in groups]}, wanted Profiles, Socials, Scanners, Achieves, Trackers, Refs, Connect")
ROW = ["trk-nav", "trk-health", "trk-money", "trk-media"]
if dict(groups).get("trackers") != ROW or [g["label"] for g in pers["groups"]][:6] != ["Profiles", "Socials", "Scanners", "Achieves", "Trackers", "Refs"]: bad("order", f"the Trackers row is {dict(groups).get('trackers')}, wanted the pages Nav, Health, Money, Media")
if not set(["by50", "shelf"] + ROW) <= set(strip) or not (strip.index("by50") < strip.index(ROW[0]) and [p for p in strip if p in ROW] == ROW and strip.index(ROW[-1]) < strip.index("shelf")): bad("order", f"the page strip is not ... By 50, Nav, Health, Money, Media, Shelf: {strip}")
if "health" in strip or "health" in dict(groups).get("profiles", []): bad("order", "Health is still a Profiles page (it moved to Trackers)")
# K2
tk = [p for i in ROW for p in pers["pages"] if p["id"] == i]
if [(p["id"], p["label"]) for p in tk] != [("trk-nav", "Nav"), ("trk-health", "Health"), ("trk-money", "Money"), ("trk-media", "Media")]: bad("children", f"the Trackers pages are {[(p['id'], p['label']) for p in tk]}, wanted Nav, Health, Money, Media")
for p in tk:
    if p.get("pages"): bad("children", f"{p['id']} has a strip below it again")
if "trackers-top" in strip: bad("children", "the intermediate page Trackers is back")
if any(c["id"] == "geo-timeline" for p in pers["pages"] if p["id"] == "geo" for c in p.get("pages", [])): bad("children", "Geo still holds Timeline (it moved to Trackers > Nav)")
details = pers.get("details", [])
hd = [d for d in details if d["tab"] == "trk-health"]; md = [d for d in details if d["tab"] == "trk-money"]
if [(d["id"], d["label"]) for d in md] != [("trk-money-analytics", "Analytics"), ("trk-money-statements", "Statements"), ("trk-money-portfolio", "Portfolio")]: bad("tabs", f"Money's parts are {[d['id'] for d in md]}, wanted Analytics, Statements, Portfolio")
for page_id, kind in (("trk-health", "health_full"), ("trk-money", "money")):
    try: blk = J(os.path.join(app, f"data/ui/pers/{page_id}.json"))
    except Exception as e: blk = [str(e)]
    if [b.get("id") if isinstance(b, dict) else b for b in blk] != [kind]: bad("children" if kind == "health_full" else "tabs", f"{page_id}.json is not the one fragment {kind}")
sc = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt"), encoding="utf-8").read()
hp = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/health/HealthPage.kt"), encoding="utf-8").read()
if '"health_full" -> com.diegonmarcos.cloudme.health.HealthFullPage(page.id, modifier)' not in sc: bad("children", "SectionScreen does not draw the one Health page")
for need in ('Sections.details(ctx, "pers").filter { it.tab == tab }', 'sections.groupBy { it.group }', 'HealthBody(block.optString("page"), env)', 'HealthIdCard(inject', 'go = show'):
    if need not in hp: bad("children", f"the one Health page lost {need}")
# K8
kd = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/health")
bento = open(os.path.join(kd, "HealthBento.kt"), encoding="utf-8").read()
plans = open(os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudme/health/HealthPlanPages.kt"), encoding="utf-8").read()
rows = bento[bento.find("internal val HEALTH_ROWS"):bento.find("private val TILE_LOOK")]
placed = re.findall(r'"([\w-]+)" to \d', rows)
if sorted(placed) != sorted(d["id"] for d in hd): bad("bento", f"HEALTH_ROWS places {placed}, not every section once")
for need in ("HealthHero(summary, metrics)", "read(ctx) }", "Tile(", "HealthBody(block.optString(\"page\"), env) else"):
    if need not in hp: bad("bento", f"the page lost {need}")
for need in ('testTag("me:health:section:$id")', 'testTag("me:health:open:$id")', "clickable(onClick = onOpen)", "trackedDays(it, listOf(m), zone)", "ProfileRecordBlock(", "{ ::readHealthSummary }"):
    if need not in bento: bad("bento", f"HealthBento lost {need}")
if "HealthMock" in bento or "HealthMock" in hp: bad("bento", "the hero or a tile draws sample data")
if re.search(r'\bPill\(|FlowRow|NavBarTop|me:health:index', hp + bento) or "FlowRow" in plans: bad("bento", "a strip of subpage chips is back on the Health page")
if '"money" -> com.diegonmarcos.cloudme.money.MoneyPage(' not in sc: bad("tabs", "SectionScreen does not draw the Money page")
md = "app/src/commonMain/kotlin/com/diegonmarcos/cloudme/money"
mp = open(os.path.join(app, md, "MoneyPage.kt"), encoding="utf-8").read()
ma = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/money/MoneyAndroid.kt"), encoding="utf-8").read()
page = mp[mp.find("fun MoneyBoard("):mp.find("internal fun Hero(")] + ma[ma.find("fun MoneyPage("):]
for need in ("Sections.details(ctx, sectionId).filter { it.tab == tab }", 'testTag("me:money:switch:${v.id}")', "clickable { selected = v.id }", "verticalScroll(rememberScrollState())",
             "Analytics(book, decl, switch,", "Statements(book, switch,", "Portfolio(book, decl, switch)", "MoneyBoard(host, details.map"):
    if need not in page: bad("tabs", f"the Money page lost {need}")
for f in ("MoneyPage.kt", "MoneyPortfolio.kt"):
    if "NavBarTopSecondRow" in open(os.path.join(app, md, f), encoding="utf-8").read(): bad("tabs", f"a tab strip is back in {f}: the switch belongs in the hero")
# K3
def flat(n, group=""):
    for c in n.get("pages", []):
        if c.get("pages"): yield from flat(c, c["label"])
        else: yield (c["id"], c["label"], c["icon"], group or c["label"])
# #2471 the chapter Record is now Performance, and Gym is the one section added to it
want = [(i, l, ic, "Performance" if g == "Record" else g) for i, l, ic, g in flat(fx["health_node"])]
if [(d["id"], d["label"], d["icon"], d["group"]) for d in hd if d["id"] != "gym"] != want: bad("parity", "Health's sections (ids, labels, icons, groups, order) differ from the pages before the move")
_nav = next((p for p in pers["pages"] if p["id"] == "trk-nav"), {}); _bn = fx["timeline_node"]
if {k: v for k, v in _nav.items() if k not in ("id", "label")} != {k: v for k, v in _bn.items() if k not in ("id", "label")}: bad("parity", "the Timeline node changed beyond its id and the owner's label Nav")
files = {d["file"]: d for d in hd}
for old, new in [(k, "trackers-top/trk-health/" + k.split("/", 1)[1]) for k in fx["files"] if k.startswith("health/")] + [("geo/geo-timeline.json", "trk-nav.json")]:
    f = os.path.join(app, "data/ui/pers", new)
    if not os.path.exists(f): bad("parity", f"the page file {new} is gone"); continue
    if new != "trk-nav.json" and new[:-5] not in files: bad("parity", f"{new} is no section of the Health page")
    if hashlib.sha256(open(f, "rb").read()).hexdigest() != fx["files"][old]: bad("parity", f"{new} is not the page file {old} byte for byte (a field or action was lost or changed)")
    if os.path.exists(os.path.join(app, "data/ui/pers", old)): bad("parity", f"{old} is left behind in the old folder (a copy, not a move)")
if os.path.isdir(os.path.join(app, "data/ui/pers/health")): bad("parity", "data/ui/pers/health still exists")
# K4
ren = ui.get("renamed", {}); rp = ren.get("pages", {})
allids = {s["id"]: set(ids(s["pages"])) | {d["id"] for d in s.get("details", [])} for s in ui["sections"]}
for old, want in (("pers/health", "pers/trk-health"), ("pers/geo-timeline", "pers/trk-nav"), ("pers/trackers-top", "pers/trk-nav"), ("pers/trackers", "pers/tracked"), ("pers/plan", "pers/home")):
    if rp.get(old) != want: bad("renamed", f"ui.renamed.pages[{old}] is {rp.get(old)!r}, wanted {want}")
    s, p = (rp.get(old) or "/").split("/", 1)
    if p not in allids.get(s, set()): bad("renamed", f"{old} resolves to {rp.get(old)}, which is not a page of the tree")
def resolves(sec, page):
    t = rp.get(f"{sec}/{page}")
    if t: s, p = t.split("/", 1); return p in allids.get(s, set())
    if sec in allids and (page in allids[sec]): return True
    return ren.get("sections", {}).get(sec) in allids
for rel in ("aa_cloud-superapp/build.json", "ac_cloud-tasks/app/src/main/assets/trip-roadmap.json", "ac_cloud-calc/build.json"):
    f = os.path.join(root, rel)
    if not os.path.exists(f): continue
    for m in re.finditer(r"(?:cloud-me#page|cloudme:page):([\w-]+)/([\w-]+)", open(f, encoding="utf-8").read()):
        if m.group(1) in ("health", "pers", "achieves") and not resolves(*m.groups()): bad("renamed", f"{rel}: the Cloud Me link {m.group(0)} no longer resolves")
for m in re.finditer(r'"target": "page:pers/([\w-]+)"', open(os.path.join(app, "data/web/personal-portfolio.json"), encoding="utf-8").read()):
    if not resolves("pers", m.group(1)): bad("renamed", f"the Personal portfolio entry page:pers/{m.group(1)} no longer resolves")
# K5
try:
    mk = J(os.path.join(app, "data/web/trackers/money-mock.json"))
    if mk.get("label") != "Mock data" or mk.get("mock") is not True: bad("money", "the mock asset does not say Mock data")
    if mk.get("columns") != ["date", "merchant", "category", "amount", "daily_total"] or not mk.get("rows"): bad("money", "the mock asset has no rows or the wrong columns")
    tot = {}
    for r in mk.get("rows", []):
        if sorted(r) != sorted(mk["columns"]) or not isinstance(r["amount"], (int, float)): bad("money", f"a mock row is malformed: {r}"); break
        tot[r["date"]] = tot.get(r["date"], 0) + r["amount"]
    for r in mk.get("rows", []):
        if abs(tot[r["date"]] - r["daily_total"]) > 0.005: bad("money", f"{r['date']}: daily_total {r['daily_total']} is not the day's sum {tot[r['date']]:.2f}"); break
except Exception as e:
    bad("money", f"data/web/trackers/money-mock.json: {e}"); mk = {"rows": []}
def page(n):
    try: return J(os.path.join(app, f"data/ui/pers/trackers-top/trk-money/{n}.json"))
    except Exception as e: bad("money", f"{n}.json: {e}"); return []
an, st = page("trk-money-analytics"), page("trk-money-statements")
for n, pg in (("Analytics", an), ("Statements", st)):
    if not pg or pg[0].get("kind") != "note" or pg[0].get("title") != "Mock data": bad("money", f"{n} does not open with the visible Mock data note")
tb = {b.get("id"): b for b in an if b.get("kind") == "table"}
for need in ("money-by-category", "money-by-day", "money-month-total"):
    if need not in tb or not tb[need].get("rows"): bad("money", f"Analytics has no {need} table")
if "money-by-day" in tb and len(tb["money-by-day"]["rows"]) != len({r["date"] for r in mk["rows"]}): bad("money", "Analytics > by day does not list every day with spending")
if "money-by-category" in tb and len(tb["money-by-category"]["rows"]) != len({r["category"] for r in mk["rows"]}): bad("money", "Analytics > by category does not list every category")
months = sorted({r["date"][:7] for r in mk["rows"]})
if sorted(b["id"] for b in st if b.get("kind") == "table") != sorted(f"money-statement-{m}" for m in months): bad("money", "Statements does not hold one table per month of the rows")
for b in st:
    if b.get("kind") == "table":
        mo = b["id"].rsplit("-", 2)[-2] + "-" + b["id"].rsplit("-", 1)[-1]
        n = sum(1 for r in b["rows"] if not r.get("group")); want = sum(1 for r in mk["rows"] if r["date"][:7] == mo)
        if n != want: bad("money", f"Statement {mo} lists {n} rows, the data has {want}")
rg = subprocess.run([sys.executable, "-I", os.path.join(app, "data/regen-trackers-money-2089.py"), "--check"], capture_output=True, text=True)
if rg.returncode: bad("money", "regen-trackers-money-2089.py --check: " + (rg.stdout + rg.stderr).strip().replace("\n", "; "))
# K6
try:
    md = J(os.path.join(app, "data/ui/pers/trk-media.json"))
    tg = [l.get("target") for b in md for l in b.get("links", [])]
except Exception as e: tg = [str(e)]
if tg != ["extapp:cloud-gallery"]: bad("media", f"Trackers > Media targets {tg}, wanted extapp:cloud-gallery")
if "cloud-gallery" not in [e.get("id") for e in ui.get("external_apps", [])]: bad("media", "cloud-gallery is not in ui.external_apps, so the link would be skipped")
# K7
pd = ui.get("published_datasets") or {}
ds = pd.get("datasets", [])
if [d.get("id") for d in ds] != ["nav", "health", "money", "media"]: bad("publish", f"published datasets are {[d.get('id') for d in ds]}, wanted nav, health, money, media")
doc = pd.get("_doc", "")
for need in ("content://com.diegonmarcos.cloudme.fleet", "fleet.ipc.v1", "trackers/<id>", "trackers/index", "nav | health | money | media"):
    if need not in doc: bad("publish", f"published_datasets._doc does not document the access path ({need})")
for d in ds:
    s, p = d.get("page", "/").split("/", 1)
    if p not in allids.get(s, set()): bad("publish", f"dataset {d.get('id')} names page {d.get('page')}, not a page of the tree")
    af = [os.path.join(app, x, d.get("asset", "?")) for x in ("data/web", "data/health")]
    hit = [f for f in af if os.path.exists(f)]
    if not hit: bad("publish", f"dataset {d.get('id')} names asset {d.get('asset')}, which no bundled data folder holds"); continue
    try: J(hit[0])
    except Exception as e: bad("publish", f"dataset {d.get('id')} asset {d.get('asset')} does not parse: {e}")
gr = open(os.path.join(app, "app/build.gradle"), encoding="utf-8").read()
if "'trackers-published.json'" not in gr or "published_datasets" not in gr: bad("publish", "app/build.gradle does not write ui.published_datasets to trackers-published.json")
if "assets.srcDirs += file('../data/web')" not in gr: bad("publish", "app/build.gradle does not bundle data/web (the folder of the trackers/ datasets) as assets")
if "assets.srcDirs += file('../data/trackers')" in gr: bad("publish", "app/build.gradle adds a new assets.srcDirs for the datasets (the runtime-data guard allows no new one: they live in data/web/trackers)")
mf = open(os.path.join(app, "app/src/main/AndroidManifest.xml"), encoding="utf-8").read()
if not re.search(r'<provider\s+android:name="\.TrackersDebugApiProvider"[^>]*android:exported="false"', mf): bad("publish", "the manifest does not declare TrackersDebugApiProvider")
kt = open(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme/TrackersDebugApiProvider.kt"), encoding="utf-8").read()
if "AppDebugServer.route(TrackersPublished.group(decl)" not in kt or 'ASSET = "trackers-published.json"' not in kt: bad("publish", "the provider does not register the declared group from trackers-published.json")
if pd.get("group") != "trackers": bad("publish", "published_datasets.group is not trackers")
for d in ds:
    if f'AppDebugServer.Op("{d.get("id")}"' not in kt: bad("publish", f"the provider's route catalog does not list the dataset {d.get('id')}")
if 'AppDebugServer.Op("index"' not in kt: bad("publish", "the provider's route catalog has no index op")
print("\n".join(out))
PY
}

echo "== checks on the real tree =="
RES="$(check_tree "$REPO")"
if [ -z "$RES" ]; then ok "K1-K7: order, children, parity, renamed, money mock, media target, published datasets"; else bad "the tree is not green"; echo "$RES" | sed 's/^/        /'; fi
# the Kotlin unit test and the generator's own check are part of the contract
[ -f "$APP/app/src/test/java/com/diegonmarcos/cloudme/TrackersPublishedTest.kt" ] && ok "TrackersPublishedTest.kt exists (runs in CI)" || bad "TrackersPublishedTest.kt is missing"

echo "== every check is red when its defect is planted =="
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mkdir -p "$W/base/aa_cloud-superapp" "$W/base/ac_cloud-tasks/app/src/main/assets" "$W/base/ac_cloud-calc"
cp "$REPO/aa_cloud-superapp/build.json" "$W/base/aa_cloud-superapp/"; cp "$REPO/ac_cloud-tasks/app/src/main/assets/trip-roadmap.json" "$W/base/ac_cloud-tasks/app/src/main/assets/"; cp "$REPO/ac_cloud-calc/build.json" "$W/base/ac_cloud-calc/"
( cd "$REPO" && tar cf - ac_cloud-me/build.json ac_cloud-me/app/build.gradle ac_cloud-me/app/src/main/AndroidManifest.xml ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/TrackersDebugApiProvider.kt \
   ac_cloud-me/data/ui ac_cloud-me/data/web/trackers ac_cloud-me/data/health ac_cloud-me/data/regen-trackers-money-2089.py ac_cloud-me/data/web/personal-portfolio.json ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/health/HealthPage.kt ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/money ac_cloud-me/app/src/commonMain/kotlin/com/diegonmarcos/cloudme/money ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/health/HealthBento.kt ac_cloud-me/app/src/commonMain/kotlin/com/diegonmarcos/cloudme/health/HealthPlanPages.kt ac_cloud-me/test/fixtures/trackers-before-2089.json ) | tar xf - -C "$W/base"
mutant() { # id description command-run-in-the-ac_cloud-me-copy
  local id="$1" desc="$2" cmd="$3" d="$W/m"
  rm -rf "$d"; cp -r "$W/base" "$d"
  ( cd "$d/ac_cloud-me" && eval "$cmd" ) >/dev/null 2>&1
  if check_tree "$d" | cut -f1 | grep -qx "$id"; then ok "red: $desc"; else bad "NOT red: $desc"; fi
}
J='python3 -c'
BJ="import json;d=json.load(open('build.json'));U=d['ui'];S={s['id']:s for s in U['sections']};P=S['pers'];T=[p for p in P['pages'] if p['id'].startswith('trk-')];D=P['details'];G=P['groups'][4]"
W_="json.dump(d,open('build.json','w'),indent=1)"
MK="data/web/trackers/money-mock.json"
# K1 order
mutant order "Trackers is placed before Achieves" "$J \"$BJ;g=P['groups'];g.insert(3,g.pop(4));$W_\""
mutant order "Trackers is placed after Refs" "$J \"$BJ;g=P['groups'];g.insert(5,g.pop(4));$W_\""
mutant order "the Trackers pages sit before By 50 in the strip" "$J \"$BJ;p=P['pages'];[p.remove(x) for x in T];p[6:6]=T;$W_\""
mutant order "the Trackers row holds one page again" "$J \"$BJ;G['pages']=['trk-nav'];$W_\""
mutant order "Money and Health swap in the Trackers row" "$J \"$BJ;G['pages']=['trk-nav','trk-money','trk-health','trk-media'];$W_\""
mutant order "Health is back in the Profiles row" "$J \"$BJ;P['groups'][0]['pages'].append('health');$W_\""
# K2 children
mutant children "Media is dropped from Trackers" "$J \"$BJ;P['pages'].remove(T[3]);$W_\""
mutant children "Nav is called Timeline" "$J \"$BJ;T[0]['label']='Timeline';$W_\""
mutant children "Health gets a strip again" "$J \"$BJ;T[1]['pages']=[{'id':'x','label':'X','icon':'home'}];$W_\""
mutant children "the Health page is not the one page" "echo '[]' > data/ui/pers/trk-health.json"
mutant children "SectionScreen stops drawing the Health page" "sed -i 's/HealthFullPage(page.id/HealthPage(page.id/' app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt"
mutant children "a section no longer draws its page" "sed -i 's/HealthBody(block.optString(\"page\"), env)/Unit/' app/src/main/java/com/diegonmarcos/cloudme/health/HealthPage.kt"
# K8 bento (#2408)
H=app/src/main/java/com/diegonmarcos/cloudme/health
mutant bento "a subpage chip strip is back" "sed -i 's/HealthHero(summary, metrics)/HealthHero(summary, metrics); Pill(\"x\") {}/' $H/HealthPage.kt"
mutant bento "the hero is gone" "sed -i 's/HealthHero(summary, metrics)/Unit/' $H/HealthPage.kt"
mutant bento "the hero reads sample data" "sed -i 's/trackedDays(it, listOf(m), zone)/HealthMock.day(m)/' $H/HealthBento.kt"
mutant bento "a Plan tile is dropped from the grid" "sed -i 's/, \"shop\" to 2//' $H/HealthBento.kt"
mutant bento "a tile no longer opens" "sed -i 's/clickable(onClick = onOpen)/clickable {}/' $H/HealthBento.kt"
mutant bento "an open tile shows no page" "sed -i 's/HealthBody(block.optString(\"page\"), env) else/Unit else/' $H/HealthPage.kt"
mutant bento "the open record is gone" "sed -i 's/ProfileRecordBlock(JSONObject/Unit(JSONObject/' $H/HealthBento.kt"
MP="app/src/commonMain/kotlin/com/diegonmarcos/cloudme/money/MoneyPage.kt"
mutant tabs "Money gains a fourth part" "$J \"$BJ;D.append({'id':'x','label':'X','icon':'home','tab':'trk-money','file':'trackers-top/trk-money/trk-money-analytics'});$W_\""
mutant tabs "Money loses Portfolio" "$J \"$BJ;D[:]=[d for d in D if d['id']!='trk-money-portfolio'];$W_\""
mutant tabs "the Money page declares no page" "echo '[]' > data/ui/pers/trk-money.json"
mutant tabs "SectionScreen stops drawing the Money page" "sed -i 's/money.MoneyPage(/money.MoneyPageX(/' app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt"
mutant tabs "the hero switch no longer flips the page" "sed -i 's/clickable { selected = v.id }/clickable { }/' $MP"
mutant tabs "the switch stays pinned instead of scrolling with the hero" "sed -i 's/.verticalScroll(rememberScrollState()).testTag(\"me:money:page\")/.testTag(\"me:money:page\")/' $MP"
mutant tabs "a tab strip is back" "echo '// NavBarTopSecondRow' >> $MP"
mutant children "Timeline is back under Geo" "$J \"$BJ;[g['pages'].append({'id':'geo-timeline','label':'Timeline','icon':'timeline'}) for g in P['pages'] if g['id']=='geo'];$W_\""
# K3 parity
mutant parity "a Health plan page loses a field" "$J \"import json;f='data/ui/pers/trackers-top/trk-health/plan/circadian.json';d=json.load(open(f));d[0].pop('page');json.dump(d,open(f,'w'),indent=2)\""
mutant parity "a Health tracker page file is lost" "rm data/ui/pers/trackers-top/trk-health/trackers/sleep.json"
mutant parity "the Health Record page is emptied" "echo '[]' > data/ui/pers/trackers-top/trk-health/health-profile.json"
mutant parity "a Health section is relabelled" "$J \"$BJ;D[3]['label']='Moods';$W_\""
mutant parity "a Health section is dropped" "$J \"$BJ;D.pop(7);$W_\""
mutant parity "the Record section is dropped" "$J \"$BJ;D[:]=[d for d in D if d['id']!='health-profile'];$W_\""
mutant parity "Health is copied back into the old folder" "mkdir -p data/ui/pers/health && cp data/ui/pers/trackers-top/trk-health/health-profile.json data/ui/pers/health/"
mutant parity "the Nav page embeds another page" "sed -i 's/geo-timeline.html/geo-stats.html/' data/ui/pers/trk-nav.json"
mutant parity "the Timeline is copied back under Geo" "cp data/ui/pers/trk-nav.json data/ui/pers/geo/geo-timeline.json"
mutant parity "the Nav icon is changed" "$J \"$BJ;T[0]['icon']='home';$W_\""
# K4 renamed
mutant renamed "the old Health id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('pers/health');$W_\""
mutant renamed "the retired Trackers page id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('pers/trackers-top');$W_\""
mutant renamed "the old Geo Timeline id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('pers/geo-timeline');$W_\""
mutant renamed "the Timeline alias names a page that does not exist" "$J \"$BJ;U['renamed']['pages']['pers/geo-timeline']='pers/trk-nope';$W_\""
mutant renamed "another app's Health link (health/home) loses its alias" "$J \"$BJ;U['renamed']['pages'].pop('health/home');U['renamed']['sections'].pop('health');$W_\""
mutant renamed "the Personal portfolio Health tile points at a missing page" "sed -i 's#page:pers/trk-health#page:pers/healthy#' data/web/personal-portfolio.json"
# K5 money
mutant money "the mock label is dropped from the asset" "sed -i 's/\"label\": \"Mock data\"/\"label\": \"Money\"/' $MK"
mutant money "the mock asset does not parse" "echo '{' > $MK"
mutant money "a mock row loses its merchant" "$J \"import json;f='$MK';d=json.load(open(f));d['rows'][0].pop('merchant');json.dump(d,open(f,'w'))\""
mutant money "a daily total is wrong" "$J \"import json;f='$MK';d=json.load(open(f));d['rows'][0]['daily_total']+=5;json.dump(d,open(f,'w'))\""
mutant money "Analytics loses its Mock data note" "$J \"import json;f='data/ui/pers/trackers-top/trk-money/trk-money-analytics.json';d=json.load(open(f));d.pop(0);json.dump(d,open(f,'w'))\""
mutant money "Statements loses its Mock data note" "sed -i 's/\"title\": \"Mock data\"/\"title\": \"Sample\"/' data/ui/pers/trackers-top/trk-money/trk-money-statements.json"
mutant money "Analytics loses the by-category table" "sed -i 's/money-by-category/money-by-cat/' data/ui/pers/trackers-top/trk-money/trk-money-analytics.json"
mutant money "Analytics loses the month total" "sed -i 's/money-month-total/money-month/' data/ui/pers/trackers-top/trk-money/trk-money-analytics.json"
mutant money "Statements loses a month" "$J \"import json;f='data/ui/pers/trackers-top/trk-money/trk-money-statements.json';d=json.load(open(f));d=[b for b in d if b.get('id')!='money-statement-2026-10' and b.get('title')!='2026-10'];json.dump(d,open(f,'w'))\""
mutant money "the generator no longer reproduces a page" "echo >> data/ui/pers/trackers-top/trk-money/trk-money-statements.json"
# K6 media
mutant media "Media targets Cloud Drive" "sed -i 's/extapp:cloud-gallery/extapp:cloud-drive/' data/ui/pers/trk-media.json"
mutant media "Media loses its link" "echo '[{\"kind\":\"note\",\"title\":\"Media\",\"body\":\"\"}]' > data/ui/pers/trk-media.json"
mutant media "cloud-gallery leaves ui.external_apps" "$J \"$BJ;U['external_apps']=[e for e in U['external_apps'] if e['id']!='cloud-gallery'];$W_\""
# K7 publish
mutant publish "the money dataset is not published" "$J \"$BJ;pd=U['published_datasets'];pd['datasets']=[x for x in pd['datasets'] if x['id']!='money'];$W_\""
mutant publish "the datasets are published out of order" "$J \"$BJ;x=U['published_datasets']['datasets'];x.insert(0,x.pop(3));$W_\""
mutant publish "a dataset names a missing asset" "$J \"$BJ;U['published_datasets']['datasets'][2]['asset']='trackers/money.json';$W_\""
mutant publish "a dataset names a page that is not in the tree" "$J \"$BJ;U['published_datasets']['datasets'][0]['page']='pers/trk-gone';$W_\""
mutant publish "a dataset asset does not parse" "echo '{' > data/web/trackers/nav.json"
mutant publish "the access path is not documented" "$J \"$BJ;U['published_datasets']['_doc']='';$W_\""
mutant publish "gradle stops writing the declaration" "sed -i \"s/'trackers-published.json'/'trackers-x.json'/\" app/build.gradle"
mutant publish "gradle stops bundling data/web" "sed -i \"s#assets.srcDirs += file('../data/web')#assets.srcDirs += file('../data/web-x')#\" app/build.gradle"
mutant publish "gradle adds a new assets source dir (runtime-data guard)" "sed -i \"s#^\\( *\\)assets.srcDirs += file('../data/health')#&\\n\\1assets.srcDirs += file('../data/trackers')#\" app/build.gradle"
mutant publish "the provider leaves the manifest" "sed -i 's/.TrackersDebugApiProvider/.TrackersDebugApiProviderX/' app/src/main/AndroidManifest.xml"
mutant publish "the provider stops registering the route" "sed -i 's/AppDebugServer.route(TrackersPublished.group(decl)/AppDebugServer.routeX(TrackersPublished.group(decl)/' app/src/main/java/com/diegonmarcos/cloudme/TrackersDebugApiProvider.kt"
mutant publish "the provider catalog forgets Health" "sed -i 's/AppDebugServer.Op(\"health\"/AppDebugServer.Op(\"healthx\"/' app/src/main/java/com/diegonmarcos/cloudme/TrackersDebugApiProvider.kt"
mutant publish "the group is renamed" "$J \"$BJ;U['published_datasets']['group']='trk';$W_\""

echo; echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
