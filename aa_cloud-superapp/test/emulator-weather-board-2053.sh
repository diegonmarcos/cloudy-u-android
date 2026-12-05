#!/usr/bin/env bash
# #2053 Notify > Boards > Weather and Notify's subsections on a REAL emulator: the shipped x86_64 APK, the real yr.no map in the
# board's web view and the real browser hand-off. The AVD has no Cloud Nav (the location owner), so the weather store is seeded
# the way the badge leaves it after a fetch: a position fix (Oslo, 59.9139, 10.7522) and a live MET Norway locationforecast
# answer fetched here, written to the app's own SharedPreferences (the APK is debuggable: run-as) before the first start.
#   bash aa_cloud-superapp/test/emulator-weather-board-2053.sh <superapp.apk> <out dir>
# Walk (each step photographed, PNG + uiautomator XML in <out dir>):
#   W1 page:communication/boards-weather: Notify's strips are titled Cards, Boards, X-Ray Device (the X-Ray pages under the last)
#   W2 the first table's title line: Summary, the place, 59.914, 10.752 and "updated HH:MM"
#   W3 the badge part (Persistent Weather badge) draws the Weather lines (and Hourly when the hour leaves a 3-hourly step today)
#      and no Info line / Tap opens / Button / day-row line
#   W4 the Map table: the web view on https://www.yr.no/en/map/weather/59.914,10.752 (loaded, its page title names the point)
#   W5 the link opens the yr.no page in the browser (an ACTION_VIEW for that URL leaves the app)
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
# centre of the first node whose text or content-desc starts with $1 (empty when absent)
centre() { python3 - "$OUT/ui.xml" "$1" <<'PY'
import re, sys, html
xml, want = open(sys.argv[1], encoding="utf-8", errors="ignore").read(), sys.argv[2]
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n); d = re.search(r' content-desc="([^"]*)"', n)
    vals = [html.unescape(x.group(1)) for x in (t, d) if x]
    if any(v.startswith(want) for v in vals if v):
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
find_text() { local i xy; for i in $(seq 1 14); do dump; xy=$(centre "$1"); if [ -n "$xy" ]; then set -- $xy; [ "$2" -lt $((SH * 70 / 100)) ] && { echo "$1 $2"; return 0; }; fi; scroll 75 40; sleep 1.2; done; return 1; }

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
  if echo "$T" | grep -qx "Cards" && echo "$T" | tr '\n' '|' | grep -qE "\|X-Ray Device\|Network\|"; then
    echo "ok W1 Notify rows: Cards, then X-Ray Device over Network, Mesh, Data, Device, Battery"
  else echo "::error::W1 Notify's row titles: $(echo "$T" | head -30 | tr '\n' '|')"; fail=1; fi
else cap 2053-w2-no-summary; echo "::error::W2 no Summary title on the board"; fail=1; fi

# one pass down the board in small steps: each step dumped and photographed; the Map table (W4), its link (W5) and the badge
# part (W3) are judged on the step that shows them. A dump that fails (the map's web view building its tree) is retried
# once and the step is still photographed.
w3=0; w4=0; w5=0
for i in $(seq 1 40); do
  scroll 70 52; sleep 2; dump
  adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/step.png" >/dev/null
  T=$(texts "$OUT/ui.xml" 2>/dev/null)
  if [ "$w4" = 0 ] && { echo "$T" | grep -qF "$URL" || echo "$T" | grep -qx "Map"; }; then
    sleep 20; scroll 60 52; sleep 2; dump
    adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2053-w4-map.png" >/dev/null; cp "$OUT/ui.xml" "$OUT/2053-w4-map.xml"
    T=$(texts "$OUT/ui.xml" 2>/dev/null)
    echo "$T" | grep -qF "$URL" && echo "ok W4 the map table shows $URL" || echo "W4 note: the URL line is not in this dump"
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
    continue
  fi
  if [ "$w3" = 0 ] && echo "$T" | grep -qx "Persistent Weather badge"; then
    # bring the part's title to the upper third: its lines are then on screen with it
    for j in 1 2 3 4; do
      xy=$(centre "Persistent Weather badge"); [ -z "$xy" ] && break; set -- $xy; [ "$2" -lt $((SH * 45 / 100)) ] && break
      scroll 70 45; sleep 2; dump
    done
    adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2053-w3-badge-part.png" >/dev/null; cp "$OUT/ui.xml" "$OUT/2053-w3-badge-part.xml"
    T=$(texts "$OUT/ui.xml")
    part=$(echo "$T" | sed -n '/^Persistent Weather badge$/,$p' | head -8)
    echo "badge part: $(echo "$part" | tr '\n' '|')"
    # Weather = the badge's title (headline — place) and text (↑ max ↓ min); Hourly = every 3rd hour LEFT TODAY, so after 21:00
    # the line has no text (the badge's own rule, unchanged): noted, not failed
    echo "$part" | grep -qE " — Oslo$" && echo "$part" | grep -qE "^↑ -?[0-9]+° +↓ -?[0-9]+°" && echo "ok W3 Weather lines kept (title and text)" \
      || { echo "::error::W3 the badge part lacks its Weather lines"; fail=1; }
    echo "$part" | grep -qE "[0-9]{2}h -?[0-9]+°" && echo "ok W3 Hourly line kept" || echo "W3 note: no Hourly text now (no 3-hourly step left today at this hour)"
    if echo "$part" | grep -qE "^(Info line|Tap opens|Button): |^Sun: Dawn"; then echo "::error::W3 a removed line is still in the badge part"; fail=1; else echo "ok W3 no removed line"; fi
    w3=1
  fi
  [ "$w3" = 1 ] && [ "$w4" = 1 ] && [ "$w5" = 1 ] && break
done
[ "$w4" = 1 ] || { echo "::error::W4 the Map table was never seen"; fail=1; }
[ "$w5" = 1 ] || { echo "::error::W5 the link was never seen"; fail=1; }
[ "$w3" = 1 ] || { echo "::error::W3 the badge part was never seen"; fail=1; }

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
exit $fail
