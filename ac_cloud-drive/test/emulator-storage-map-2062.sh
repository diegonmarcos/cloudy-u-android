#!/usr/bin/env bash
# emulator-storage-map-2062 — #2062 on a booted emulator: Drive > Manage > Overview, the storage map at the very bottom.
#   1. seeded files (video, pictures, a PDF, an archive) in shared storage; Local Apps opened once so its aggregate exists;
#   2. Overview scrolled to the bottom: STORAGE MAP with the Local Apps / Local Data / System and other / Free blocks,
#      labels with size and percent, and the legend;
#   3. tap Local Data: the map goes in (crumb, Up, Open Local Data) and shows its groups; tap Media: its kinds;
#   4. tap Videos (nothing inside): the Local-Data subpage opens;
#   5. back on Overview: tap Local Apps, then Open Local Apps: the Local Apps subpage opens.
# Each state: OUT/2062-<state>.png and OUT/2062-<state>.xml (uiautomator). Usage: emulator-storage-map-2062.sh DRIVE_APK OUT_DIR.
# Exit 1 on a failed state (every state is still photographed).
set -uo pipefail
APK="$1"; OUT="$2"; mkdir -p "$OUT"
T="timeout 120"; PKG=com.diegonmarcos.clouddrive; rc=0
fail() { echo "FAIL $*" | tee -a "$OUT/verdict.txt"; rc=1; }
ok() { echo "PASS $*" | tee -a "$OUT/verdict.txt"; }
$T adb wait-for-device
$T adb install -r -g "$APK" || { echo "Drive install failed"; exit 1; }
for op in MANAGE_EXTERNAL_STORAGE GET_USAGE_STATS; do $T adb shell appops set "$PKG" "$op" allow; done
$T adb shell settings put global window_animation_scale 0
$T adb shell locksettings set-disabled true; $T adb shell settings put system screen_off_timeout 1800000
$T adb shell cmd uimode night yes; $T adb shell wm size 1080x2400; $T adb shell wm density 420
$T adb shell settings put global hide_error_dialogs 1
# seed: sizes chosen so Local Data is a visible block of the ~8 GB volume (video 500 MB, pictures 200 MB, PDF 80 MB, archive 120 MB)
$T adb shell "mkdir -p /sdcard/Movies /sdcard/Pictures /sdcard/Download /sdcard/Documents"
$T adb shell "dd if=/dev/zero of=/sdcard/Movies/seed-2062.mp4 bs=1048576 count=500 2>/dev/null; dd if=/dev/zero of=/sdcard/Pictures/seed-2062-a.jpg bs=1048576 count=120 2>/dev/null; dd if=/dev/zero of=/sdcard/Pictures/seed-2062-b.png bs=1048576 count=80 2>/dev/null; dd if=/dev/zero of=/sdcard/Documents/seed-2062.pdf bs=1048576 count=80 2>/dev/null; dd if=/dev/zero of=/sdcard/Download/seed-2062.zip bs=1048576 count=120 2>/dev/null"

dump() { local i; for i in 1 2 3 4; do $T adb shell rm -f /sdcard/ui.xml; $T adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    $T adb shell cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; [ -s "$OUT/ui.xml" ] && grep -q '<hierarchy' "$OUT/ui.xml" && return 0; sleep 3; done; return 1; }
shot() { $T adb exec-out screencap -p > "$OUT/2062-$1.png"; dump; cp "$OUT/ui.xml" "$OUT/2062-$1.xml"; echo "shot $1"; }
texts() { grep -oE '(text|content-desc)="[^"]+"' "$OUT/ui.xml" | sed -E 's/^(text|content-desc)="//;s/"$//' | sort -u | tr '\n' ';' | cut -c1-600; }
# centre of the first node whose text / content-desc matches the regex $1, or whose resource-id is exactly $1 (prefix "id:")
where() { python3 -I -c '
import re,sys
x=open(sys.argv[1],encoding="utf-8",errors="replace").read(); want=sys.argv[2]
for m in re.finditer(r"<node [^>]*>",x):
    n=m.group(0); b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n)
    if not b: continue
    if want.startswith("id:"):
        r=re.search(r"resource-id=\"(?:[^\"]*:id/)?([^\"]*)\"",n); hit=r and r.group(1)==want[3:]
    else:
        t=re.search(r"\btext=\"([^\"]*)\"",n); d=re.search(r"content-desc=\"([^\"]*)\"",n); p=re.compile(want)
        hit=(t and p.search(t.group(1))) or (d and p.search(d.group(1)))
    if hit:
        a=list(map(int,b.groups()))
        if a[3]>a[1] and a[2]>a[0]: print((a[0]+a[2])//2,(a[1]+a[3])//2); break
else: sys.exit(1)' "$OUT/ui.xml" "$1"; }
tap() { dump; local xy; xy=$(where "$1") || return 1; set -- $xy; $T adb shell input tap "$1" "$2"; }
has() { dump; where "$1" >/dev/null; }
# scroll the page body up until $1 is on screen (or give up)
scroll_to() { local i; for i in $(seq 1 14); do has "$1" && return 0; $T adb shell input swipe 540 1350 540 450 250; sleep 1; done; has "$1"; }
act=$($T adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" | tr -d '\r' | tail -1)
launch() { $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard >/dev/null 2>&1; $T adb shell am start -W -n "$act" >/dev/null; sleep 8
    for i in 1 2 3; do tap '^Continue with local files$' && break; sleep 2; done; sleep 2; }
# the bottom-nav item by its id: Git's own group tabs also carry a "Manage" label
to_manage() { local i; for i in 1 2 3; do tap 'id:bottomnav_item_manage' && sleep 3 && has '^Local Apps$' && return 0; sleep 2; done; return 1; }

launch
to_manage || fail "no Manage tab: $(texts)"
sleep 2
# 1. Local Apps once (it writes the aggregate the APPS table and the map read)
tap '^Local Apps$' && sleep 20 && shot local-apps-seed || fail "no Local Apps page: $(texts)"
tap 'id:bottomnav_item_manage'; sleep 2; tap '^Overview$' || fail "no Overview page"
sleep 6

# 2. the map at the very bottom
scroll_to 'id:manage_map_legend_free' || fail "the map's legend never showed: $(texts)"
# the Local Data scan of Emulated (started by the map) fills in: up to ~3 minutes on an emulator
for i in $(seq 1 18); do scroll_to 'id:manage_map_legend_free'; has 'id:manage_map_cell_data' && break; sleep 10; done
shot map-bottom
has 'id:manage_map_cell_apps' && ok "Local Apps block" || fail "no Local Apps block"
has 'id:manage_map_cell_data' && ok "Local Data block" || fail "no Local Data block (scan not done?): $(texts)"
has 'id:manage_map_cell_free' && ok "Free block" || fail "no Free block"
has '^STORAGE MAP$' || { $T adb shell input swipe 540 900 540 1500 250; sleep 1; }
grep -qE 'text="LEGEND"' "$OUT/2062-map-bottom.xml" && ok "legend" || fail "no LEGEND heading"
grep -qE 'text="[0-9]+\.[0-9]%"' "$OUT/2062-map-bottom.xml" && ok "percent labels" || fail "no percent label"
# at the legend's first row the whole map is on screen above it
shot map

# 3. drill into Local Data, then Media
tap 'id:manage_map_cell_data' || fail "cannot tap Local Data"
sleep 2; shot data
has '^Open Local Data$' && ok "drilled: Open Local Data" || fail "no Open Local Data after the tap: $(texts)"
has 'id:manage_map_up' && ok "drilled: Up" || fail "no Up"
if has 'id:manage_map_cell_data.MEDIA'; then
    tap 'id:manage_map_cell_data.MEDIA'; sleep 2; shot media
    has 'id:manage_map_cell_data.MEDIA.VIDEOS' && ok "Media shows Videos" || fail "Media has no Videos block"
    # 4. Videos has nothing inside: the Local-Data subpage opens
    tap 'id:manage_map_cell_data.MEDIA.VIDEOS'; sleep 6; shot local-data-videos
    has '^Rescan$|^Cancel$' && ok "Videos opened Local-Data" || fail "Videos did not open Local-Data: $(texts)"
    grep -q 'seed-2062.mp4' "$OUT/2062-local-data-videos.xml" && ok "Local-Data lists the seeded video" || echo "note: the video row not in the first screen"
else fail "Local Data shows no Media block: $(texts)"; fi

# 5. Local Apps: drill, then Open (a scrolled page hides the chrome: a downward swipe brings the strip back)
back_to_overview() { local i; for i in 1 2 3 4; do $T adb shell input swipe 540 700 540 1500 250; sleep 1; tap '^Overview$' && return 0; tap 'id:bottomnav_item_manage'; sleep 2; done; return 1; }
back_to_overview || fail "no Overview page: $(texts)"
sleep 6; scroll_to 'id:manage_map_legend_free'
tap 'id:manage_map_cell_apps' || fail "cannot tap Local Apps"
sleep 2; shot apps
tap '^Open Local Apps$' || fail "no Open Local Apps: $(texts)"
sleep 5; shot local-apps-open
has '^Refresh$' && ok "Open Local Apps opened the Local Apps page" || fail "Open Local Apps did not open Local Apps: $(texts)"
$T adb logcat -d -v threadtime > "$OUT/logcat.txt" 2>/dev/null
grep -q "FATAL EXCEPTION" "$OUT/logcat.txt" && fail "a crash in logcat"
echo "verdict: rc=$rc"; exit $rc
