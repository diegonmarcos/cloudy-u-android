#!/usr/bin/env bash
# #2053 Notify > Boards > Weather and Notify's subsections on a REAL emulator: the shipped x86_64 APK, the real yr.no map in the
# board's web view and the real browser hand-off. The AVD has no Cloud Nav (the location owner), so the weather store is seeded
# the way the badge leaves it after a fetch: a position fix (Oslo, 59.9139, 10.7522) and a live MET Norway locationforecast
# answer fetched here, written to the app's own SharedPreferences (the APK is debuggable: run-as) before the first start.
#   bash aa_cloud-superapp/test/emulator-weather-board-2053.sh <superapp.apk> <out dir>
# Walk (each step photographed, PNG + uiautomator XML in <out dir>):
#   W1 page:communication/boards-weather: Notify's strips are titled Cards, Boards, X-Ray Device (the X-Ray pages under the last)
#   W2 the first table's title line: Summary, the place, 59.914, 10.752 and "updated HH:MM"
#   W3 #2061 removed the badge part: "Persistent Weather badge" is drawn nowhere on the board (any section)
#   W6 #2106 the sections Tables | Maps | Charts; Tables (shown first) has the metric cards Temperature, Precipitation, Humidity, Wind,
#      Tides, Swell in that order
#   W4 #2106 a tap on the Maps section: the Maps table with the web view on https://www.yr.no/en/map/weather/59.914,10.752
#   W5 the link opens the yr.no page in the browser (an ACTION_VIEW for that URL leaves the app)
#   W7 #2106 a tap on the Charts section: the three charts (titles and legends) and the sources line; the first-open fetch ran (the
#      sea part says "No sea data here" or draws the sea legend, never "Sea data not fetched yet" once it settled)
# Exit 1 on any failed step.
set -u
APK=$1; OUT=$2; PKG=com.diegonmarcos.superapp
LAT=59.9139; LON=10.7522; URL="https://www.yr.no/en/map/weather/59.914,10.752"
mkdir -p "$OUT"
fail=0
adb wait-for-device
wake() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true; }
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 2147483647 || true
adb shell locksettings set-disabled true >/dev/null 2>&1 || true
wake
adb install -r -g "$APK" || { echo "::error::install failed"; exit 2; }
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW deny || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true

# seed the weather store (WeatherFixStore, prefs weather_last_fix) with a fix and a live MET answer, before the first start
NOW=$(( $(date +%s) * 1000 ))
curl -sf --max-time 60 -A "cloudy-u-android-ci/2053 github.com/diegonmarcos/cloudy-u-android" \
  "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat=$LAT&lon=$LON" -o "$OUT/met.json" \
  || { echo "::error::MET Norway answered nothing"; exit 2; }
python3 - "$OUT/met.json" "$OUT/weather_last_fix.xml" "$LAT" "$LON" "$NOW" <<'PY'
import struct, sys
from xml.sax.saxutils import escape, quoteattr
body, out, lat, lon, now = open(sys.argv[1]).read(), sys.argv[2], float(sys.argv[3]), float(sys.argv[4]), int(sys.argv[5])
bits = lambda d: struct.unpack('<q', struct.pack('<d', d))[0]
rows = [('long', 'lat', bits(lat)), ('long', 'lon', bits(lon)), ('float', 'acc', 25.0), ('long', 'time', now - 300_000),
        ('long', 'f_lat', bits(lat)), ('long', 'f_lon', bits(lon)), ('long', 'body_ms', now - 600_000)]
x = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", "<map>"]
x += ['    <%s name="%s" value="%s" />' % r for r in rows]
x += ['    <string name="src">network</string>', '    <string name="place">Oslo</string>', '    <string name="body">%s</string>' % escape(body), "</map>"]
open(out, "w").write("\n".join(x) + "\n")
PY
adb shell am force-stop "$PKG"
adb shell "run-as $PKG mkdir -p shared_prefs"
adb shell "run-as $PKG sh -c 'cat > shared_prefs/weather_last_fix.xml'" < "$OUT/weather_last_fix.xml"
n=$(adb shell "run-as $PKG sh -c 'wc -c < shared_prefs/weather_last_fix.xml'" | tr -dc 0-9)
echo "seeded weather_last_fix.xml: ${n:-0} bytes (local $(wc -c < "$OUT/weather_last_fix.xml"))"
[ "${n:-0}" -gt 1000 ] || { echo "::error::could not seed the weather store"; exit 2; }

read -r SW SH < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
echo "screen ${SW}x${SH}"
# uiautomator's dump throws (NPE in its NAF check) while a web view is still building its accessibility tree (run 47560096955):
# retry for up to ~40 s, the map page settles
dump() { local i; for i in $(seq 1 ${DUMP_TRIES:-8}); do adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; grep -q '<node' "$OUT/ui.xml" && return 0; sleep 5; done; echo "dump failed"; }
cap() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null; dump; cp "$OUT/ui.xml" "$OUT/$1.xml"; }
# centre of the first node whose text or content-desc starts with $1 (equals $1 when $2 = exact; empty when absent)
centre() { python3 - "$OUT/ui.xml" "$1" "${2:-prefix}" <<'PY'
import re, sys, html
xml, want, mode = open(sys.argv[1], encoding="utf-8", errors="ignore").read(), sys.argv[2], sys.argv[3]
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n); d = re.search(r' content-desc="([^"]*)"', n)
    vals = [html.unescape(x.group(1)) for x in (t, d) if x]
    if any((v == want if mode == "exact" else v.startswith(want)) for v in vals if v):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            if y2 > y1: print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
}
texts() { python3 - "$1" <<'PY'
import re, sys, html
for m in re.finditer(r' (?:text|content-desc)="([^"]+)"', open(sys.argv[1], encoding="utf-8", errors="ignore").read()): print(html.unescape(m.group(1)))
PY
}
# swipes run in the card's left margin: a finger on the map pans the map (it keeps the gesture, as on a phone), which held the
# board still in run 47574453096
scroll() { adb shell input swipe 70 $((SH * $1 / 100)) 70 $((SH * $2 / 100)) 500; }
# scroll down until a node starting with $1 sits in the upper part of the screen; prints its centre
find_text() { local i xy; for i in $(seq 1 14); do dump; xy=$(centre "$1" "${2:-prefix}"); if [ -n "$xy" ]; then set -- $xy; [ "$2" -lt $((SH * 70 / 100)) ] && { echo "$1 $2"; return 0; }; fi; scroll 75 40; sleep 1.2; done; return 1; }

# a live logcat on the host: the first runs (47556799517) lost the emulator within 10 s of the app's start, so the last lines before
# any such loss are kept here even when the device is gone
adb logcat -c || true
( adb logcat -v time > "$OUT/logcat-live.txt" 2>/dev/null & )
# the SuperApp is the home app on the walks that open its pages (emulator-categories.sh, emulator-battery-usage.sh): without the
# role the launcher took focus right after MainActivity was displayed (run 47562376745)
adb shell cmd package set-home-activity "$PKG/.HomeActivity" || true
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" 0 || true
wake; adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 12
wake; adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:communication/boards-weather" >/dev/null; sleep 12
adb get-state >/dev/null 2>&1 || { echo "::error::the emulator was lost after the app started (see logcat-live.txt)"; tail -60 "$OUT/logcat-live.txt"; exit 1; }
for i in 1 2 3; do dump; xy=$(centre "Skip"); [ -z "$xy" ] && break; cp "$OUT/ui.xml" "$OUT/w0-prompt-$i.xml"; adb shell input tap $xy; sleep 2; done
# a skipped first-run prompt left the app in run 47560096955 (the launcher was on top): open the board again and check it has focus
focus() { adb shell dumpsys window | grep -m1 -E "mCurrentFocus|mFocusedApp" | tr -s ' '; }
for i in 1 2 3; do
  f=$(focus); echo "focus: $f"; echo "$f" | grep -q "$PKG" && break
  wake; adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:communication/boards-weather" >/dev/null; sleep 10
  dump; xy=$(centre "Skip"); [ -n "$xy" ] && { cp "$OUT/ui.xml" "$OUT/w0-reprompt-$i.xml"; adb shell input tap $xy; sleep 3; }
done
focus | grep -q "$PKG" || { cap 2053-w0-not-in-app; echo "::error::SuperApp is not in front"; exit 1; }
sleep 20   # the map's web view loads before any dump
# evidence first, whatever the dumps do: the board from the top, one shot per scroll step
for i in 1 2 3 4 5 6 7 8; do adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2053-board-0$i.png" >/dev/null; scroll 80 35; sleep 3; done
adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:communication/boards-weather" >/dev/null; sleep 4
for i in 1 2 3 4 5 6 7 8 9 10; do scroll 30 85; done; sleep 2

# uiautomator's dump throws while the map's web view is on screen (runs 47560096955, 47565136968): the map is photographed when
# the dumps start failing, the badge part is read once the map has scrolled out again, and the link (between the map and the
# badge part) is found by scrolling back up in small steps until it shows while the map is still above the viewport.
DUMP_TRIES=2

# W2 the Summary title line (and W1 from the same dump: the three strips stay on screen at every scroll position)
if find_text "Summary" >/dev/null; then
  cap 2053-w2-summary
  T=$(texts "$OUT/2053-w2-summary.xml")
  echo "$T" | grep -q "59.914, 10.752" && echo "$T" | grep -q "updated [0-9][0-9]:[0-9][0-9]" \
    && echo "ok W2 Summary: $(echo "$T" | grep -A3 -x Summary | tr '\n' ' ')" || { echo "::error::W2 the Summary line lacks the coordinates or the update time"; fail=1; }
  cp "$OUT/2053-w2-summary.png" "$OUT/2053-w1-notify-rows.png"
  # the row labels: Cards, Boards (row A's label can sit under its scrolled strip, so it is checked on the screenshot), and
  # X-Ray Device directly before the Network chip
  # the row labels are drawn beside the strips; only X-Ray Device (the #2053 rename) is in the accessibility tree, as the label of
  # the strip that starts with Network (Cards / Boards are checked on the screenshot)
  echo "$T" | grep -qx "Cards" || echo "W1 note: the Cards label is not in the dump (see 2053-w1-notify-rows.png)"
  if echo "$T" | tr '\n' '|' | grep -qE "\|X-Ray Device\|Network\|"; then
    echo "ok W1 Notify rows: X-Ray Device over Network, Mesh, Data, Device, Battery"
  else echo "::error::W1 Notify's row titles: $(echo "$T" | head -30 | tr '\n' '|')"; fail=1; fi
else cap 2053-w2-no-summary; echo "::error::W2 no Summary title on the board"; fail=1; fi

# helpers for the #2106 sections: back to the board's top, then tap the section named $1 (the segment label, exact text)
top_of_board() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do scroll 30 85; done; sleep 2; }
# the segment row sits under the Summary block: look for it on screen after small scrolls up, then small scrolls down (a big step
# skipped it in run 49093141214); tap it once it shows anywhere between the strips and the bottom bar
on_screen() { local xy; dump; xy=$(centre "$1" exact); [ -n "$xy" ] || return 1; set -- $xy; [ "$2" -gt $((SH * 10 / 100)) ] && [ "$2" -lt $((SH * 90 / 100)) ] && echo "$1 $2"; }
section() { local i xy=""; top_of_board
  for i in $(seq 1 12); do xy=$(on_screen "$1") && break; xy=""; scroll 30 50; sleep 1.2; done
  [ -z "$xy" ] && for i in $(seq 1 30); do xy=$(on_screen "$1") && break; xy=""; scroll 70 52; sleep 1.2; done
  [ -n "$xy" ] || { cap "2106-no-$1"; echo "::error::no $1 section segment"; return 1; }
  adb shell input tap $xy; sleep 4; echo "tapped section $1 at $xy"; }
badge_part_seen=0
note_badge() { echo "$1" | grep -qx "Persistent Weather badge" && badge_part_seen=1; }

# W6 Tables (the first section): the metric cards in order, collected over one pass down
order=""
for i in $(seq 1 30); do
  dump; T=$(texts "$OUT/ui.xml" 2>/dev/null); note_badge "$T"
  for c in Temperature Precipitation Humidity Wind Tides Swell; do
    echo "$T" | grep -qx "$c" && ! echo " $order " | grep -q " $c " && order="$order $c"
  done
  [ "$(echo $order | wc -w)" -ge 6 ] && break
  scroll 70 45; sleep 1.5
done
adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2106-w6-tables.png" >/dev/null
if [ "$(echo $order)" = "Temperature Precipitation Humidity Wind Tides Swell" ]; then echo "ok W6 Tables metric cards: $order"
else echo "::error::W6 Tables metric cards in order: '$order'"; fail=1; fi

# W4 / W5 the Maps section: the map table and its link
w4=0; w5=0
if section Maps; then
  for i in $(seq 1 30); do
    dump; adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/step.png" >/dev/null
    T=$(texts "$OUT/ui.xml" 2>/dev/null); note_badge "$T"
    if [ "$w4" = 0 ] && { echo "$T" | grep -qF "$URL" || grep -q 'android.webkit.WebView' "$OUT/ui.xml"; }; then
      sleep 20; dump
      adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2053-w4-map.png" >/dev/null; cp "$OUT/ui.xml" "$OUT/2053-w4-map.xml"
      T=$(texts "$OUT/ui.xml" 2>/dev/null)
      echo "$T" | grep -qx "Maps" && echo "ok W4 the table is titled Maps" || echo "W4 note: the Maps title is not in this dump"
      grep -q 'android.webkit.WebView' "$OUT/ui.xml" && echo "ok W4 the web view is on screen" || echo "W4 note: no web view node in the dump"
      echo "W4 page text: $(echo "$T" | grep -iE '59\.914|Geographical|weather' | head -4 | tr '\n' '|')"
      w4=1
    fi
    xy=$(centre "Open yr.no weather map")
    if [ "$w5" = 0 ] && [ -n "$xy" ]; then
      cp "$OUT/step.png" "$OUT/2053-w5-before.png"
      adb logcat -c || true
      adb shell input tap $xy; sleep 12
      adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2053-w5-link.png" >/dev/null
      adb logcat -d > "$OUT/logcat-link.txt" 2>/dev/null || true
      top=$(adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -s ' ')
      echo "top after the link: $top"
      if grep -q "act=android.intent.action.VIEW dat=https://www.yr.no/" "$OUT/logcat-link.txt" || ! echo "$top" | grep -q "$PKG"; then
        echo "ok W5 the link opened yr.no outside the app"
      else echo "::error::W5 the link did not leave the app"; fail=1; fi
      w5=1
      adb shell input keyevent KEYCODE_BACK; sleep 4
      focus | grep -q "$PKG" || { adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:communication/boards-weather" >/dev/null; sleep 8; }
    fi
    [ "$w4" = 1 ] && [ "$w5" = 1 ] && break
    scroll 70 52; sleep 2
  done
fi
[ "$w4" = 1 ] || { echo "::error::W4 the Maps table was never seen"; fail=1; }
[ "$w5" = 1 ] || { echo "::error::W5 the link was never seen"; fail=1; }

# W7 the Charts section: titles, legends, sources; the on-demand sea / sunrise fetch has settled
if section Charts; then
  sleep 25   # the first-open fetch (sunrise x3 + marine) runs in the background
  seen=""
  for i in $(seq 1 25); do
    dump; T=$(texts "$OUT/ui.xml" 2>/dev/null); note_badge "$T"; seen="$seen
$T"
    [ "$i" = 1 ] && { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2106-w7-charts-1.png" >/dev/null; }
    echo "$T" | grep -q "Open-Meteo Marine" && break
    scroll 70 40; sleep 1.5
  done
  adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2106-w7-charts-2.png" >/dev/null
  miss=""
  for want in "Temperature and precipitation" "Wind" "Tides, swell and sun" "Temperature °C" "Precipitation mm" "Wind km/h" "Daylight" "Sunrise" "Sunset"; do
    echo "$seen" | grep -qxF "$want" || miss="$miss|$want"
  done
  echo "$seen" | grep -q "Open-Meteo Marine" || miss="$miss|sources line"
  if [ -z "$miss" ]; then echo "ok W7 the three charts with their legends and the sources line"; else echo "::error::W7 Charts lack $miss"; fail=1; fi
  if echo "$seen" | grep -qx "Sea data not fetched yet"; then echo "::error::W7 the first-open fetch did not settle (Sea data not fetched yet, Retry: $(echo "$seen" | grep -cx Retry))"; fail=1
  elif echo "$seen" | grep -qx "Sea level m"; then echo "ok W7 first-open fetch: sea data drawn"
  elif echo "$seen" | grep -qx "No sea data here"; then echo "ok W7 first-open fetch: no sea data at this point (inland answer)"
  else echo "W7 note: sea part state not in the dumps"; fi
else fail=1; fi

# W3 the badge part is gone (#2061) in every section seen
[ "$badge_part_seen" = 0 ] && echo "ok W3 no badge part on the board" || { echo "::error::W3 the removed badge part is drawn"; fail=1; }

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
exit $fail
