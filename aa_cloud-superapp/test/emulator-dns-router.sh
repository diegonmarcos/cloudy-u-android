#!/usr/bin/env bash
# #2516 Emulator proof: Cloud Store resolves ghcr.io through the local DNS of the VPN engine.
#   bash aa_cloud-superapp/test/emulator-dns-router.sh <superapp.apk> <out dir> <net-wg.apk> <store.apk>
# No mesh here, so the fleet resolvers time out and the fallbacks answer. The SuperApp hands the choice to the engine, is
# force-stopped, and only then Cloud Store starts: every ghcr.io line in the router's log after that is the Store's.
set -u
APK=$1; OUT=$2; ENGINE=$3; STORE=$4; PKG=com.diegonmarcos.superapp
ENGINE_PKG=com.diegonmarcos.cloudlib.netwg; STORE_PKG=com.diegonmarcos.cloudstore; VIP=10.255.255.53
mkdir -p "$OUT"; rm -f "$OUT/missing.txt"; fail=0
adb wait-for-device
wake() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true; }
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 2147483647 || true
adb shell locksettings set-disabled true >/dev/null 2>&1 || true
wake
for a in "$ENGINE" "$APK" "$STORE"; do adb install -r -g "$a" || { echo "::error::install of $a failed"; exit 2; }; done
adb shell appops set "$ENGINE_PKG" ACTIVATE_VPN allow
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW deny || true
adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow || true
adb shell cmd package set-home-activity "$PKG/.HomeActivity" || true
adb shell cmd role add-role-holder android.app.role.HOME "$PKG" 0 || true
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings delete global cloud_nav_ui_mode || true
H=$(adb shell wm size | tr -d '\r' | sed -n 's/.*: *[0-9]*x\([0-9]*\).*/\1/p' | tail -1); H=${H:-2400}
W=$(adb shell wm size | tr -d '\r' | sed -n 's/.*: *\([0-9]*\)x[0-9]*.*/\1/p' | tail -1); W=${W:-1080}

dump() { local i; for i in 1 2 3; do adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; grep -q '<node' "$OUT/ui.xml" && return 0; sleep 2; done; }
cap() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$OUT/$1.png" >/dev/null; dump; cp "$OUT/ui.xml" "$OUT/$1.xml"; }
# Centre of the first node whose text STARTS WITH $1 and that lies inside the screen (between 8% and 88% of its height).
centre() { python3 - "$OUT/ui.xml" "$1" "$H" <<'PY'
import html, re, sys
xml, want, h = open(sys.argv[1], encoding="utf-8", errors="ignore").read(), sys.argv[2], int(sys.argv[3])
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = re.search(r' text="([^"]*)"', n)
    if not t or not html.unescape(t.group(1)).startswith(want): continue
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    if not b: continue
    x1, y1, x2, y2 = map(int, b.groups()); y = (y1 + y2) // 2
    if h * 0.08 < y < h * 0.88: print((x1 + x2) // 2, y); break
PY
}
# Every text on screen, one node per record: a node's own line breaks are kept as " | " so one read-out stays one line.
texts() { python3 - "$OUT/ui.xml" <<'PY'
import html, re, sys
for t in re.findall(r' text="([^"]*)"', open(sys.argv[1], encoding="utf-8", errors="ignore").read()):
    if t: print(html.unescape(t).replace("\r", "").replace("\n", " | "))
PY
}
up() { adb shell input swipe $((W / 2)) $((H * 65 / 100)) $((W / 2)) $((H * 35 / 100)) 400; sleep 2; }
down() { adb shell input swipe $((W / 2)) $((H * 35 / 100)) $((W / 2)) $((H * 65 / 100)) 400; sleep 2; }
top() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do down; done; }
# Tap the node whose text starts with $1, scrolling the page down to it when it is below the fold.
tap() { local i xy; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do dump; xy=$(centre "$1"); [ -n "$xy" ] && { adb shell input tap $xy; sleep 3; return 0; }; up; done
  echo "::error::no '$1' on screen"; fail=1; return 1; }
# All the text of the page, top to bottom (the page is several screens long).
page_text() { local i; top; : > "$OUT/page.txt"; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do dump; texts >> "$OUT/page.txt"; up; done; sort -u "$OUT/page.txt" -o "$OUT/page.txt"; }
# #2504 the page has three subpages (Summary, Router, Probes): pick one by its tab, at the top of the page.
tab() { top; tap "$1"; top; }
# A first-run prompt (install source, permissions) sits over the page: answer Skip / Not now until none is left.
prompts() { local i xy w; for i in 1 2 3 4; do dump; xy=""; for w in "Skip" "Not now" "Later"; do xy=$(centre "$w"); [ -n "$xy" ] && break; done; [ -n "$xy" ] || return 0; adb shell input tap $xy; sleep 3; done; }
wake; adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 12
prompts
wake; adb shell am start -n "$PKG/.MainActivity" --es shortcut_action "page:config/dns" >/dev/null; sleep 8
prompts
tab "ROUTER"; tap "Private with fallbacks"
sleep 10
cap router-1
adb shell dumpsys connectivity > "$OUT/connectivity.txt"
grep -F "VPN" "$OUT/connectivity.txt" | grep -qF "DnsAddresses: [ /$VIP" || { echo "::error::the VPN does not hand apps $VIP as its DNS"; fail=1; }

adb shell am force-stop "$PKG"
adb logcat -c
wake; adb shell monkey -p "$STORE_PKG" -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 30
prompts
cap store-1
dump; xy=$(centre "Update all"); [ -n "$xy" ] && { adb shell input tap $xy; sleep 30; }
adb logcat -d -s LocalDns:D > "$OUT/localdns.txt"
echo "──── local DNS log ────"; tail -60 "$OUT/localdns.txt"
grep -E "lookup ghcr\.io -> (DoT|plain|mesh) .* rcode 0" "$OUT/localdns.txt" || { echo "::error::Cloud Store's ghcr.io was not answered by the local DNS"; fail=1; }

adb logcat -d -s AndroidRuntime:E > "$OUT/crashes.txt" 2>&1 || true
grep -E "Process: ($PKG|$ENGINE_PKG|$STORE_PKG)" "$OUT/crashes.txt" && { echo "::error::a crash"; fail=1; }
exit $fail
