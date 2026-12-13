#!/usr/bin/env bash
# Tester (#2053, owner order): Notify > Boards > Weather and Notify's subsections. Static contract over the sources (the render
# is pinned by WeatherBoard2053Test and NotifyXrayRow2053Test); each check is proven red by a mutation of a copy.
#   C1 the badge part draws only the kept lines (Weather = title + text, Hourly), the fixture records the removal
#   C2 the first block opens with the Summary title (city, country, coordinates, last update) above the persistent card
#   C3 the third table is the Map: yr.no's weather map on "<lat>,<lon>" in the fleet web view (CloudWeb BROWSER, declared in
#      1_cicd/src/data/webview-guard.json) after Hourly / Daily and before the badge part, with a link to the site
#   C4 every string the map and summary use is in values/ and values-es/
#   C5 Notify's rows are Cards, Boards, X-Ray Device; the X-Ray row keeps the #2033 pages in order
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
FILES="boards/weather/WeatherBoard.kt boards/weather/WeatherMap.kt"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
board, wmap = rd("boards/weather/WeatherBoard.kt"), rd("boards/weather/WeatherMap.kt")
fx = json.load(open(os.path.join(app, "app/src/test/resources/parity/weather-board-parity.json")))
kept = [i["id"] for i in fx["items"] if i["status"] == "kept"]
if kept != ["title", "text", "hourly"]: print("C1 the fixture keeps %r" % kept)
if "val BADGE_KEPT: List<String> = listOf(WeatherBadgeLines.TITLE, WeatherBadgeLines.TEXT, WeatherBadgeLines.HOURLY)" not in board:
    print("C1 the board's kept set is not Weather (title, text) and Hourly")
# #2061 the badge part went with everything after the map (owner-named removal, fixture removed_2061)
if "for (l in m.badge.lines)" in board: print("C1 the badge part is drawn again")
if not any(i["tag"] == fx["part"] for i in fx.get("removed_2061", {}).get("items", [])): print("C1 the fixture does not record the badge part as removed (2061)")
body = board[board.index("fun Content("):board.index("fun PersistentCard()")]
m = re.search(r"testTag\(WeatherBoardTags\.PERSISTENT\)\) \{\s*SummaryTitle\(m\)\s*persistentCard\(\)", body)
if not m: print("C2 the first block does not open with the Summary title above the card")
for k in ("city(m)", "m.country", "coords(m)", "updatedMs(m)", "R.string.wxboard_summary"):
    if k not in board: print("C2 the Summary title lacks %s" % k)
# #2106 Tables (the forecast) then Maps then Charts: the map is the last thing of the Maps section
i_f, i_m = body.find("Forecast(it, m.nowMs, m.zone, m.extras, seaFetch, onRetrySea)"), body.find("MapCard(m, mapView)")
after = re.sub(r"\s+", "", body[i_m:].split("val REMOVED_2061")[0]) if i_m >= 0 else ""
if not (0 <= i_f < i_m) or not after.startswith("MapCard(m,mapView)afterMap()}}"): print("C3 the Map is not the third and last table (%d %d)" % (i_f, i_m))
if 'const val SITE = "https://www.yr.no/en/map/weather"' not in wmap or '"%s/%.3f,%.3f", SITE, lat, lon' not in wmap:
    print("C3 the map URL is not yr.no's weather map on <lat>,<lon>")
if "CloudWeb.create(ctx, WebProfile.BROWSER)" not in wmap: print("C3 the map is not the fleet web view (BROWSER)")
if "open(ctx, url ?: WeatherMap.SITE)" not in board: print("C3 the map has no link to the site")
# #2061 nothing under the map inside its own table: the map box is the table's last statement, the link above it
mc = board[board.index("private fun MapCard("):board.index("private val BLUE")] if "private fun MapCard(" in board else ""
if not re.sub(r"\s+", "", mc).endswith("Box(Modifier.fillMaxWidth().padding(top=8.dp)){mapView(url)}}}}"): print("C3 something is drawn under the map in the map table")
if not (0 <= mc.find("WeatherBoardTags.MAP_LINK") < mc.find("mapView(url)")): print("C3 the link is not above the map")
if "wxboard_map_note" in board or "WeatherBoardTags.MAP_URL)" in board: print("C3 the removed URL line or note is drawn again")
g = json.load(open(os.path.join(app, "..", "1_cicd/src/data/webview-guard.json")))
if not any(u["file"].endswith("boards/weather/WeatherMap.kt") and u["profile"] == "BROWSER" for u in g["usages"]):
    print("C3 WeatherMap.kt is not declared in webview-guard.json")
for loc in ("values", "values-es"):
    s = open(os.path.join(app, "app/src/main/res", loc, "strings.xml")).read()
    for n in ("wxboard_summary", "wxboard_sum_unknown", "wxboard_sum_updated", "wxboard_sum_never", "wxboard_map", "wxboard_map_none", "wxboard_map_open"):
        if 'name="%s"' % n not in s: print("C4 %s lacks %s" % (loc, n))
bj = json.load(open(os.path.join(app, "build.json")))
sec = next(s for s in bj["ui"]["sections"] if s.get("id") == "communication")
rg = sec["row_groups"]
if [(r["id"], r["label"]) for r in rg] != [("cards", "Cards"), ("boards_a", "Boards"), ("xray_device", "X-Ray Device")]:
    print("C5 Notify rows are %r" % [(r["id"], r["label"]) for r in rg])
elif rg[2]["pages"] != ["boards-network", "boards-mesh", "boards-data", "boards-device", "boards-battery", "boards-xray"]:
    print("C5 the X-Ray Device row is %r" % rg[2]["pages"])
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "C1-C5 kept badge lines, Summary title, Map third with yr.no URL and link, strings, X-Ray Device row"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/w"; mkdir -p "$T/w/app/app/src/main/res/values" "$T/w/app/app/src/main/res/values-es" "$T/w/app/app/src/test/resources/parity" "$T/w/1_cicd/src/data"
  for f in $FILES; do mkdir -p "$T/w/app/$D/$(dirname "$f")"; cp "$APP/$D/$f" "$T/w/app/$D/$f"; done
  cp "$APP/build.json" "$T/w/app/build.json"; cp "$APP/app/src/main/res/values/strings.xml" "$T/w/app/app/src/main/res/values/"
  cp "$APP/app/src/main/res/values-es/strings.xml" "$T/w/app/app/src/main/res/values-es/"
  cp "$APP/app/src/test/resources/parity/weather-board-parity.json" "$T/w/app/app/src/test/resources/parity/"
  cp "$ROOT/1_cicd/src/data/webview-guard.json" "$T/w/1_cicd/src/data/"
  python3 -c "$3" "$T/w/$2"; r=$(check "$T/w/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mut "the board draws the badge lines again" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '            afterMap()' '            for (l in m.badge.lines) Unit\n            afterMap()')"
mut "the kept set loses Hourly" "app/$D/boards/weather/WeatherBoard.kt" "$(rep ', WeatherBadgeLines.HOURLY)' ')')"
mut "the fixture keeps a day row" "app/app/src/test/resources/parity/weather-board-parity.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));d['items'][2]['status']='kept';json.dump(d,open(p,'w'))"
mut "the Summary title dropped" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '                SummaryTitle(m)' '')"
mut "the Summary title loses the country" "app/$D/boards/weather/WeatherBoard.kt" "$(rep 'm.country?.trim()' 'null?.trim()')"
mut "the map moved above the forecast" "app/$D/boards/weather/WeatherBoard.kt" "import sys;p=sys.argv[1];s=open(p).read();a='                    MapCard(m, mapView)\n';assert a in s;s=s.replace(a,'',1);b='                TABLES -> m.full?.let { Forecast(it, m.nowMs, m.zone, m.extras, seaFetch, onRetrySea) }\n';assert b in s;s=s.replace(b,a+b,1);open(p,'w').write(s)"
mut "a part drawn after the map" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '            afterMap()' '            afterMap()\n            Cap(\"x\")')"
mut "the map ignores our coordinates" "app/$D/boards/weather/WeatherMap.kt" "$(rep '\"%s/%.3f,%.3f\", SITE, lat, lon' '\"%s\", SITE')"
mut "the map is a hand-built WebView" "app/$D/boards/weather/WeatherMap.kt" "$(rep 'CloudWeb.create(ctx, WebProfile.BROWSER)' 'android.webkit.WebView(ctx)')"
mut "a line under the map in its table" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { mapView(url) }\n            }' '                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { mapView(url) }\n            }\n            Cap(\"x\")')"
mut "the URL line back under the map" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '{ mapView(url) }' '{ mapView(url) }; Text(url, modifier = Modifier.testTag(WeatherBoardTags.MAP_URL))')"
mut "the link below the map again" "app/$D/boards/weather/WeatherBoard.kt" "import sys;p=sys.argv[1];s=open(p).read();a='.testTag(WeatherBoardTags.MAP_LINK))\n';i=s.index(a);j=s.rindex('\n',0,s.rindex('Text(stringResource(R.string.wxboard_map_open)',0,i))+1;blk=s[j:i+len(a)];s=s[:j]+s[i+len(a):];b='{ mapView(url) }\n            }\n';s=s.replace(b,b+blk,1);open(p,'w').write(s)"
mut "the map has no link" "app/$D/boards/weather/WeatherBoard.kt" "$(rep 'open(ctx, url ?: WeatherMap.SITE)' 'Unit')"
mut "the map usage undeclared" "1_cicd/src/data/webview-guard.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));d['usages']=[u for u in d['usages'] if 'WeatherMap' not in u['file']];json.dump(d,open(p,'w'))"
mut "a Spanish map string missing" "app/app/src/main/res/values-es/strings.xml" "$(rep 'name=\"wxboard_map_open\"' 'name=\"wxboard_map_openX\"')"
mut "the X-Ray row titled Boards again" "app/build.json" "$(rep '\"label\": \"X-Ray Device\", \"pages\"' '\"label\": \"Boards\", \"pages\"')"
mut "the X-Ray row loses Battery" "app/build.json" "$(rep '\"boards-battery\", \"boards-xray\"]}' '\"boards-xray\"]}')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
