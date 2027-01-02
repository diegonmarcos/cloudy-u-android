#!/usr/bin/env bash
# Tester (#1976): Pers is two rows (Profiles = Media | Health | Astro | DD over Achieves = Geo | Endurance | Personal Growth | Community | By 30 | By 40 | By 50), the old
# container ids resolve through ui.renamed, Media holds the three social pages, Geo keeps every field except the owner-named removals (field parity against
# test/fixtures/geo-before-1976.json), Long Stay and Short Stay are split, the Places table has the columns Continent/Region | Cities | NM | Countries | Days with every value
# derived from MyTrips data (never invented), the visited-countries map is per continent with no global view, MyTrips is bundled whole, and the generated pages match
# their inputs. Every check is proven red by a mutation of a copy.
# Usage: test-geo-1976.sh            real tree green, every mutation red
#        test-geo-1976.sh --check DIR  check DIR only, exit 1 when it is red (CI mutation job)
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, re, subprocess, sys
from datetime import date
app = sys.argv[1]; J = lambda p: json.load(open(os.path.join(app, p), encoding="utf-8")); T = lambda p: open(os.path.join(app, p), encoding="utf-8").read()
def E(c, m): print("%s\t%s" % (c, m))
EM = " "; DASH = "—"
ui = J("build.json")["ui"]; secs = {s["id"]: s for s in ui["sections"]}; pers = secs["pers"]
byid = {p["id"]: p for p in pers["pages"]}
def flat(ps):
    for p in ps or []:
        yield p; yield from flat(p.get("pages"))
# N: nav order, two rows, rename
PROFILES0 = ["personal-hub", "pers-cards"]; PROFILES = PROFILES0; SOCIALS = ["personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social"]; SCANNERS = ["biomed", "prakriti", "astro", "heritage"]   # #2538 Media dissolved into Socials; #2022 DMs moved to the Connect group; #2050 DD moved to Buro > ID & DD
ACH = ["geo", "endurance", "growth", "community", "by30", "by40", "by50"]; REFS = ["shelf", "vinyl", "bar", "menu", "theater", "articles"]
if [p["id"] for p in pers["pages"]] != PROFILES0 + SOCIALS + SCANNERS + ACH + ["trk-nav", "trk-health", "trk-money", "trk-media"] + REFS + ["pers-vcard-personal", "pers-id-es", "pers-id-br"]: E("N1", "Pers pages are %r" % [p["id"] for p in pers["pages"]])
if pers.get("nav_mode") != "horizontal_two_rows": E("N2", "Pers is not a two-row nav (nav_mode %r)" % pers.get("nav_mode"))
if [(g["label"], g["pages"]) for g in pers.get("groups", [])] != [("Profiles", PROFILES), ("Socials", SOCIALS), ("Scanners", SCANNERS), ("Achieves", ACH), ("Trackers", ["trk-nav", "trk-health", "trk-money", "trk-media"]), ("Refs", REFS), ("Connect", ["pers-vcard-personal", "pers-id-es", "pers-id-br"])]: E("N3", "rows are %r" % [(g["label"], g["pages"]) for g in pers.get("groups", [])])
if [byid[i]["label"] for i in PROFILES0 + SOCIALS + SCANNERS + ACH + ["trk-nav", "trk-health", "trk-money", "trk-media"] + REFS if i in byid] != ["Personal", "Personal Cards", "MySocials", "Story", "ig0", "ig1", "ig2", "face0", "Pinterest", "YouTube", "Tidal", "LinkedIn", "Orkut", "ICQ", "DMs", "Social", "BioMed", "Prakriti", "Astro", "Heritage", "Geo", "Endurance", "Personal Growth", "Community", "By 30", "By 40", "By 50", "Nav", "Health", "Money", "Media", "Shelf", "Vinyl", "Bar", "Menu", "Theater", "Articles"]: E("N4", "tab labels differ")
if any("Personal Archives" in json.dumps(g) for g in pers.get("groups", [])) or "Personal Archives" in json.dumps(pers["pages"]): E("N5", "Personal Archives is not renamed to Achieves")
ren = ui["renamed"]["pages"]
for old, to in (("pers/pers-instagram", "pers/ig0"), ("pers/pers-social", "pers/face0"), ("pers/achieves", "pers/geo"), ("experiences/achieves", "pers/geo")):
    if ren.get(old) != to: E("R1", "ui.renamed.pages[%s] is %r, want %s" % (old, ren.get(old), to))
live = {s["id"]: {p["id"] for p in flat(s.get("pages"))} | {d["id"] for d in s.get("details", [])} for s in ui["sections"]}   # #2153 a section's details (Profile's detail views) are live ids too
for old, to in ren.items():
    s, _, p = to.partition("/")
    if s not in live or (p and p not in live[s]): E("R2", "ui.renamed.pages[%s] names %s, which is not a live page" % (old, to))
# M: #2538 Socials holds every former Media page as a page of its own, each with its file; Media is gone and its old paths forward
for pid in SOCIALS:
    f = "data/ui/pers/%s.json" % pid
    try: b = J(f)
    except Exception: E("M4", "page %s has no file %s" % (pid, f)); continue
    if not b or b[0].get("id") != "web" or not str(b[0].get("url", "")).startswith(("https://", "mysocials/")): E("M5", "%s does not embed its page" % pid)
if "pers-profiles" in byid: E("M1", "the Media container is back")
if any(byid.get(p, {}).get("pages") for p in SOCIALS): E("M2", "a Socials page is nested")
if ren.get("pers/pers-profiles") != "pers/personal" or any(ren.get("pers/pers-profiles/%s" % p) != "pers/%s" % p for p in SOCIALS[:-1]): E("M3", "a former Media path does not forward")
# F: field parity of Geo minus the owner-named removals
old = J("test/fixtures/geo-before-1976.json"); GP = lambda n: J("data/ui/pers/geo/%s.json" % n); new = GP("geo-summary")
removed = {0, 2, 3, 4, 6}   # the Places ledger, @brief, the Brief note, the quote, Languages
if old[0].get("kind") != "ledger" or old[2].get("title") != "@brief" or old[6].get("title") != "Languages": E("F0", "the frozen Geo fixture is not the pre-#1976 page")
if any(b.get("kind") == "ledger" for b in new): E("F1", "the Places ledger view is still in Geo")
if any(b.get("title") in ("@brief", "Languages") or b.get("kind") == "quote" for b in new): E("F1", "a removed Brief or Languages block is still in Geo")
def same(a, b): return all(k in b and b[k] == v for k, v in a.items())
# INTENDED (owner order 2026-12, Geo > Summary long stays): the frozen before-snapshots are NOT rewritten; these are the only differences from them that are allowed, each with its reason.
# 1) the Long Stays bullets carry the owner's new text (country codes, Tiranë, Ahangama, Taghazout instead of Casablanca)
LONG_STAYS_TEXT = ["Born and raised in São Paulo/BR, the 5th biggest city in the world.",
  "On long stays lived (studying and working remotely) in 5 European cities: Berlin/DE and Barcelona/ES; London/UK, Valencia/ES and Paris/FR.",
  "Also took long stays in: Tiranë/AL, Rio de Janeiro/BR, Chiang Mai/TH; Taghazout/MA and Ahangama/SL."]
# 2) the long-stay cities table: Pai merged into Chiang Mai, Casablanca renamed Taghazout (merged with its row), Tiranë added, ranked by time (stable)
LS_DROPPED = {"Pai", "Casablanca"}; LS_ADDED = [["Tiranë", "Albania"]]
LS_RANK = {"More than 1 y": 0, "Up to 1 y": 1, "Up to 3 m": 2, "Up to 1 m": 3}
def long_stays_ok(b): return b.get("kind") == "bullets" and [i.get("text") for i in b.get("items", [])] == LONG_STAYS_TEXT
for i, o in enumerate(old):
    if i in removed: continue
    if o.get("kind") == "table":
        n = next((b for b in new if b.get("kind") == "table" and b.get("title") == o["title"]), None)
        if n is None: E("F2", "the table %r is gone" % o["title"]); continue
        if n.get("link") != o.get("link"): E("F2", "the table link changed")
        want = [r for r in n["rows"] if r["cells"][0] != "TOTAL"]
        if len(want) != len(o["rows"]): E("F2", "the Places table has %d rows, the page before had %d" % (len(want), len(o["rows"]))); continue
        for r0, r1 in zip(o["rows"], want):
            m = re.match(r"^\s*(\d+)\s*(?:\((\d+)\))?\s*$", r0["cells"][1])
            lab = r1["cells"][0].lstrip(EM)
            if lab != r0["cells"][0]: E("F3", "region %r became %r" % (r0["cells"][0], lab))
            if r1["cells"][1] != m.group(1): E("F3", "%s: cities %r became %r" % (lab, m.group(1), r1["cells"][1]))
            if r1["cells"][2] != (m.group(2) if m.group(2) is not None else DASH): E("F3", "%s: NM %r is not the table's %r" % (lab, r1["cells"][2], m.group(2)))
            if r1["cells"][3] != r0["cells"][2]: E("F3", "%s: countries changed" % lab)
            if bool(r1.get("group")) != bool(r0.get("group")): E("F3", "%s: group flag changed" % lab)
    elif o.get("title") == "Long Stays" and o.get("kind") == "bullets":
        if not any(long_stays_ok(b) for b in new): E("F2", "the Long Stays bullets are not the owner-ordered text")
    elif not any(same(o, b) for b in new): E("F2", "block %d (%s %r) of the page before is not in Geo with every field" % (i, o.get("kind"), o.get("title")))
mig = pers.get("migration", {})
if mig.get("store") != "experiences_user" or mig.get("by_value") != {"\U0001f310 Travel": "geo"} or mig.get("default") != "endurance" or mig.get("rename") != {"geo": {"place": "country"}} or mig.get("legacy") != {"done": "_done", "todo": "_todo"}:
    E("F4", "the experiences_user migration (records are kept) was changed")
# S: Long Stay / Short Stay split
idx = lambda pred: next((i for i, b in enumerate(new) if pred(b)), -1)
iL = idx(lambda b: b.get("kind") == "section_title" and b.get("title") == "Long Stay"); iLb = idx(lambda b: b.get("title") == "Long Stays"); iLt = idx(lambda b: b.get("id") == "geo-long-stay-cities")
iS = idx(lambda b: b.get("kind") == "section_title" and b.get("title") == "Short Stay"); iSb = idx(lambda b: b.get("title") == "Short Stays"); iSt = idx(lambda b: b.get("id") == "geo-places")
if min(iL, iLb, iLt, iS, iSb, iSt) < 0 or not (iL < iLb < iLt < iS < iSb < iSt): E("S1", "Geo is not Long Stay (brief, cities with time) then Short Stay (brief, Places table): %r" % [iL, iLb, iLt, iS, iSb, iSt])
# derived data
td = J("data/geo/travel-data.json")["trips"]; cfg = J("data/geo/geo-config.json")
import unicodedata
nm = lambda s: "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn").lower().strip()
dd = lambda t: (date.fromisoformat(t["dateOut"]) - date.fromisoformat(t["dateIn"])).days
city = {}
for t in td: city[(nm(t["city"]), nm(t["country"]))] = city.get((nm(t["city"]), nm(t["country"])), 0) + dd(t)
cont = {}
for t in td: cont[t["continent"]] = cont.get(t["continent"], 0) + dd(t)
if iLt >= 0:
    L = new[iLt]
    if L.get("columns") != ["City", "Country", "Time"]: E("S2", "Long Stay columns are %r" % L.get("columns"))
    rows = {r["cells"][0]: r["cells"] for r in L["rows"]}
    for c in cfg["long_stay_cities"]:
        r = rows.get(c["city"])
        if r is None: E("S3", "the long-stay city %s is not listed" % c["city"]); continue
        d = city.get((nm(c.get("match", c["city"])), nm(c["country"])))
        d = sum(city.get((nm(a), nm(c["country"])), 0) for a in [c.get("match", c["city"])] + c.get("also", [])) or None   # "also": MyTrips cities counted into this one (Pai into Chiang Mai)
        if "time" in c and not c.get("time_reason"): E("S4", "%s: a declared time needs a time_reason" % c["city"])
        want = c["time"] if "time" in c else DASH if d is None else ("Up to 1 m" if d <= 30 else "Up to 3 m" if d <= 90 else "Up to 1 y" if d <= 365 else "More than 1 y")
        if r[2] != want: E("S4", "%s: time %r, want the bucket %r (MyTrips days %r; a city without a trip shows a dash)" % (c["city"], r[2], want, d))
    if [r["cells"][2] for r in L["rows"]] != sorted((r["cells"][2] for r in L["rows"]), key=lambda x: LS_RANK.get(x, 9)): E("S6", "the long-stay rows are not ranked by time, longest first")
    if any(r["cells"][0] in LS_DROPPED for r in L["rows"]): E("S6", "a merged or renamed city is listed again: %r" % LS_DROPPED)
    if sorted(r["cells"][0] for r in L["rows"]) != sorted(c["city"] for c in cfg["long_stay_cities"]): E("S6", "the long-stay rows are not the declared cities (an undeclared extra or a lost city)")
    for r in rows.values():
        if r[2] not in ("Up to 1 m", "Up to 3 m", "Up to 1 y", "More than 1 y", DASH): E("S5", "%s: time %r is not a bucket" % (r[0], r[2]))
# P: Places columns and values
if iSt >= 0:
    P = new[iSt]
    if P.get("columns") != ["Continent / Region", "Cities", "NM", "Countries", "Days"]: E("P1", "Places columns are %r" % P.get("columns"))
    for r in P["rows"]:
        c = r["cells"]
        if len(c) != 5: E("P2", "row %r has %d cells" % (c[0], len(c))); continue
        if not r.get("group") and not c[0].startswith(EM): E("P3", "region %r is not indented under its continent" % c[0])
        if r.get("group") and c[0] != "TOTAL":
            conts = cfg["places_group_continents"].get(c[0])
            if conts is None or c[4] != str(sum(cont.get(x, 0) for x in conts)): E("P4", "%s: Days %r is not the MyTrips sum for %r" % (c[0], c[4], conts))
        if not r.get("group") and (c[2] != DASH or c[4] != DASH): E("P5", "region %r shows an NM or Days value nothing in the data gives (invented)" % c[0])
        if c[0] == "TOTAL" and c[4] != str(sum(cont.values())): E("P4", "TOTAL days %r is not %d" % (c[4], sum(cont.values())))
# T: Geo is a container, Summary | Globe | Atlas | Collections | Stats (#2089: the Timeline moved to Trackers > Nav), each page a bundled web page but Summary
geo = byid.get("geo", {}); SUB = [("geo-summary", "Summary"), ("geo-globe", "Globe"), ("geo-atlas", "Atlas"), ("geo-collections", "Collections"), ("geo-stats", "Stats")]
if [(p["id"], p["label"]) for p in geo.get("pages", [])] != SUB: E("T1", "Geo subpages are %r" % [(p["id"], p["label"]) for p in geo.get("pages", [])])
for pid, url in (("geo-globe", "geo-globe.html"), ("geo-atlas", "geo-atlas.html"), ("geo-collections", "geo-collections.html"), ("geo-stats", "geo-stats.html")):
    try: b = GP(pid)
    except Exception: E("T2", "%s has no page file" % pid); continue
    if len(b) != 1 or b[0].get("kind") != "fragment" or b[0].get("id") != "web" or b[0].get("url") != url or not os.path.exists(os.path.join(app, "data/web", url)): E("T2", "%s does not embed the bundled %s" % (pid, url))
if any(b.get("kind") == "web_asset" for b in new): E("T3", "Summary still carries a web_asset block (the map and MyTrips are subpages now)")
# C: the Atlas, per continent, no global view, three layers
H = T("data/web/geo-atlas.html"); m = re.search(r'<script id="d" type="application/json">(.*?)</script>', H, re.S)
try: MD = json.loads(m.group(1).replace("\\u003c", "<"))
except Exception as e: MD = {}; E("C0", "geo-atlas.html data unreadable (%s)" % e)
if MD:
    CONT = ["Europe", "Asia", "Africa", "North America", "South America", "Oceania"]
    if MD["order"] != CONT: E("C1", "atlas continents are %r" % MD["order"])
    if any(c.lower() in ("world", "global", "all", "globe", "earth") for c in MD["order"]) or re.search(r'data-continent="(world|global|all)"', H, re.I): E("C2", "the atlas has a global view")
    if MD["default"] not in MD["order"] or set(MD["frames"]) != set(CONT): E("C3", "default or frames do not cover the continents")
    vis = {}
    for t in td: vis.setdefault(t["countryISO"], t["continent"])
    if {k: v["continent"] for k, v in MD["visited"].items()} != vis: E("C4", "the painted countries differ from the MyTrips visited countries")
    cities = {(t["city"], t["country"]) for t in td}
    if {(c["city"], c["country"]) for c in MD["cities"]} != cities: E("C5", "the atlas cities differ from the MyTrips visited cities")
    if {c["name"] for c in MD["regions"]} != {t["nomadRegion"] for t in td}: E("C6", "the atlas NomadMania regions differ from the MyTrips regions")
    if any(k not in c for c in MD["regions"] for k in ("lat", "lng", "days")) or "rings" in json.dumps(MD["regions"]): E("C7", "NomadMania regions carry invented geometry (the data has points only)")
    for need in ("['country','Countries']", "['city','Cities']", "['region','NomadMania regions']", "<b>Visited</b>", "<b>Not visited</b>", 'id="sw"', "data-visited"):
        if need not in H: E("C8", "the atlas lacks %s" % need)
mt = {n: T("data/web/geo-%s.html" % n) for n in ("globe", "stats", "timeline", "collections")}
for n, need in (("globe", "show('home')"), ("stats", "show('stats')"), ("timeline", "show('timeline')")):
    if need not in mt[n]: E("Y1", "geo-%s.html does not open its MyTrips view" % n)
for need in ("Cultural", "Geographic Extremes", "Hemisphere Distribution", "Extended Stays"):
    if need not in mt["stats"] + H: E("Y1", "MyTrips content %r is gone" % need)
if "Date In" not in mt["timeline"]: E("Y1", "the Timeline table is gone")
col = mt["collections"]
for need in ("theme-card", "theme-card__img", "geo-img/", "theme-overlay__credit", "Wikimedia Commons", "Curated Collections", "unique lenses", "theme-overlay", "Cities Included", "Filtered View", "slide-img", "ph-fill ph-"):
    if need not in col: E("Y3", "the Collections page lacks %s (the MyTrips web UI)" % need)
if re.search(r"loremflickr|picsum|unsplash|https?://(?!commons\.wikimedia\.org/wiki/)[^'\" ]+\.(jpe?g|png|webp)", col): E("Y4", "the Collections page loads a picture from the web (every photo is a bundled same-origin WebP, geo-img/)")
# I (#1981): the Collections photos: 16 + the 2 generic slides, real attributed free-licence WebP (hero 800 px, thumbnail 400 px), none missing, none a placeholder, none duplicated
ri = subprocess.run([sys.executable, os.path.join(app, "data/regen-geo-images-1981.py"), "--check"], capture_output=True, text=True, env=dict(os.environ, PYTHONDONTWRITEBYTECODE="1"))
if ri.returncode != 0: E("I1", (ri.stderr or ri.stdout).strip().replace("\n", " | ")[:300])
try:
    cd = json.loads(re.search(r'<script id="d" type="application/json">(.*?)</script>', col, re.S).group(1).replace("\\u003c", "<"))
    if set(cd["credits"]) != {t["id"] for t in cd["themes"]} | {"travel", "landscape"}: E("I2", "the page credits are not the 18 photos")
    th = J("data/geo/mytrips-themes.json")
    if len(cd["themes"]) != 16 or cd["themes"] != th or any(not t.get("img") for t in cd["themes"]): E("Y3", "the Collections cards are not the 16 MyTrips themes with their image keywords")
except Exception as e: E("Y3", "geo-collections.html data unreadable (%s)" % e)
for n in ("globe", "stats", "timeline"):
    try:
        YD = json.loads(re.search(r'<script id="d" type="application/json">(.*?)</script>', mt[n], re.S).group(1).replace("\\u003c", "<"))
        if len(YD["trips"]) != len(td) or [t[4] for t in YD["trips"]] != [t["city"] for t in td]: E("Y2", "geo-%s.html trips differ from the data" % n)
    except Exception as e: E("Y2", "geo-%s.html data unreadable (%s)" % (n, e))
# P1981 parity against the page before #1981: every block stays but the web_asset blocks and their two headings (moved into the subpages); the Long Stay times are buckets now
before = J("test/fixtures/geo-before-1981.json")
for b in before:
    if b.get("kind") == "web_asset" or b.get("title") in ("Visited countries by continent", "MyTrips"): continue
    if b.get("id") == "geo-long-stay-cities":
        n2 = next((x for x in new if x.get("id") == b["id"]), None)
        want6 = [r["cells"][:2] for r in b["rows"] if r["cells"][0] not in LS_DROPPED] + LS_ADDED   # the before rows minus the merged ones plus the added (owner-ordered, see INTENDED)
        if n2 is None or sorted(r["cells"][:2] for r in n2["rows"]) != sorted(want6) or n2["columns"] != b["columns"]: E("P6", "the Long Stay cities or columns changed beyond the owner-ordered changes")
        if n2 is not None and not any(r["cells"][:2] == ["Taghazout", "Morocco"] for r in n2["rows"]): E("P6", "Taghazout is missing")
    elif b.get("title") == "Long Stays" and b.get("kind") == "bullets":
        if not any(long_stays_ok(x) for x in new): E("P6", "the Long Stays bullets are not the owner-ordered text")
    elif not any(same(b, x) for x in new): E("P6", "block %r of Geo before #1981 is not in Summary with every field" % (b.get("title") or b.get("kind")))
# G: the generated outputs match their inputs
r = subprocess.run([sys.executable, os.path.join(app, "data/regen-geo-1976.py"), "--check"], capture_output=True, text=True, env=dict(os.environ, PYTHONDONTWRITEBYTECODE="1"))
if r.returncode != 0: E("G1", (r.stderr or r.stdout).strip()[:200])
sot = os.environ.get("MYTRIPS_DIR") or os.path.abspath(os.path.join(app, "..", "..", "..", "cloud-me-pub-shared", "b_MyData", "mymaps-mytrips"))
src = os.path.join(sot, "public", "travel-data.json")
if os.path.exists(src) and open(src, "rb").read() != open(os.path.join(app, "data/geo/travel-data.json"), "rb").read() and not os.environ.get("MUTANT"): E("G2", "data/geo/travel-data.json differs from MyTrips (run data/regen-geo-1976.py --sync)")
PY
}
if [ "${1:-}" = --check ]; then o=$(MUTANT=1 check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi   # CI mutation job: exit 1 = the tree is red
out=$(check "$APP"); if [ -z "$out" ]; then ok "N/R/M/F/S/P/C/Y/W/G: nav rows, rename, Media, Geo parity, Long/Short split, Places columns, per-continent map, MyTrips, generated pages"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/data" "$T/app/test"; cp "$APP/build.json" "$T/app/"; cp -r "$APP/data/web" "$APP/data/ui" "$APP/data/geo" "$T/app/data/"; cp "$APP/data/regen-geo-1976.py" "$APP/data/regen-geo-images-1981.py" "$T/app/data/"
  cp -r "$APP/test/fixtures" "$T/app/test/"
  MUTANT=1 python3 -c "$2" "$T/app"; r=$(MUTANT=1 check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));U=d["ui"];P=[s for s in U["sections"] if s["id"]=="pers"][0];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
GJ='import json,sys;p=sys.argv[1]+"/data/ui/pers/geo/geo-summary.json";g=json.load(open(p,encoding="utf-8"));'
WG='json.dump(g,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
SUB() { echo "import sys;p=sys.argv[1]+\"/$1\";s=open(p,encoding='utf-8').read();assert '''$2''' in s;open(p,'w',encoding='utf-8').write(s.replace('''$2''','''$3''',1))"; }
mut "Personal is not first in row 1" "${BJ}P['groups'][0]['pages'].append(P['groups'][0]['pages'].pop(0));$WB"
mut "the Achieves row is called Personal Archives again" "${BJ}P['groups'][3]['label']='Personal Archives';$WB"
mut "Pers is one row again" "${BJ}P['nav_mode']='horizontal_one_row';$WB"
mut "By 50 left the Achieves row" "${BJ}P['groups'][3]['pages'].pop();$WB"
mut "the old Achieves id no longer resolves" "${BJ}U['renamed']['pages'].pop('pers/achieves');$WB"
mut "the old Profiles id resolves to a page that does not exist" "${BJ}U['renamed']['pages']['pers/pers-profiles']='pers/pers-gone';$WB"
mut "Socials loses Orkut" "${BJ}P['groups'][1]['pages'].remove('orkut');$WB"
mut "a social page is nested: ig1 and ig2 sit under ig0" "${BJ}x={t['id']:t for t in P['pages']};x['ig0']['pages']=[x['ig1'],x['ig2']];$WB"
mut "the Socials order changed: MySocials is not first" "${BJ}m=P['groups'][1]['pages'];m.append(m.pop(0));$WB"
mut "the SuperApp target pers-profiles no longer forwards" "${BJ}U['renamed']['pages'].pop('pers/pers-profiles');$WB"
mut "the Instagram alias is dropped" "${BJ}U['renamed']['pages'].pop('pers/pers-instagram');$WB"
mut "a Socials page file is gone (Pinterest)" 'import os,sys;os.remove(sys.argv[1]+"/data/ui/pers/pinterest.json")'
mut "the Places ledger view is back" "${GJ}g.insert(0,{'kind':'ledger','title':'Places'});$WG"
mut "the Languages block is back" "${GJ}g.append({'kind':'bullets','title':'Languages','items':[]});$WG"
mut "a kept block (Short Stays) is altered" "$(SUB data/ui/pers/geo/geo-summary.json 'On short stays traveled over 180+ cities' 'On short stays traveled over 18 cities')"
mut "the NomadMania link is dropped" "${GJ}[b.pop('link') for b in g if b.get('id')=='geo-places'];$WG"
mut "a Places city count is altered" "${GJ}[r['cells'].__setitem__(1,'101') for b in g if b.get('id')=='geo-places' for r in b['rows'] if r['cells'][0]=='EU'];$WG"
mut "a Places NM value of the table is altered" "${GJ}[r['cells'].__setitem__(2,'71') for b in g if b.get('id')=='geo-places' for r in b['rows'] if r['cells'][0]=='EU'];$WG"
mut "the migration of the records changed" "${BJ}P['migration']['default']='trips';$WB"
mut "Short Stay comes before Long Stay" "${GJ}a=[i for i,b in enumerate(g) if b.get('title')=='Long Stay'][0];b=[i for i,b in enumerate(g) if b.get('title')=='Short Stay'][0];g[a],g[b]=g[b],g[a];$WG"
mut "the Long Stay cities table is gone" "${GJ}g=[b for b in g if b.get('id')!='geo-long-stay-cities'];$WG"
mut "a Long Stay time is altered (Berlin)" "${GJ}[r['cells'].__setitem__(2,'1 days') for b in g if b.get('id')=='geo-long-stay-cities' for r in b['rows'] if r['cells'][0]=='Berlin'];$WG"
mut "a city without a MyTrips trip gets an undeclared time (Tiranë)" "${GJ}[r['cells'].__setitem__(2,'Up to 1 y') for b in g if b.get('id')=='geo-long-stay-cities' for r in b['rows'] if r['cells'][0]=='Tiranë'];$WG"
mut "Pai is listed again beside Chiang Mai" "${GJ}[b['rows'].append({'cells':['Pai','Thailand','Up to 3 m']}) for b in g if b.get('id')=='geo-long-stay-cities'];$WG"
mut "the long-stay rows are not ranked by time" "${GJ}[b['rows'].reverse() for b in g if b.get('id')=='geo-long-stay-cities'];$WG"
mut "a Long Stays bullet is the old text (Casablanca)" "${GJ}[i.__setitem__('text','Also took long stays in: Rio de Janeiro, Casablanca and Chiang Mai') for b in g if b.get('title')=='Long Stays' for i in b['items'][2:]];$WG"
mut "the NM column is dropped from Places" "${GJ}[b.__setitem__('columns',['Continent / Region','Cities','Countries','Days']) for b in g if b.get('id')=='geo-places'];$WG"
mut "the Days column is dropped from Places" "${GJ}[b.__setitem__('columns',['Continent / Region','Cities','NM','Countries']) for b in g if b.get('id')=='geo-places'];$WG"
mut "a region is not indented" "${GJ}[r['cells'].__setitem__(0,r['cells'][0].lstrip(' ')) for b in g if b.get('id')=='geo-places' for r in b['rows'] if not r.get('group')];$WG"
mut "a continent Days value is invented" "${GJ}[r['cells'].__setitem__(4,'999') for b in g if b.get('id')=='geo-places' for r in b['rows'] if r['cells'][0]=='ASIA'];$WG"
mut "a region gets an invented NM value" "${GJ}[r['cells'].__setitem__(2,'5') for b in g if b.get('id')=='geo-places' for r in b['rows'] if not r.get('group')][:1];$WG"
mut "the atlas gets a global view" "$(SUB data/web/geo-atlas.html '"order":["Europe"' '"order":["World","Europe"')"
mut "the atlas loses a continent" "$(SUB data/web/geo-atlas.html '"order":["Europe","Asia","Africa","North America","South America","Oceania"]' '"order":["Europe","Asia","Africa","North America","South America"]')"
mut "the atlas paints a country MyTrips never visited" "$(SUB data/web/geo-atlas.html '"visited":{' '"visited":{"JP":{"name":"Japan","flag":"x","continent":"Asia","days":1,"lat":1,"lng":1},')"
mut "the atlas loses its Cities layer" "$(SUB data/web/geo-atlas.html "['city','Cities']" "['city','Towns']")"
mut "the atlas loses its NomadMania regions layer" "$(SUB data/web/geo-atlas.html "['region','NomadMania regions']" "['region','Regions']")"
mut "the atlas legend loses the not-visited count" "$(SUB data/web/geo-atlas.html '<b>Not visited</b>' '<b>Other</b>')"
mut "a NomadMania region gets invented borders" "$(SUB data/web/geo-atlas.html '"regions":[{' '"regions":[{"rings":[[[0,0]]],')"
mut "the Globe page does not open the Home view" "$(SUB data/web/geo-globe.html "show('home')" "show('stats')")"
mut "the Timeline page loses its table" "$(SUB data/web/geo-timeline.html 'Date In' 'Date')"
mut "the Stats page loses its extremes" "$(SUB data/web/geo-stats.html 'Geographic Extremes' 'Extremes')"
mut "the Collections cards lose their images" "$(SUB data/web/geo-collections.html 'theme-card__img' 'theme-card__pic')"
mut "a Collections card photo is missing" 'import os,sys;os.remove(sys.argv[1]+"/data/web/geo-img/coffee-t.webp")'
mut "a Collections hero photo is missing" 'import os,sys;os.remove(sys.argv[1]+"/data/web/geo-img/finance.webp")'
mut "a Collections photo is a placeholder (tiny WebP)" 'import sys;open(sys.argv[1]+"/data/web/geo-img/art-t.webp","wb").write(b"RIFF\x1a\x00\x00\x00WEBPVP8L\x0d\x00\x00\x00\x2f\x00\x00\x00\x10\x07\x10\x11\x11\x88\x88\xfe\x07\x00")'
mut "one photo serves two collections (identical bytes)" 'import shutil,sys;d=sys.argv[1]+"/data/web/geo-img/";shutil.copyfile(d+"finance.webp",d+"ancient.webp")'
mut "a photo is not a WebP" 'import sys;open(sys.argv[1]+"/data/web/geo-img/music.webp","wb").write(b"\xff\xd8\xff\xe0"+b"0"*20000)'
mut "a photo has the wrong width (hero at thumbnail size)" 'import shutil,sys;d=sys.argv[1]+"/data/web/geo-img/";shutil.copyfile(d+"port-t.webp",d+"port.webp")'
mut "a photo has a non-free licence" "import json,sys;p=sys.argv[1]+'/data/geo/collections-images.json';d=json.load(open(p));d['images']['nature']['license']='CC BY-NC 4.0';json.dump(d,open(p,'w'))"
mut "a photo has no author" "import json,sys;p=sys.argv[1]+'/data/geo/collections-images.json';d=json.load(open(p));d['images']['wine']['author']='';json.dump(d,open(p,'w'))"
mut "a photo has no Commons source page" "import json,sys;p=sys.argv[1]+'/data/geo/collections-images.json';d=json.load(open(p));d['images']['med']['source_url']='https://example.com/x.jpg';json.dump(d,open(p,'w'))"
mut "a collection has no photo entry" "import json,sys;p=sys.argv[1]+'/data/geo/collections-images.json';d=json.load(open(p));d['images'].pop('spiritual');json.dump(d,open(p,'w'))"
mut "the Collections page loads its photos from an image service again" "$(SUB data/web/geo-collections.html "geo-img/',thumb" "https://loremflickr.com/600/400/',thumb")"
mut "the overlay no longer shows the photo credit" "$(SUB data/web/geo-collections.html 'Wikimedia Commons' 'Wikimedia')"
mut "the Collections overlay is gone" "$(SUB data/web/geo-collections.html 'Cities Included' 'Cities')"
mut "a Collections theme is dropped" 'import json,sys;p=sys.argv[1]+"/data/geo/mytrips-themes.json";d=json.load(open(p));d.pop();json.dump(d,open(p,"w"))'
mut "the atlas page is out of sync with the data" "$(SUB data/web/geo-atlas.html 'Nothing recorded in' 'Nothing in')"
mut "the MyTrips data copy drifts from the pages" "$(SUB data/geo/travel-data.json '"city": "Sao Caetano do Sul"' '"city": "Sao Caetano"')"
mut "Geo loses its Timeline subpage" "${BJ}g=[p for p in P['pages'] if p['id']=='geo'][0];g['pages'].pop();$WB"
mut "Geo subpages are reordered (Atlas first)" "${BJ}g=[p for p in P['pages'] if p['id']=='geo'][0];g['pages'].insert(0,g['pages'].pop(2));$WB"
mut "Summary gets the map block back" "${GJ}g.append({'kind':'web_asset','url':'geo-atlas.html'});$WG"
mut "a Long Stay time is a day count again" "${GJ}[r['cells'].__setitem__(2,'268 days') for b in g if b.get('id')=='geo-long-stay-cities' for r in b['rows'] if r['cells'][0]=='Berlin'];$WG"
mut "a Long Stay bucket is wrong (Berlin up to 1 m)" "${GJ}[r['cells'].__setitem__(2,'Up to 1 m') for b in g if b.get('id')=='geo-long-stay-cities' for r in b['rows'] if r['cells'][0]=='Berlin'];$WG"
mut "a block of Geo before #1981 is lost (Long Stays bullets)" "${GJ}g=[b for b in g if b.get('title')!='Long Stays'];$WG"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
