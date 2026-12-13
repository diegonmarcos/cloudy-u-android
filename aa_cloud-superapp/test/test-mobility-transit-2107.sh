#!/usr/bin/env bash
# Tester (#2107, owner order): Notify > Boards > Mobility, the five transit cards after the Trip planner. Static contract over build.json and
# the sources (the selection, windows and parsing are pinned by TransitModel2107Test on recorded answers, the render and the Trip planner
# parity by TransitBoard2107Test, the colours by TransitStyleGuardTest); each check is proven red by a mutation of a copy.
#   T1 stack_mobility is the Trip planner (unchanged: kind, title, subtitle, url, note, rows Bus / Train / Airplane with no source) and then
#      board_transit cards city_bus, city_tram, bus, train, airplane in that order, titled City Bus, City Tram, Bus, Train, Airplane
#   T2 each card's declared limit (1 h, 1 h, 3 h, 3 h, 6 h), search_m, departure_radius_m, refresh_s (60 s city, 300 s others) and modes
#      equal Transit.Mode; the Overpass query holds each declared OSM filter
#   T3 the panel kind is dispatched to TransitCard.Body with the pull epoch and is pull-refreshable
#   T4 the sources are keyless (Overpass, Transitous with its attribution link) and match Transit's endpoints
#   T5 the BackgroundNet job mobility-transit and the store mobility-transit (shared_prefs/mobility_transit.xml) are declared and used
#   T6 every string the cards use is in values/ and values-es/
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
FILES="boards/mobility/Transit.kt boards/mobility/TransitStore.kt boards/mobility/TransitCard.kt launcher/AggregatorPanels.kt launcher/AggregatorModel.kt"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
model, store, card, panels, agg = (rd(p) for p in ("boards/mobility/Transit.kt", "boards/mobility/TransitStore.kt", "boards/mobility/TransitCard.kt",
    "launcher/AggregatorPanels.kt", "launcher/AggregatorModel.kt"))
bj = json.load(open(os.path.join(app, "build.json")))
mob = [p for s in bj["ui"]["sections"] if isinstance(s, dict) for p in s.get("stack_mobility", [])]
# T1
planner = {"kind": "board_mobility", "title": "Trip planner", "subtitle": "From, To, bus / train / airplane", "url": "https://www.rome2rio.com/map/{from}/{to}",
           "note": "Rome2Rio", "rows": [{"label": "Bus", "value": ""}, {"label": "Train", "value": ""}, {"label": "Airplane", "value": ""}]}
if not mob or mob[0] != planner: print("T1 the Trip planner changed: %r" % (mob[0] if mob else None))
cards = mob[1:]
want = [("city_bus", "City Bus"), ("city_tram", "City Tram"), ("bus", "Bus"), ("train", "Train"), ("airplane", "Airplane")]
if [(c.get("resource"), c.get("title")) for c in cards] != want or any(c.get("kind") != "board_transit" for c in cards):
    print("T1 transit cards %r" % [(c.get("kind"), c.get("resource"), c.get("title")) for c in cards])
# T2
enum = {m[1]: m for m in re.findall(r'([A-Z_]+)\("([a-z_]+)", ([\d_]+), ([\d_]+), (\d+), (\d+),\s*(?:\n\s*)?listOf\(([^)]*)\)\)', model)}
limits = {"city_bus": 60, "city_tram": 60, "bus": 180, "train": 180, "airplane": 360}
refresh = {"city_bus": 60, "city_tram": 60, "bus": 300, "train": 300, "airplane": 300}
for c in cards:
    r = c.get("resource"); e = enum.get(r)
    if not e: print("T2 %s is not a Transit.Mode" % r); continue
    num = lambda x: int(x.replace("_", ""))
    code = {"search_m": num(e[2]), "departure_radius_m": num(e[3]), "limit": num(e[4]), "refresh_s": num(e[5]), "modes": ",".join(re.findall(r'"([A-Z_]+)"', e[6]))}
    decl = {k: c.get(k) for k in code}
    if decl != code: print("T2 %s declared %r, code %r" % (r, decl, code))
    if c.get("limit") != limits[r] or c.get("refresh_s") != refresh[r]: print("T2 %s window %r refresh %r" % (r, c.get("limit"), c.get("refresh_s")))
q = model[model.index("fun overpassQuery("):model.index("fun overpassUrl(")] if "fun overpassQuery(" in model else ""
for f in ("[highway=bus_stop]", "[railway=tram_stop]", "[amenity=bus_station]", "[railway=station]", "[public_transport=station][train=yes]", "[aeroway=aerodrome][iata][icao]"):
    if f not in q: print("T2 the Overpass query lacks %s" % f)
# T3
if '"board_transit" -> com.diegonmarcos.superapp.boards.mobility.TransitCard.Body(panel.resource, state.pollEpoch, onOpen)' not in panels: print("T3 board_transit is not dispatched")
rk = agg[agg.index("REFRESHABLE_KINDS"):agg.index(")", agg.index("REFRESHABLE_KINDS"))] if "REFRESHABLE_KINDS" in agg else ""
if '"board_transit"' not in rk: print("T3 board_transit is not pull-refreshable")
if "LaunchedEffect(pull) { run(true) }" not in card or "repeatOnLifecycle(Lifecycle.State.RESUMED)" not in card or "tick(mode.refreshS * 1000L)" not in card or "var tick: suspend (Long) -> Unit = { delay(it) }" not in card:
    print("T3 the card does not refresh on open, pull and its cadence while shown")
if "MobilityPlaces.locate(ctx)" not in card: print("T3 the card does not use the board's location source")
# T4
src = cards[0].get("sources", []) if cards else []
if [s.get("id") for s in src] != ["stops", "departures"] or any(s.get("key") != "none" for s in src): print("T4 sources %r" % src)
else:
    if not src[0]["endpoint"].startswith("https://overpass-api.de/api/interpreter") or '"https://overpass-api.de/api/interpreter"' not in model: print("T4 the stops source")
    if not src[1]["endpoint"].startswith("https://api.transitous.org/api/v5/stoptimes?") or 'const val TRANSITOUS = "https://api.transitous.org/api/v5/stoptimes"' not in model: print("T4 the departures source")
    if src[1].get("attribution") != "https://transitous.org/sources/" or 'const val SOURCES_URL = "https://transitous.org/sources/"' not in model or "onOpen(Transit.SOURCES_URL)" not in card:
        print("T4 the Transitous attribution link")
# T5
jobs = {j["id"]: j for j in bj["background_network"]["jobs"]}
stores = {s["id"]: s for s in bj["background_network"]["stores"]}
if jobs.get("mobility-transit", {}).get("store") != "mobility-transit" or 'const val JOB = "mobility-transit"' not in store or "BackgroundNet.http(ctx, URL(url), JOB," not in store:
    print("T5 the mobility-transit job")
if stores.get("mobility-transit", {}).get("path") != "shared_prefs/mobility_transit.xml" or 'const val PREFS = "mobility_transit"' not in store: print("T5 the mobility-transit store")
# T6
used = set(re.findall(r'R\.string\.(board_transit_[a-z_]+)', card))
for loc in ("values", "values-es"):
    s = open(os.path.join(app, "app/src/main/res", loc, "strings.xml")).read()
    have = set(re.findall(r'name="(board_transit_[a-z_]+)"', s))
    if not used or used - have: print("T6 %s lacks %s" % (loc, sorted(used - have)))
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "T1-T6 Trip planner unchanged, five cards in order, declarations equal Transit.Mode, dispatch and refresh, sources, job and store, strings"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/w"; mkdir -p "$T/w/app/app/src/main/res/values" "$T/w/app/app/src/main/res/values-es"
  for f in $FILES; do mkdir -p "$T/w/app/$D/$(dirname "$f")"; cp "$APP/$D/$f" "$T/w/app/$D/$f"; done
  cp "$APP/build.json" "$T/w/app/build.json"; cp "$APP/app/src/main/res/values/strings.xml" "$T/w/app/app/src/main/res/values/"
  cp "$APP/app/src/main/res/values-es/strings.xml" "$T/w/app/app/src/main/res/values-es/"
  python3 -c "$3" "$T/w/$2"; r=$(check "$T/w/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mob="[s['stack_mobility'] for s in d['ui']['sections'] if isinstance(s,dict) and 'stack_mobility' in s][0]"
mut "a Trip planner mode gets a source" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m[0]['rows'][1]['value']='Transitous';json.dump(d,open(p,'w'))"
mut "the Trip planner loses its note" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m[0].pop('note');json.dump(d,open(p,'w'))"
mut "Train before Bus" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m[3],m[4]=m[4],m[3];json.dump(d,open(p,'w'))"
mut "the Airplane card dropped" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m.pop();json.dump(d,open(p,'w'))"
mut "the city tram window is 3 h" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m[2]['limit']=180;json.dump(d,open(p,'w'))"
mut "the code's airplane window is 3 h" "app/$D/boards/mobility/Transit.kt" "$(rep 'AIRPLANE(\"airplane\", 300_000, 3_000, 360,' 'AIRPLANE(\"airplane\", 300_000, 3_000, 180,')"
mut "the train refresh is 1 min in the code" "app/$D/boards/mobility/Transit.kt" "$(rep 'TRAIN(\"train\", 20_000, 200, 180, 300,' 'TRAIN(\"train\", 20_000, 200, 180, 60,')"
mut "the bus card loses COACH" "app/$D/boards/mobility/Transit.kt" "$(rep 'listOf(\"COACH\", \"BUS\")' 'listOf(\"BUS\")')"
mut "the query loses the tram stops" "app/$D/boards/mobility/Transit.kt" "$(rep '[railway=tram_stop]' '[railway=tram]')"
mut "the kind is not dispatched" "app/$D/launcher/AggregatorPanels.kt" "$(rep '\"board_transit\" -> ' '\"board_transitX\" -> ')"
mut "a pull does not refresh the cards" "app/$D/launcher/AggregatorModel.kt" "$(rep '\"board_transit\",' '')"
mut "no cadence while shown" "app/$D/boards/mobility/TransitCard.kt" "$(rep 'tick(mode.refreshS * 1000L)' 'tick(3_600_000L)')"
mut "a source needs a key" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));m=$mob;m[1]['sources'][1]['key']='api_key';json.dump(d,open(p,'w'))"
mut "the attribution link is gone" "app/$D/boards/mobility/TransitCard.kt" "$(rep 'onOpen(Transit.SOURCES_URL)' 'onOpen(\"\")')"
mut "the job undeclared" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));d['background_network']['jobs']=[j for j in d['background_network']['jobs'] if j['id']!='mobility-transit'];json.dump(d,open(p,'w'))"
mut "the store renamed in code" "app/$D/boards/mobility/TransitStore.kt" "$(rep 'const val PREFS = \"mobility_transit\"' 'const val PREFS = \"mobility_cache\"')"
mut "a Spanish string missing" "app/app/src/main/res/values-es/strings.xml" "$(rep 'name=\"board_transit_no_data\"' 'name=\"board_transit_no_dataX\"')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
