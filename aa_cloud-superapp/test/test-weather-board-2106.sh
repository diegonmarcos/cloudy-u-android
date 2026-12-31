#!/usr/bin/env bash
# Tester (#2106, owner order): Notify > Boards > Weather > Tables | Maps | Charts. Static contract over the sources (the render is pinned
# by WeatherBoard2106Test, the shaping by WeatherCharts2106Test, the colours by WeatherChartsStyleGuardTest); each check is proven red by
# a mutation of a copy.
#   D1 build.json board_weather declares sections tables, maps, charts and the metrics temp, precip, humidity, wind, tides, swell, in the
#      order WeatherBoard.SECTIONS / METRICS hold, and the Tables card draws the metric sections in that order
#   D2 the sections are drawn on the shared segment component (KitSegmented over SECTIONS) and the charts by the shared libs:ops OpsTimeChart
#   D3 build.json declares the three sources in order (MET locationforecast, MET sunrise, Open-Meteo Marine), keyless; the sun and sea
#      requests match WeatherSea's URLs (every marine variable), the sea source records why oceanforecast was rejected
#   D4 the BackgroundNet job weather-sea and the store weather-extras are declared; WeatherSea uses them; the badge service refreshes them
#   D5 every string the board and the charts use is in values/ and values-es/
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
FILES="boards/weather/WeatherBoard.kt boards/weather/WeatherChartsView.kt boards/weather/WeatherSea.kt notificationcenter/WeatherBadgeService.kt"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
board, view, sea, svc = (rd(p) for p in ("boards/weather/WeatherBoard.kt", "boards/weather/WeatherChartsView.kt",
    "boards/weather/WeatherSea.kt", "notificationcenter/WeatherBadgeService.kt"))
bj = json.load(open(os.path.join(app, "build.json")))
stack = [p for s in bj["ui"]["sections"] if isinstance(s, dict) for p in s.get("stack_weather", [])]
bw = next((p for p in stack if p.get("kind") == "board_weather"), {})
# D1
m = re.search(r'val SECTIONS: List<String> = listOf\(([^)]*)\)', board)
consts = dict(re.findall(r'const val (TABLES|MAPS|CHARTS) = "([a-z]+)"', board))
code_sections = [consts.get(x.strip(), "?") for x in m.group(1).split(",")] if m else []
if bw.get("sections") != ["tables", "maps", "charts"] or code_sections != bw.get("sections"):
    print("D1 sections: build.json %r, code %r" % (bw.get("sections"), code_sections))
m = re.search(r'val METRICS: List<String> = listOf\(([^)]*)\)', board)
code_metrics = re.findall(r'"([a-z]+)"', m.group(1)) if m else []
want = ["temp", "precip", "humidity", "wind", "tides", "swell"]
if bw.get("metrics") != want or code_metrics != want: print("D1 metrics: build.json %r, code %r" % (bw.get("metrics"), code_metrics))
fc = board[board.index("private fun Forecast("):board.index("private fun NowHeader(")] if "private fun Forecast(" in board else ""
drawn = re.findall(r'^\s+Section\("([a-z]+)"', fc, re.M)
if drawn != want: print("D1 the Tables card draws the metric sections %r" % drawn)
# D2
if "KitSegmented(SECTIONS.map" not in board or "tag = WeatherBoardTags.SECTIONS" not in board: print("D2 the sections are not the shared KitSegmented")
if "import com.diegonmarcos.superapp.uikit.KitSegmented" not in board: print("D2 KitSegmented is not the ui-kit one")
if "CHARTS -> WeatherChartsView.Charts(m, seaFetch, onRetrySea)" not in board: print("D2 the Charts section does not draw WeatherChartsView")
if view.count("OpsTimeChart(") < 3 or "import com.diegonmarcos.superapp.ops.charts.OpsTimeChart" not in view: print("D2 the charts are not the shared OpsTimeChart")
if re.search(r'\bCanvas\(', view): print("D2 the Charts section draws its own Canvas instead of the shared chart")
kit = os.path.join(app, "..", "ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/OpsTimeChart.kt")
if not os.path.isfile(kit) or "fun OpsTimeChart(" not in open(kit).read(): print("D2 libs:ops OpsTimeChart is missing")
# D3
src = bw.get("sources", [])
if [s.get("id") for s in src] != ["forecast", "sun", "sea"]: print("D3 sources order %r" % [s.get("id") for s in src])
else:
    if any(s.get("key") != "none" for s in src): print("D3 a source needs a key")
    if src[0]["endpoint"] != "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat={lat}&lon={lon}": print("D3 forecast endpoint")
    if not src[1]["endpoint"].startswith("https://api.met.no/weatherapi/sunrise/3.0/sun?") or '"https://api.met.no/weatherapi/sunrise/3.0/sun?lat=%.4f&lon=%.4f&date=%s&offset=%s"' not in sea:
        print("D3 the sun request is not MET sunrise 3.0")
    vars_ = re.search(r'val SEA_VARS = listOf\(([^)]*)\)', sea)
    code_vars = re.findall(r'"([a-z_]+)"', vars_.group(1)) if vars_ else []
    m2 = re.search(r'hourly=([a-z_,]+)', src[2]["endpoint"])
    if not m2 or m2.group(1).split(",") != code_vars or "sea_level_height_msl" not in code_vars or "swell_wave_period" not in code_vars:
        print("D3 the sea variables differ: build.json %r, code %r" % (m2.group(1) if m2 else None, code_vars))
    if '"https://marine-api.open-meteo.com/v1/marine?latitude=%.4f&longitude=%.4f&hourly=%s&timezone=GMT&forecast_days=%d"' not in sea or not src[2]["endpoint"].startswith("https://marine-api.open-meteo.com/v1/marine?"):
        print("D3 the sea request is not Open-Meteo Marine")
    if "oceanforecast" not in src[2].get("rejected", ""): print("D3 the sea source does not record why oceanforecast was rejected")
# D4
jobs = {j["id"]: j for j in bj["background_network"]["jobs"]}
stores = {s["id"]: s for s in bj["background_network"]["stores"]}
if "weather-sea" not in jobs or 'const val JOB = "weather-sea"' not in sea or "BackgroundNet.http(ctx, URL(url), JOB," not in sea: print("D4 the weather-sea job")
if stores.get("weather-extras", {}).get("path") != "shared_prefs/weather_extras.xml" or 'const val PREFS = "weather_extras"' not in sea: print("D4 the weather-extras store")
if "WeatherSea.refresh(this, loc.lat, loc.lon)" not in svc: print("D4 the badge service does not refresh the sea and sun data")
# D5
used = set(re.findall(r'R\.string\.(wxboard_[a-z_]+)', board + view))
for loc in ("values", "values-es"):
    s = open(os.path.join(app, "app/src/main/res", loc, "strings.xml")).read()
    have = set(re.findall(r'name="(wxboard_[a-z_]+)"', s))
    if used - have: print("D5 %s lacks %s" % (loc, sorted(used - have)))
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "D1-D5 sections and metrics declared and drawn in order, shared segment and chart, sources, job and store, strings"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/w"; mkdir -p "$T/w/app/app/src/main/res/values" "$T/w/app/app/src/main/res/values-es" "$T/w/ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts"
  for f in $FILES; do mkdir -p "$T/w/app/$D/$(dirname "$f")"; cp "$APP/$D/$f" "$T/w/app/$D/$f"; done
  cp "$APP/build.json" "$T/w/app/build.json"; cp "$APP/app/src/main/res/values/strings.xml" "$T/w/app/app/src/main/res/values/"
  cp "$APP/app/src/main/res/values-es/strings.xml" "$T/w/app/app/src/main/res/values-es/"
  cp "$ROOT/ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/OpsTimeChart.kt" "$T/w/ab_cloud-libs-shared/libs/ops/src/commonMain/kotlin/com/diegonmarcos/superapp/ops/charts/"
  python3 -c "$3" "$T/w/$2"; r=$(check "$T/w/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mut "Charts before Maps in the code" "app/$D/boards/weather/WeatherBoard.kt" "$(rep 'listOf(TABLES, MAPS, CHARTS)' 'listOf(TABLES, CHARTS, MAPS)')"
mut "build.json sections reordered" "app/build.json" "$(rep '\"sections\": [\"tables\", \"maps\", \"charts\"]' '\"sections\": [\"maps\", \"tables\", \"charts\"]')"
mut "a metric dropped from the order" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '\"wind\", \"tides\", \"swell\")' '\"wind\", \"tides\")')"
mut "Wind drawn before Humidity" "app/$D/boards/weather/WeatherBoard.kt" "import sys;p=sys.argv[1];s=open(p).read();i=s.index('            Section(\"humidity\"');j=s.index('            Section(\"wind\"');k=s.index('            // #2106 Tides and Swell');h=s[i:j];w=s[j:k];s=s[:i]+w+h+s[k:];open(p,'w').write(s)"
mut "the Swell card removed" "app/$D/boards/weather/WeatherBoard.kt" "$(rep '            Section(\"swell\"' '            SectionX(\"swell\"')"
mut "sections drawn by a hand-made row" "app/$D/boards/weather/WeatherBoard.kt" "$(rep 'KitSegmented(SECTIONS.map' 'MyPills(SECTIONS.map')"
mut "a chart drawn on its own Canvas" "app/$D/boards/weather/WeatherChartsView.kt" "$(rep '            // 2. wind strength' '            Canvas(Modifier) {}\n            // 2. wind strength')"
mut "the sea source loses sea level" "app/$D/boards/weather/WeatherSea.kt" "$(rep '\"swell_wave_direction\", \"sea_level_height_msl\")' '\"swell_wave_direction\")')"
mut "sources out of order" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));b=[x for s in d['ui']['sections'] if isinstance(s,dict) for x in s.get('stack_weather',[]) if x.get('kind')=='board_weather'][0];b['sources'].reverse();json.dump(d,open(p,'w'))"
mut "the rejection reason dropped" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));b=[x for s in d['ui']['sections'] if isinstance(s,dict) for x in s.get('stack_weather',[]) if x.get('kind')=='board_weather'][0];b['sources'][2].pop('rejected');json.dump(d,open(p,'w'))"
mut "the job undeclared" "app/build.json" "import sys,json;p=sys.argv[1];d=json.load(open(p));d['background_network']['jobs']=[j for j in d['background_network']['jobs'] if j['id']!='weather-sea'];json.dump(d,open(p,'w'))"
mut "the badge stops refreshing the extras" "app/$D/notificationcenter/WeatherBadgeService.kt" "$(rep 'WeatherSea.refresh(this, loc.lat, loc.lon)' 'Unit')"
mut "a Spanish chart string missing" "app/app/src/main/res/values-es/strings.xml" "$(rep 'name=\"wxboard_ch_sea\"' 'name=\"wxboard_ch_seaX\"')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
