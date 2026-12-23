#!/usr/bin/env bash
# emulator-me-geo-1976 (Pers nav and Media; the Geo subpages are walked by emulator-me-geo-1981.sh) — #1976 on a booted emulator, from the Ship APK: Pers is two rows (Profiles | Media Health Astro DD over Achieves | Geo ... By 50), Media shows its three tabs
# (ONE flat strip Personal | ig0 | ig1 | ig2 | face0 | Pinterest | ...), Geo shows Long Stay, the Short Stay Places table (Continent / Region, Cities, NM, Countries, Days), the visited-countries map with a continent
# switcher (no world button) and MyTrips; each is screenshotted (pers-1976-nav.png, pers-1976-media.png, geo-1976-*.png).
# The rows, their labels and the Media strip are read from the declared build.json (walk-decl.py): Health sits under Trackers (#2089) and DD under ID (#2050), both checked through their old ids.
# Usage: emulator-me-geo-1976.sh ME_APK OUT_DIR. Exit 1 on any failed assertion.
set -uo pipefail
ME_APK="$1"; OUT="$2"; mkdir -p "$OUT"
T="timeout 120"; ME=com.diegonmarcos.cloudme; rc=0
$T adb wait-for-device
$T adb install -r -g "$ME_APK" || { echo "install failed"; exit 1; }
. "$(dirname "$0")/walk-no-autoupdate.sh"; no_autoupdate   # #1980 the in-app updater must not replace (and kill) the APK under test mid-walk
$T adb shell settings put global window_animation_scale 0
$T adb shell locksettings set-disabled true; $T adb shell settings put system screen_off_timeout 1800000
$T adb shell cmd uimode night yes
$T adb shell wm size 1080x2400; $T adb shell wm density 420
wake() { $T adb shell svc power stayon true; $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard; }
launcher() { $T adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$1" | tail -1 | tr -d '\r'; }
open_page() { wake; $T adb shell am start -W -n "$(launcher "$ME")" -f 0x14000000 --es shortcut_action "$1" >/dev/null; }
dump() { rm -f "$OUT/$1.xml"; $T adb shell rm -f /sdcard/ui.xml
    for _ in 1 2 3; do $T adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; $T adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1 && break; sleep 2; done; }
shot() { sleep "${2:-6}"; $T adb exec-out screencap -p > "$OUT/$1.png"; dump "$1"; echo "shot $1"; }
tap_text() {  # TEXT SHOT: tap the centre of the first node whose text or content-desc is TEXT in the dump of SHOT
    local xy; xy=$(python3 -I - "$OUT/$2.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
try: nodes = list(ET.parse(sys.argv[1]).getroot().iter("node"))
except Exception: sys.exit(1)
for n in nodes:
    if (n.get("text") or n.get("content-desc") or "") == sys.argv[2]:
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
        if m: a = list(map(int, m.groups())); print((a[0] + a[2]) // 2, (a[1] + a[3]) // 2); sys.exit(0)
sys.exit(1)
PY
    ) || { echo "FAIL no node '$1' in $2.xml" | tee -a "$OUT/verdict.txt"; return 1; }
    $T adb shell input tap $xy; echo "tapped $1 at $xy"
}
for op in GET_USAGE_STATS SYSTEM_ALERT_WINDOW MANAGE_EXTERNAL_STORAGE REQUEST_INSTALL_PACKAGES; do $T adb shell appops set "$ME" "$op" allow; done
has() { grep -q "text=\"$1\"\|content-desc=\"$1\"" "$OUT/$2.xml"; }
want() { if has "$1" "$2"; then echo "PASS $3: '$1' on screen" | tee -a "$OUT/verdict.txt"; else echo "FAIL $3: '$1' missing in $2.xml" | tee -a "$OUT/verdict.txt"; rc=1; fi; }
unwant() { if has "$1" "$2"; then echo "FAIL $3: '$1' must not be on screen" | tee -a "$OUT/verdict.txt"; rc=1; else echo "PASS $3: no '$1'" | tee -a "$OUT/verdict.txt"; fi; }
swipe_up() { $T adb shell input swipe 70 1750 70 750 600; sleep 2; }   # x=70: clear of the system back-gesture edge
open_page "page:configs/general"; sleep 12
. "$(dirname "$0")/walk-lib.sh"
nav_rows() {  # every declared Pers group is one row, holding exactly its declared pages, the rows stacked in the declared order; then the Media strip
    local line label prev=0 i=0
    while IFS= read -r line <&3; do
        label="${line%%$'\t'*}"; i=$((i+1))
        row_is "$1-row$i" "$label ▾" "${line#*$'\t'}" "nav row $i '$label'"
        if [ "$ROW_Y" -gt "$prev" ]; then verdict "PASS nav row $i '$label' below the row above (y=$ROW_Y)"; else verdict "FAIL nav row $i '$label' not below the row above (y=$ROW_Y after $prev)"; fi
        prev=$ROW_Y
    done 3<<<"$(decl groups pers)"
    local kids; kids=$(decl pages pers pers-profiles)
    row_is "$1-media" "${kids%%$'\t'*}" "$kids" "media tab (one flat strip)" "$((prev + 100))"
}
open_page "page:pers/pers-profiles"; sleep 12
shot pers-1976-nav 6
titled "$(decl label pers pers-profiles) / Personal" pers-1976-nav "pers/pers-profiles opens Media"
unwant "Personal Archives" pers-1976-nav "nav"; unwant Instagram pers-1976-nav "media: no Instagram grouping"
cp "$OUT/pers-1976-nav.png" "$OUT/pers-1976-media.png"
nav_rows pers-1976-nav
open_page "page:pers/pers-social"; sleep 10; shot pers-1976-social-alias 6   # the retired Social grouping id opens its first page, face0
titled "face0" pers-1976-social-alias "legacy id pers/pers-social"
# #2089 Health moved under Trackers, #2050 DD moved to ID: both keep every sub-page and their old ids still land on them
open_page "page:pers/health"; sleep 10; shot pers-1976-health 6
for p in trackers-top trk-health; do IFS=$'\t' read -r -a kids <<<"$(decl pages pers "$p")"; for t in "${kids[@]}"; do want "$t" pers-1976-health "Health under Trackers ($p)"; done; done
open_page "page:pers/dd"; sleep 10; shot pers-1976-dd 6
IFS=$'\t' read -r -a kids <<<"$(decl pages id due-diligence)"; for t in "${kids[@]}"; do want "$t" pers-1976-dd "DD under ID (old id pers/dd)"; done
open_page "page:pers/pers-profiles"; sleep 10; shot pers-1976-legacy-profiles 4; titled "Media / Personal" pers-1976-legacy-profiles "legacy id pers/pers-profiles resolves to Media"
$T adb logcat -d > "$OUT/logcat.txt"
grep -q "FATAL EXCEPTION" "$OUT/logcat.txt" && { echo "FAIL crash in logcat" | tee -a "$OUT/verdict.txt"; rc=1; }
echo "rc=$rc" | tee -a "$OUT/verdict.txt"
exit $rc
