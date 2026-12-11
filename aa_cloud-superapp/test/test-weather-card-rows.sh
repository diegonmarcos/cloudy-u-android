#!/usr/bin/env bash
# Tester (#1907): the Persistent Weather card draws NOTHING between its title and the graphic, then the seven declared rows
# (two columns) below it, in order, with the declared labels; what left the gap lives in the detail view (nothing dropped).
# Static contract over the sources (the render is pinned by WeatherRowsTest); each check is proven red by a mutation of a copy.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
TD=app/src/test/java/com/diegonmarcos/superapp/daytimelines
check() { python3 - "$1" <<'PY'
import os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
rows, card, tl = rd("daytimelines/WeatherRows.kt"), rd("launcher/BadgeCards.kt"), rd("daytimelines/DayTimelinesCard.kt")
want = [("sun_moon", "Sun: Dawn / Sunrise / Sunset / Dusk", "Moon: Rise / Set"), ("temp", "Temp: min / max", "Feels like: min / max"),
        ("humid_wind", "Humidity: min / max", "Wind: min / max"), ("precip_uv", "Precipitation: probability / amount", "UV index"),
        ("pressure_dew", "Pressure: min / max", "Dew point: min~max (comfort)"), ("phase_zodiac", "Moon phase", "Sun zodiac / Moon zodiac"), ("update_place", "Last update: time", "Location")]
got = re.findall(r'Triple\("([a-z_]+)", "([^"]*)", "([^"]*)"\)', rows)
if got != want: print("W1 rows/labels/order differ from the ticket: %s" % got)
# #2088 the card's rows: the text rows only for a non-weather badge, then the day timelines with the rows and the detail view;
# the Weather card's title is blank once opened (nothing between its app row and the graphic, #1907)
K = ("if (!weather) rows += textRows(", "if (weather) rows += padded", "WeatherRowsBlock(d.badge.id, snap)", "WeatherDetail(d)",
     'title = if (weather && stage != CardStage.COLLAPSED) ""')
i = {k: card.find(k) for k in K}
if min(i.values()) < 0: print("W2 missing: %s" % [k for k, v in i.items() if v < 0])
elif not (i[K[0]] < i[K[1]] < i[K[2]] < i[K[3]] < i[K[4]]):
    print("W2 the guarded text rows, the graphic, the rows and the blank title are not in that order")
j = (tl.find("LegendRow(m.legend"), tl.find("footer?.invoke(snap)"), tl.find("val notes ="))
if min(j) < 0 or not (j[0] < j[1] < j[2]): print("W3 the footer rows are not drawn after the graphic")
body = tl[tl.find("internal fun DayTimelinesBody"):].split("\nprivate fun ")[0]
if body.count("footer?.invoke(") != 1: print("W8 the footer is drawn from %d call sites: its remembered state (the open Details view) is lost when the snapshot loads (#2026)" % body.count("footer?.invoke("))
if "17.625 * tC / (243.04 + tC)" not in rows or "243.04 * g / (17.625 - g)" not in rows: print("W5 dew point is not Magnus-Tetens with a = 17.625, b = 243.04")
if not re.search(r'DEW_BANDS.*?Double\.NEGATIVE_INFINITY to "Dry and crisp".*?10\.0 to "Comfortable".*?16\.0 to "Noticeably humid".*?21\.0 to "Muggy and oppressive"', rows, re.S): print("W6 dew point bands differ from the declared 10 / 16 / 21 C bands")
svc = rd("notificationcenter/WeatherBadgeService.kt")
# #2033 the badge's lines are assembled in WeatherBadgeLines (the list the Weather board draws too); the service posts them.
bl = rd("notificationcenter/WeatherBadgeLines.kt")
if "WeatherBadgeLines.of(" not in svc or "WeatherRows.notificationText(" not in bl or "WeatherRows.rows(" not in bl: print("W7 the notification's expanded text is not built from WeatherRows")
# W9 the layout test reads the card only after both snapshot loads landed, never idling inside a waitUntil condition
# (a load landing during the reads' idling threw "performMeasureAndLayout called during measure layout", Ship SuperApp 47469028093;
# #2053: still raced inside showKit's idle, Ship SuperApp 47554805715, so the loads are now handed over on the main thread without
# dispatching, both landed and on the main thread asserted right after the first idle)
tt = open(os.path.join(app, "app/src/test/java/com/diegonmarcos/superapp/daytimelines/WeatherRowsTest.kt")).read()
lay = tt[tt.find("fun `nothing is drawn between the title"):].split("@Test fun")[0]
if "DayTimelinesSource.load = loads.load(dispatch = false)" not in lay or 'assertEquals("both loads landed before the first idle ended", 2, loads.landed.get())' not in lay \
        or "loads.threads.all { it == mainThread }" not in lay:
    print("W9 the layout test reads the card before both snapshot loads landed (or lets them land off the main thread)")
if re.search(r"waitUntil\([^)]*\)\s*\{[^}]*waitForIdle", tt): print("W9 a waitUntil condition calls waitForIdle (nested measure during a pending layout)")
det = card[card.find("private fun WeatherDetail"):].split("\n/**")[0]
for need in ("d.headline", "d.sub", "d.subText", "d.progress", "d.lines"):
    if need not in det: print("W4 the detail view dropped %s" % need)
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "W1-W8 rows, labels, order, empty gap, detail view, one footer call site"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/$D/daytimelines" "$T/app/$D/launcher" "$T/app/$D/notificationcenter"
  for f in daytimelines/WeatherRows.kt daytimelines/DayTimelinesCard.kt launcher/BadgeCards.kt notificationcenter/WeatherBadgeService.kt notificationcenter/WeatherBadgeLines.kt; do cp "$APP/$D/$f" "$T/app/$D/$f"; done
  mkdir -p "$T/app/$TD"; cp "$APP/$TD/WeatherRowsTest.kt" "$T/app/$TD/"
  case "$2" in /*) python3 -c "$3" "$T/app$2" ;; *) python3 -c "$3" "$T/app/$D/$2" ;; esac; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
R=daytimelines/WeatherRows.kt; B=launcher/BadgeCards.kt; C=daytimelines/DayTimelinesCard.kt
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s;open(p,'w').write(s.replace('$1','$2',1))"; }
mut "a label renamed" $R "$(rep 'Temp: min / max' 'Temperature')"
mut "two rows swapped" $R "import sys;p=sys.argv[1];s=open(p).read();a=s.index('        Triple(\"temp\"');b=s.index('        Triple(\"humid_wind\"');c=s.index('        Triple(\"precip_uv\"');open(p,'w').write(s[:a]+s[b:c]+s[a:b]+s[c:])"
mut "max / min order restored" $R "$(rep 'Temp: min / max' 'Temp: max / min')"
mut "wind pair back to max / min" $R "$(rep 'Wind: min / max' 'Wind: max / min')"
mut "dew point pair back to a single value" $R "$(rep 'Dew point: min~max (comfort)' 'Dew point')"
mut "Magnus constant changed" $R "$(rep '17.625 * tC' '17.62 * tC')"
mut "dew band boundary moved" $R "$(rep '16.0 to "Noticeably humid"' '17.0 to "Noticeably humid"')"
mut "notification no longer built from WeatherRows" notificationcenter/WeatherBadgeLines.kt "$(rep 'WeatherRows.notificationText(' 'String.format(')"
mut "the service no longer posts the shared badge lines" notificationcenter/WeatherBadgeService.kt "$(rep 'WeatherBadgeLines.of(' 'WeatherBadgeLinesX(')"
mut "pressure row dropped" $R "$(rep '        Triple("pressure_dew", "Pressure: min / max", "Dew point: min~max (comfort)"),' '')"
mut "pressure row moved before precipitation" $R "import sys;p=sys.argv[1];s=open(p).read();a=s.index('        Triple(\"precip_uv\"');b=s.index('        Triple(\"pressure_dew\"');c=s.index('        Triple(\"phase_zodiac\"');open(p,'w').write(s[:a]+s[b:c]+s[a:b]+s[c:])"
mut "a row dropped" $R "$(rep '        Triple("update_place", "Last update: time", "Location"),' '')"
mut "headline drawn between title and graphic again" $B "$(rep 'if (weather && stage != CardStage.COLLAPSED)' 'if (false)')"
mut "rows drawn before the graphic" $C "$(rep 'footer?.invoke(snap)' '')"
mut "the footer drawn from a second call site while loading (#2026)" $C "$(rep 'modifier = Modifier.testTag(DayTimelinesTags.STATUS))' 'modifier = Modifier.testTag(DayTimelinesTags.STATUS)); footer?.invoke(null)')"
mut "the detail view loses the hourly lines" $B "$(rep 'for (l in d.lines) Row(Modifier.fillMaxWidth().padding(top = 4.dp))' 'for (l in emptyList<BadgeCardData.Line>()) Row(Modifier.fillMaxWidth().padding(top = 4.dp))')"
WT=/$TD/WeatherRowsTest.kt
mut "the layout test dispatches its loads to IO again (W9)" $WT "$(rep 'loads.load(dispatch = false)' 'loads.load(dispatch = true)')"
mut "the layout test no longer checks both loads landed (W9)" $WT "$(rep 'assertEquals(\"both loads landed before the first idle ended\", 2, loads.landed.get())' 'Unit')"
mut "waitForIdle inside a wait condition (W9)" $WT "$(rep '        compose.waitForIdle()\n        assertEquals(' '        compose.waitUntil(10_000) { compose.waitForIdle(); true }\n        assertEquals(')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
