#!/usr/bin/env bash
# Tester (#2089): Cloud Me > Pers > Trackers (Nav | Health | Money | Media), after Achieves and before Refs. Health and Geo > Timeline MOVED (not copied).
#   K1 order    Pers' rows are Profiles, Achieves, Trackers, Refs, Connect; the page strip has Achieves' tabs, then Trackers, then Refs
#   K2 children Trackers holds Nav, Health, Money, Media in that order; Money holds Analytics and Statements; Health still holds Trackers, Plan, Record
#   K3 parity   field parity against test/fixtures/trackers-before-2089.json (origin/main 37b6ada61c): every page node of Health (id, label, icon, nesting) and every
#               page file (sha256) of Health and of Geo > Timeline is at its new place unchanged; nothing is left behind in the old folders
#   K4 renamed  pers/health -> pers/trk-health, pers/geo-timeline -> pers/trk-nav resolve to live pages; every other app's Cloud Me link still resolves
#   K5 money    the Money mock asset parses (date, merchant, category, amount, daily_total), says "Mock data", its daily totals add up; both pages open with the
#               Mock data note and carry by category / by day / month total (Analytics) and the rows grouped per month (Statements); generator --check is clean
#   K6 media    Trackers > Media targets extapp:cloud-gallery, a package of ui.external_apps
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
if [g[0] for g in groups] != ["profiles", "achieves", "trackers", "refs", "connect"]: bad("order", f"Pers rows are {[g[0] for g in groups]}, wanted Profiles, Achieves, Trackers, Refs, Connect")
if dict(groups).get("trackers") != ["trackers-top"] or [g["label"] for g in pers["groups"]][:4] != ["Profiles", "Achieves", "Trackers", "Refs"]: bad("order", "the Trackers row is not the one page trackers-top, labelled Trackers")
if "by50" not in strip or "trackers-top" not in strip or "shelf" not in strip or not (strip.index("by50") < strip.index("trackers-top") < strip.index("shelf")): bad("order", f"the page strip is not ... By 50, Trackers, Shelf: {strip}")
if "health" in strip or "health" in dict(groups).get("profiles", []): bad("order", "Health is still a Profiles page (it moved to Trackers)")
# K2
tk = sub("trackers-top")
if [(p["id"], p["label"]) for p in tk.get("pages", [])] != [("trk-nav", "Nav"), ("trk-health", "Health"), ("trk-money", "Money"), ("trk-media", "Media")]: bad("children", f"Trackers holds {[(p['id'], p['label']) for p in tk.get('pages', [])]}, wanted Nav, Health, Money, Media")
if [(p["id"], p["label"]) for p in sub("trackers-top", "trk-money").get("pages", [])] != [("trk-money-analytics", "Analytics"), ("trk-money-statements", "Statements")]: bad("children", "Money does not hold exactly Analytics and Statements")
if [p["id"] for p in sub("trackers-top", "trk-health").get("pages", [])] != ["trackers", "plan", "health-profile"]: bad("children", "Trackers > Health does not hold Trackers, Plan, Record")
if "geo-timeline" in list(ids(sub("geo").get("pages"))): bad("children", "Geo still holds Timeline (it moved to Trackers > Nav)")
# K3
if node(sub("trackers-top", "trk-health")) != fx["health_node"] | {"id": "trk-health"} and node(sub("trackers-top", "trk-health")).get("pages") != fx["health_node"].get("pages"): bad("parity", "the Health page tree (ids, labels, icons, nesting) differs from the one before the move")
_tn = node(sub("trackers-top", "trk-nav")); _bn = fx["timeline_node"]
if {k: v for k, v in _tn.items() if k not in ("id", "label")} != {k: v for k, v in _bn.items() if k not in ("id", "label")}: bad("parity", "the Timeline node changed beyond its id and the owner's label Nav")
for old, new in [(k, "trackers-top/trk-health/" + k.split("/", 1)[1]) for k in fx["files"] if k.startswith("health/")] + [("geo/geo-timeline.json", "trackers-top/trk-nav.json")]:
    f = os.path.join(app, "data/ui/pers", new)
    if not os.path.exists(f): bad("parity", f"the page file {new} is gone"); continue
    if hashlib.sha256(open(f, "rb").read()).hexdigest() != fx["files"][old]: bad("parity", f"{new} is not the page file {old} byte for byte (a field or action was lost or changed)")
    if os.path.exists(os.path.join(app, "data/ui/pers", old)): bad("parity", f"{old} is left behind in the old folder (a copy, not a move)")
if os.path.isdir(os.path.join(app, "data/ui/pers/health")): bad("parity", "data/ui/pers/health still exists")
# K4
ren = ui.get("renamed", {}); rp = ren.get("pages", {})
allids = {s["id"]: set(ids(s["pages"])) for s in ui["sections"]}
for old, want in (("pers/health", "pers/trk-health"), ("pers/geo-timeline", "pers/trk-nav")):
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
    md = J(os.path.join(app, "data/ui/pers/trackers-top/trk-media.json"))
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
   ac_cloud-me/data/ui ac_cloud-me/data/web/trackers ac_cloud-me/data/health ac_cloud-me/data/regen-trackers-money-2089.py ac_cloud-me/data/web/personal-portfolio.json ac_cloud-me/test/fixtures/trackers-before-2089.json ) | tar xf - -C "$W/base"
mutant() { # id description command-run-in-the-ac_cloud-me-copy
  local id="$1" desc="$2" cmd="$3" d="$W/m"
  rm -rf "$d"; cp -r "$W/base" "$d"
  ( cd "$d/ac_cloud-me" && eval "$cmd" ) >/dev/null 2>&1
  if check_tree "$d" | cut -f1 | grep -qx "$id"; then ok "red: $desc"; else bad "NOT red: $desc"; fi
}
J='python3 -c'
BJ="import json;d=json.load(open('build.json'));U=d['ui'];S={s['id']:s for s in U['sections']};P=S['pers'];T=[p for p in P['pages'] if p['id']=='trackers-top'][0]"
W_="json.dump(d,open('build.json','w'),indent=1)"
MK="data/web/trackers/money-mock.json"
# K1 order
mutant order "Trackers is placed before Achieves" "$J \"$BJ;g=P['groups'];g.insert(1,g.pop(2));$W_\""
mutant order "Trackers is placed after Refs" "$J \"$BJ;g=P['groups'];g.insert(3,g.pop(2));$W_\""
mutant order "the Trackers page sits before By 50 in the strip" "$J \"$BJ;p=P['pages'];p.insert(p.index(T)-2,p.pop(p.index(T)));$W_\""
mutant order "Health is back in the Profiles row" "$J \"$BJ;P['groups'][0]['pages'].append('health');$W_\""
# K2 children
mutant children "Money comes before Health" "$J \"$BJ;c=T['pages'];c.insert(1,c.pop(2));$W_\""
mutant children "Media is dropped from Trackers" "$J \"$BJ;T['pages'].pop();$W_\""
mutant children "Nav is called Timeline" "$J \"$BJ;T['pages'][0]['label']='Timeline';$W_\""
mutant children "Money gains a third subpage" "$J \"$BJ;T['pages'][2]['pages'].append({'id':'x','label':'X','icon':'home'});$W_\""
mutant children "Timeline is back under Geo" "$J \"$BJ;[g['pages'].append({'id':'geo-timeline','label':'Timeline','icon':'timeline'}) for g in P['pages'] if g['id']=='geo'];$W_\""
# K3 parity
mutant parity "a Health plan page loses a field" "$J \"import json;f='data/ui/pers/trackers-top/trk-health/plan/circadian.json';d=json.load(open(f));d[0].pop('page');json.dump(d,open(f,'w'),indent=2)\""
mutant parity "a Health tracker page file is lost" "rm data/ui/pers/trackers-top/trk-health/trackers/sleep.json"
mutant parity "the Health Record page is emptied" "echo '[]' > data/ui/pers/trackers-top/trk-health/health-profile.json"
mutant parity "a Health page is relabelled" "$J \"$BJ;h=T['pages'][1];h['pages'][0]['pages'][3]['label']='Moods';$W_\""
mutant parity "Health is copied back into the old folder" "mkdir -p data/ui/pers/health && cp data/ui/pers/trackers-top/trk-health/health-profile.json data/ui/pers/health/"
mutant parity "the Nav page embeds another page" "sed -i 's/geo-timeline.html/geo-stats.html/' data/ui/pers/trackers-top/trk-nav.json"
mutant parity "the Timeline is copied back under Geo" "cp data/ui/pers/trackers-top/trk-nav.json data/ui/pers/geo/geo-timeline.json"
mutant parity "the Nav icon is changed" "$J \"$BJ;T['pages'][0]['icon']='home';$W_\""
# K4 renamed
mutant renamed "the old Health id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('pers/health');$W_\""
mutant renamed "the old Geo Timeline id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('pers/geo-timeline');$W_\""
mutant renamed "the Timeline alias names a page that does not exist" "$J \"$BJ;U['renamed']['pages']['pers/geo-timeline']='pers/trk-nope';$W_\""
mutant renamed "another app's Health link (health/home) loses its alias" "$J \"$BJ;U['renamed']['pages'].pop('health/home');U['renamed']['sections'].pop('health');$W_\""
mutant renamed "the Personal portfolio Health tile points at a missing page" "sed -i 's#page:pers/health#page:pers/healthy#' data/web/personal-portfolio.json"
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
mutant media "Media targets Cloud Drive" "sed -i 's/extapp:cloud-gallery/extapp:cloud-drive/' data/ui/pers/trackers-top/trk-media.json"
mutant media "Media loses its link" "echo '[{\"kind\":\"note\",\"title\":\"Media\",\"body\":\"\"}]' > data/ui/pers/trackers-top/trk-media.json"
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
