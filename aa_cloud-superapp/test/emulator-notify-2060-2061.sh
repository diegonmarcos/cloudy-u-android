#!/usr/bin/env bash
# #2060 / #2061 SuperApp on a REAL emulator (the shipped x86_64 APK; with a Cloud Tasks APK as third argument its next-alarm
# card is a live Background card). The weather store is seeded as the #2053 walk does (Oslo fix + a live MET answer).
#   bash aa_cloud-superapp/test/emulator-notify-2060-2061.sh <superapp.apk> <out dir> [tasks.apk]
# Walk (PNG + uiautomator XML in <out dir>):
#   N1 Notify > Cards strip order All, Persistents, Background, Cloudy Apps, Phone Apps, Configs (2060-strip.png; the bars
#      themselves are checked on the screenshot)
#   N2 All, Persistents, Background photographed (2060-notify-all.png, -persistent.png, -background.png); Background draws
#      its summary (and the Cloud Tasks row when Tasks is installed)
#   M1 Notify > Boards > Weather: the Map table's web view, its height printed against 520 dp (2061-map.png)
#   M2 the board ends on the Map table (its link and note) and no removed title is on the board (2061-end.png)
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
curl -sf --max-time 60 -A "cloudy-u-android-ci/2061 github.com/diegonmarcos/cloudy-u-android" \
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

TASKS=${3:-}
if [ -n "$TASKS" ] && [ -f "$TASKS" ]; then
  adb install -r -g "$TASKS" || echo "::warning::tasks install failed"
  adb shell monkey -p com.diegonmarcos.cloudagenda -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
  adb shell input keyevent KEYCODE_HOME
fi
adb logcat -c || true
( adb logcat -v time > "$OUT/logcat-live.txt" 2>/dev/null & )
adb shell cmd package set-home-activity "$PKG/.HomeActivity" || true
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" 0 || true
adb shell cmd notification allow_listener $PKG/com.diegonmarcos.superapp.notificationcenter.PhoneNotificationListenerService || true
wake; adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 12
open_page() { wake; adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:communication/$1" >/dev/null; sleep 10
  local i xy; for i in 1 2 3; do dump; xy=$(centre "Skip"); [ -z "$xy" ] && break; adb shell input tap $xy; sleep 2; done; }

# ── #2060 the Cards views ──
open_page my-rss
cap 2060-strip; T=$(texts "$OUT/2060-strip.xml")
order=$(echo "$T" | grep -xE "All|Persistents|Background|Cloudy Apps|Phone Apps|Configs" | tr '\n' '|')
echo "N1 Cards chips: $order"
echo "$order" | grep -q "All|Persistents|Background|Cloudy Apps|Phone Apps|Configs" && echo "ok N1 the strip order" || { echo "::error::N1 the Cards strip is $order"; fail=1; }
cp "$OUT/2060-strip.png" "$OUT/2060-notify-all.png"; cp "$OUT/2060-strip.xml" "$OUT/2060-notify-all.xml"
open_page notify-badges; cap 2060-notify-persistent
open_page notify-background; cap 2060-notify-background
T=$(texts "$OUT/2060-notify-background.xml")
echo "N2 Background: $(echo "$T" | grep -E "^Cloud |apps ·|Running|Idle" | head -12 | tr '\n' '|')"
echo "$T" | grep -qE "apps · [0-9]+ running" && echo "ok N2 Background summary drawn" || { echo "::error::N2 no Background summary"; fail=1; }
if [ -n "$TASKS" ]; then echo "$T" | grep -qx "Cloud Tasks" && echo "ok N2 Cloud Tasks row" || echo "N2 note: no Cloud Tasks row on the first screen"; fi
scroll 80 35; sleep 2; cap 2060-notify-background-more

# ── #2061 the weather board ──
open_page boards-weather; sleep 20
DUMP_TRIES=2
DENS=$(adb shell wm density | grep -oE '[0-9]+' | tail -1); echo "density ${DENS}dpi"
webh() { python3 - "$1" <<'PYH'
import re, sys
x = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
for m in re.finditer(r'<node [^>]*class="android.webkit.WebView"[^>]*>', x):
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m.group(0))
    if b:
        x1, y1, x2, y2 = map(int, b.groups()); print(y2 - y1, x2 - x1); break
PYH
}
m1=0; prev=""
for i in $(seq 1 40); do
  scroll 70 45; sleep 2; dump
  adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/step.png" >/dev/null
  if [ "$m1" = 0 ] && grep -q 'android.webkit.WebView' "$OUT/ui.xml"; then
    sleep 15; dump; adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2061-map.png" >/dev/null; cp "$OUT/ui.xml" "$OUT/2061-map.xml"
    echo "M1 web view height/width px: $(webh "$OUT/2061-map.xml") (520 dp = $((520 * DENS / 160)) px)"
    m1=1
  fi
  sig=$(md5sum < "$OUT/step.png" | cut -c1-12); [ "$sig" = "$prev" ] && break; prev=$sig
done
adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2061-end.png" >/dev/null; dump; cp "$OUT/ui.xml" "$OUT/2061-end.xml"
[ "$m1" = 1 ] && echo "ok M1 the map table was on screen" || { echo "::error::M1 the map was never seen"; fail=1; }
T=$(texts "$OUT/2061-end.xml")
echo "M2 end of the board: $(echo "$T" | tail -8 | tr '\n' '|')"
if echo "$T" | grep -qE "^Open yr.no weather map|^Weather map by Yr"; then echo "ok M2 the board ends on the map table"; else echo "::error::M2 the board's end is not the map table"; fail=1; fi
if cat "$OUT"/2061-*.xml | grep -qE 'text="(Persistent Weather badge|Full forecast|Now \(every field|Not provided by|Hourly, next [0-9]+ h|Daily \([0-9]+ days\)|Source)'; then
  echo "::error::M2 a removed part is still on the board"; fail=1; else echo "ok M2 no removed part"; fi
for i in 1 2 3 4 5 6 7 8 9 10; do scroll 30 85; done; sleep 2
adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/2061-top.png" >/dev/null
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
exit $fail
