#!/usr/bin/env bash
# #2046 Boards > Mobility "Pick on map" on a REAL emulator with the REAL MapLibre map (the JVM suite BoardsMobility2046ComposeTest
# uses a fake map: a JVM render cannot load MapLibre's native library). Nothing in the app is faked here: the shipped x86_64 APK,
# Cloud Nav's location door (absent on the AVD, so From stays empty and the map opens on its world view at 20 N, 0 E, zoom 2),
# Android's geocoder and the OpenStreetMap tiles.
#   bash aa_cloud-superapp/test/emulator-mobility-map-2046.sh <superapp.apk> <out dir>
# Walk (each step photographed, PNG + uiautomator XML in <out dir>):
#   W1 page:boards/mobility opens the board; no field holds coordinates yet
#   W2 "Pick To on map" opens the picker dialog; the MapLibre map is on screen (its MapView in the window, or the area between
#      the hint and the "No pin yet." line)
#   W3 a tap at the map's centre drops a pin: the picker line and, after Done, the To field read "lat,lon" (5 decimals, maybe
#      after a geocoded name) near the map's centre (|lat - 20| < 25, |lon| < 40 on the world view)
#   W4 a long-press to the right of the centre moves the pin EAST: the new longitude is larger (the map projects the touch)
#   W5 Done closes the dialog and the To field keeps the last pin; "Pick From on map" fills From the same way
# Exit 1 on any failed step.
set -u
APK=$1; OUT=$2; PKG=com.diegonmarcos.superapp
mkdir -p "$OUT"
fail=0
adb wait-for-device
wake() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true; }
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 2147483647 || true
adb shell locksettings set-disabled true >/dev/null 2>&1 || true
wake
adb install -r -g "$APK" || { echo "::error::install failed"; exit 2; }
# the SuperApp's idle Screensaver overlay covered shots before (screenshot-baseline.yml): no overlay grant
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW deny || true
adb shell settings put global hide_error_dialogs 1 || true
# the first-run "Install unknown apps" prompt covered the board in run 47276924270: the install source is allowed up front
adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true

read -r SW SH < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
echo "screen ${SW}x${SH}"
dump() { local i; for i in 1 2 3; do adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; grep -q '<node' "$OUT/ui.xml" && return 0; sleep 2; done; }
cap() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null; dump; cp "$OUT/ui.xml" "$OUT/$1.xml"; }
# centre of the first node whose text or content-desc equals $1 (empty when absent)
centre() { python3 - "$OUT/ui.xml" "$1" <<'PY'
import re, sys, html
xml, want = open(sys.argv[1], encoding="utf-8", errors="ignore").read(), sys.argv[2]
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n); d = re.search(r' content-desc="([^"]*)"', n)
    if want in (html.unescape(t.group(1)) if t else None, html.unescape(d.group(1)) if d else None):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups()); print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
}
scroll() { adb shell input swipe $((SW / 2)) $((SH * $1 / 100)) $((SW / 2)) $((SH * $2 / 100)) 400; }
find_text() { local i xy; for i in $(seq 1 8); do dump; xy=$(centre "$1"); [ -n "$xy" ] && { echo "$xy"; return 0; }; scroll 75 45; sleep 1.2; done; return 1; }
# every "lat,lon" pair (5 decimals) any node's text holds, one per line
coords() { python3 - "$1" <<'PY'
import re, sys, html
for t in re.findall(r' text="([^"]*)"', open(sys.argv[1], encoding="utf-8", errors="ignore").read()):
    for m in re.finditer(r'(-?\d{1,2}\.\d{5}),(-?\d{1,3}\.\d{5})', html.unescape(t)):
        print(m.group(1), m.group(2))
PY
}
# the map's bounds "x1 y1 x2 y2": the MapView node when the dump lists it, else the band between the hint and the "No pin yet." /
# picked line (the map is the 420 dp box between them)
map_box() { python3 - "$OUT/ui.xml" <<'PY'
import re, sys, html
xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
nodes = []
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    if not b: continue
    c = re.search(r' class="([^"]*)"', n); t = re.search(r' text="([^"]*)"', n)
    nodes.append(((c.group(1) if c else ""), html.unescape(t.group(1)) if t else "", tuple(map(int, b.groups()))))
for cls, _, bx in nodes:
    if "MapView" in cls or "TextureView" in cls or "SurfaceView" in cls:
        if bx[2] - bx[0] > 100 and bx[3] - bx[1] > 100: print(*bx, "mapview"); sys.exit(0)
hint = next((bx for _, t, bx in nodes if t.startswith("Tap or long-press to drop a pin")), None)
picked = next((bx for _, t, bx in nodes if t == "No pin yet."), None)
src = next((bx for _, t, bx in nodes if t.startswith("Map: OpenStreetMap Standard tiles")), None)
if hint and picked and picked[1] - hint[3] > 200:
    # the map is the box between the hint and the picked line (8 dp padding above that line)
    print(hint[0], hint[3] + 8, hint[2], picked[1] - 30, "between-texts"); sys.exit(0)
if hint and src and src[1] - hint[3] > 300:
    print(hint[0], hint[3] + 8, hint[2], src[1] - 160, "between-texts"); sys.exit(0)
sys.exit(1)
PY
}

wake; adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 10
wake; adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:boards/mobility" >/dev/null; sleep 8
# any first-run prompt still over the board (install source, permissions) is skipped, never accepted
for i in 1 2 3; do dump; xy=$(centre "Skip"); [ -z "$xy" ] && break; cp "$OUT/ui.xml" "$OUT/w0-prompt-$i.xml"; adb shell input tap $xy; sleep 2; done

# W1
xy=$(find_text "Pick To on map") || { cap w1-no-board; echo "::error::W1 the Mobility board (Pick To on map) is not on screen"; exit 1; }
cap w1-board
if [ -n "$(coords "$OUT/w1-board.xml")" ]; then echo "::error::W1 a field already holds coordinates before any pin"; fail=1; else echo "ok W1 board open, no coordinates yet"; fi

# W2
adb shell input tap $xy; sleep 10
cap w2-picker
grep -q 'No pin yet.' "$OUT/w2-picker.xml" || { echo "::error::W2 the picker dialog is not open (no 'No pin yet.' line)"; fail=1; }
box=$(map_box) || { echo "::error::W2 no map area on screen"; exit 1; }
set -- $box; X1=$1; Y1=$2; X2=$3; Y2=$4; how=$5
CX=$(( (X1 + X2) / 2 )); CY=$(( (Y1 + Y2) / 2 ))
echo "ok W2 map at [$X1,$Y1][$X2,$Y2] ($how), centre $CX,$CY"
# let MapLibre load its style and first tiles before the touch (the evidence shot shows them)
sleep 6; cap w2-map-loaded

# W3: a tap at the centre
adb shell input tap $CX $CY; sleep 4
cap w3-pin-centre
read -r LAT1 LON1 < <(coords "$OUT/w3-pin-centre.xml" | head -1)
if [ -z "${LAT1:-}" ]; then echo "::error::W3 the tap on the map filled nothing"; fail=1
else
  python3 -c "import sys; la, lo = float('$LAT1'), float('$LON1'); sys.exit(0 if abs(la - 20) < 25 and abs(lo) < 40 else 1)" \
    && echo "ok W3 pin at $LAT1,$LON1 (the world view's centre)" || { echo "::error::W3 the pin $LAT1,$LON1 is not near the map's centre (20, 0)"; fail=1; }
fi

# W4: a long-press a quarter of the map to the right
EX=$(( CX + (X2 - X1) / 4 ))
adb shell input swipe $EX $CY $EX $CY 1200; sleep 4
cap w4-pin-east
read -r LAT2 LON2 < <(coords "$OUT/w4-pin-east.xml" | head -1)
if [ -z "${LON2:-}" ] || [ -z "${LON1:-}" ]; then echo "::error::W4 the long-press filled nothing"; fail=1
else
  python3 -c "import sys; sys.exit(0 if float('$LON2') > float('$LON1') + 1.0 else 1)" \
    && echo "ok W4 the pin moved east: $LON1 -> $LON2" || { echo "::error::W4 the long-press to the right did not move the pin east ($LON1 -> $LON2)"; fail=1; }
fi

# W5: Done; the To field keeps the last pin; then From the same way
xy=$(centre "Done")
if [ -n "$xy" ]; then adb shell input tap $xy; sleep 3; else echo "::error::W5 no Done button"; fail=1; fi
cap w5-to-filled
grep -q 'No pin yet.' "$OUT/w5-to-filled.xml" && { echo "::error::W5 the picker is still open after Done"; fail=1; }
if coords "$OUT/w5-to-filled.xml" | grep -q "^${LAT2:-x} ${LON2:-x}$"; then echo "ok W5 To holds $LAT2,$LON2"; else echo "::error::W5 the To field does not hold the last pin (${LAT2:-?},${LON2:-?})"; fail=1; fi
if xy=$(find_text "Pick From on map"); then
  adb shell input tap $xy; sleep 10; dump
  if box=$(map_box); then
    set -- $box; adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 4
    xy=$(centre "Done"); [ -n "$xy" ] && { adb shell input tap $xy; sleep 3; }
    cap w5-from-filled
    n=$(coords "$OUT/w5-from-filled.xml" | wc -l)
    [ "$n" -ge 2 ] && echo "ok W5 From and To both hold a pin" || { echo "::error::W5 From was not filled from the map ($n coordinate fields)"; fail=1; }
  else echo "::error::W5 the From picker has no map"; fail=1; fi
else echo "::error::W5 no Pick From on map"; fail=1; fi

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
grep -E "MapLibre|Mbgl|maplibre" "$OUT/logcat.txt" | tail -40 > "$OUT/maplibre-log.txt" || true
exit $fail
