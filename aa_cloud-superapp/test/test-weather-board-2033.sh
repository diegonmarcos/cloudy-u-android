#!/usr/bin/env bash
# Tester (#2033 point 5 + amendment 2): Notify > Boards > Weather is the FULL weather data and a superset of the persistent
# Weather badge. Static contract over the sources (the render is pinned by WeatherBoard2033ComposeTest, the parser by
# WeatherFullTest); each check is proven red by a mutation of a copy.
# #2061 (owner order, owner-named removal recorded in parity/weather-board-parity.json removed_2061): the board draws nothing
# after the map. B3-B5 now hold that removal: the badge lines and the full source tables are absent from the board, while the
# badge still builds every line and the parser still reads every key (no data lost at the source).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
FILES="launcher/AggregatorPanels.kt boards/weather/WeatherBoard.kt boards/weather/WeatherFull.kt notificationcenter/WeatherBadgeService.kt notificationcenter/WeatherBadgeLines.kt notificationcenter/WeatherModel.kt"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
panels, board, full, svc, lines, model = (rd(p) for p in ("launcher/AggregatorPanels.kt", "boards/weather/WeatherBoard.kt",
    "boards/weather/WeatherFull.kt", "notificationcenter/WeatherBadgeService.kt", "notificationcenter/WeatherBadgeLines.kt", "notificationcenter/WeatherModel.kt"))
bj = json.load(open(os.path.join(app, "build.json")))
if not re.search(r'"board_weather" -> com\.diegonmarcos\.superapp\.boards\.weather\.WeatherBoard\.Board\(\)', panels):
    print("B1 the Weather board kind does not draw WeatherBoard")
if "WeatherBadgeLines.of(" not in svc or "lines.bigText" not in svc: print("B2 the badge does not post the shared WeatherBadgeLines")
if "WeatherBadgeLines.of(" not in board: print("B3 the board no longer reads the badge lines")
if "for (l in m.badge.lines)" in board: print("B3 the board still draws the badge lines (2061)")
for gone in ("Now(f)", "Hourly(f, m.zone)", "Daily(f, m.zone)", "Source(m)", "for ((concept, key) in f.missing)", "DayTimelinesCard("):
    if gone in board: print("B4 a section removed by #2061 is back: %s" % gone)
tail = board[board.find("MapCard(m, mapView)"):board.find("val REMOVED_2061")]
if re.sub(r"\s+", " ", tail).strip() != "MapCard(m, mapView) afterMap() } } /** * #2061 the parts the board drew after the map, by test tag, removed on the owner's order (listed in the ticket before the * removal and recorded in parity/weather-board-parity.json `removed_2061`): the badge part, the day timelines graphic, the * no-data card, Now, the fields MET Norway does not publish, the hourly table, the daily table and the source table. */":
    print("B4 something is drawn after the map")
if "fun ordered(keys: Set<String>)" not in full or "BLOCKS" not in full or "fun parse(" not in full:
    print("B5 the parser no longer orders and reads every key the source sends")
for k in ("updated_at", "units", "coordinates", "symbol_code"):
    if k not in full: print("B6 the parser no longer reads %s" % k)
if not re.search(r'"https://api\.met\.no/weatherapi/locationforecast/2\.0/complete\?lat=%\.4f&lon=%\.4f"', model):
    print("B7 the request is not the complete product")
prod = [p for p in bj["ui"]["notification_center"]["producers"] if p.get("id") == "weather_today"]
src = prod[0].get("source", {}) if prod else {}
if src.get("endpoint") != "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat={lat}&lon={lon}" or src.get("key") != "none":
    print("B8 build.json does not declare the weather request (complete, keyless)")
stack = [p for s in bj["ui"]["sections"] if isinstance(s, dict) for p in s.get("stack_weather", [])]
if not any(p.get("kind") == "board_weather" for p in stack): print("B9 stack_weather does not draw board_weather")
used = set(re.findall(r'R\.string\.(wxboard_[a-z_]+)', board))
for loc in ("values", "values-es"):
    s = open(os.path.join(app, "app/src/main/res", loc, "strings.xml")).read()
    have = set(re.findall(r'name="(wxboard_[a-z_]+)"', s))
    if used - have: print("B10 %s lacks %s" % (loc, sorted(used - have)))
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "B1-B10 board kind, shared badge lines, every section and key, request declared, strings"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/app/src/main/res/values" "$T/app/app/src/main/res/values-es"
  for f in $FILES; do mkdir -p "$T/app/$D/$(dirname "$f")"; cp "$APP/$D/$f" "$T/app/$D/$f"; done
  cp "$APP/build.json" "$T/app/build.json"; cp "$APP/app/src/main/res/values/strings.xml" "$T/app/app/src/main/res/values/"
  cp "$APP/app/src/main/res/values-es/strings.xml" "$T/app/app/src/main/res/values-es/"
  python3 -c "$3" "$T/app/$2"; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mut "board kind back to the day timelines card" "$D/launcher/AggregatorPanels.kt" "$(rep 'boards.weather.WeatherBoard.Board()' 'daytimelines.DayTimelinesCard()')"
mut "badge builds its own text again" "$D/notificationcenter/WeatherBadgeService.kt" "$(rep 'WeatherBadgeLines.of(' 'OwnLines.of(')"
mut "the board draws the badge lines again" "$D/boards/weather/WeatherBoard.kt" "$(rep '            afterMap()' '            afterMap()\n            for (l in m.badge.lines) Unit')"
mut "the hourly table back after the map" "$D/boards/weather/WeatherBoard.kt" "$(rep '            afterMap()' '            afterMap()\n            m.full?.let { f -> Hourly(f, m.zone) }')"
mut "a card drawn after the map" "$D/boards/weather/WeatherBoard.kt" "$(rep '            afterMap()' '            afterMap()\n            Cap(\"x\")')"
mut "the parser stops ordering keys" "$D/boards/weather/WeatherFull.kt" "$(rep 'fun ordered(keys: Set<String>)' 'fun orderedX(keys: Set<String>)')"
mut "request back to compact" "$D/notificationcenter/WeatherModel.kt" "$(rep '2.0/complete?lat=' '2.0/compact?lat=')"
mut "build.json request undeclared" build.json "import sys,json;p=sys.argv[1];d=json.load(open(p));[x.pop('source',None) for x in d['ui']['notification_center']['producers'] if x.get('id')=='weather_today'];json.dump(d,open(p,'w'))"
mut "a Spanish string missing" app/src/main/res/values-es/strings.xml "$(rep 'name="wxboard_map_open"' 'name="wxboard_map_openX"')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
