#!/usr/bin/env bash
# emulator-me-data-2058 — #2058 on a booted emulator: Cloud Me's bar with the Data page (Text, Media, Bin) and its expanded rows, each Data
# subpage (Text > Browser, Nav, Tasks, Mail, Notes; Media > Gallery; Bin > Drive, Installers), then the SuperApp's Cloud > Apps > Me row
# (Me-Lnktree, Me-Buro, Me-Vault, Me-Data, Me-Configs) and each of the five tiles tapped, landing on its Cloud Me page.
# A seeded APK in Download/ and a seeded image make Bin > Installers and Media > Gallery show rows (all files access is granted by appops);
# the other fleet apps are not installed, so their subpages show the reason with the route (never an empty page).
# Each state: OUT/2058-<state>.png and a uiautomator dump. Usage: emulator-me-data-2058.sh ME_APK SUPERAPP_APK OUT_DIR. Exit 1 on a failed state.
set -uo pipefail
ME_APK="$1"; SA_APK="$2"; OUT="$3"; mkdir -p "$OUT"
T="timeout 120"; ME=com.diegonmarcos.cloudme; SA=com.diegonmarcos.superapp; rc=0
HERE="$(cd "$(dirname "$0")" && pwd)"
fail() { echo "FAIL $*" | tee -a "$OUT/verdict.txt"; rc=1; }
ok() { echo "PASS $*" | tee -a "$OUT/verdict.txt"; }
$T adb wait-for-device
$T adb install -r -g "$ME_APK" || { echo "Cloud Me install failed"; exit 1; }
$T adb install -r -g "$SA_APK" || { echo "SuperApp install failed"; exit 1; }
. "$HERE/walk-no-autoupdate.sh"; no_autoupdate
$T adb shell settings put global window_animation_scale 0
$T adb shell locksettings set-disabled true; $T adb shell settings put system screen_off_timeout 1800000
$T adb shell cmd uimode night yes; $T adb shell wm size 1080x2400; $T adb shell wm density 420
$T adb shell settings put global hide_error_dialogs 1
wake() { $T adb shell svc power stayon true; $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard; }
launcher() { $T adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$1" | tail -1 | tr -d '\r'; }
open_route() { wake; $T adb shell am start -W -n "$(launcher "$ME")" -f 0x14000000 --es shortcut_action "$1" >/dev/null; sleep 8; }
for op in MANAGE_EXTERNAL_STORAGE SYSTEM_ALERT_WINDOW; do $T adb shell appops set "$ME" "$op" allow; done
$T adb shell appops set "$SA" SYSTEM_ALERT_WINDOW deny
$T adb shell appops set "$SA" REQUEST_INSTALL_PACKAGES allow   # the SuperApp asks for it once on Cloud > Apps (a dialog over the tiles)
# seed: an installer in Download/ and an image in Pictures/, scanned into MediaStore
printf 'PK\003\004seed' > "$OUT/seed.apk"; $T adb push "$OUT/seed.apk" /sdcard/Download/Cloud-Seed-2058.apk >/dev/null
$T adb exec-out screencap -p > "$OUT/seed.png"; $T adb push "$OUT/seed.png" /sdcard/Pictures/seed-2058.png >/dev/null
$T adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || \
  $T adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/seed-2058.png >/dev/null
dump() { local i; for i in 1 2 3 4; do $T adb shell rm -f /sdcard/ui.xml; $T adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    $T adb shell cat /sdcard/ui.xml > "$OUT/$1.xml" 2>/dev/null; [ -s "$OUT/$1.xml" ] && grep -q '<hierarchy' "$OUT/$1.xml" && return 0; sleep 3; done; return 1; }
shot() { $T adb exec-out screencap -p > "$OUT/2058-$1.png"; dump "$1"; echo "shot $1"; }
has() { grep -q "$2" "$OUT/$1.xml"; }
shown() { python3 - "$OUT/$1.xml" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8", errors="replace").read()
out = []
for m in re.finditer(r'resource-id="(?:[^"]*:id/)?bottomnav_item_([a-z0-9-]+)"[^>]*bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', x):
    i, l, t, r, b = m.group(1), *map(int, m.groups()[1:])
    if l >= 0 and r <= 1080 and r > l: out.append(i)
print(" ".join(dict.fromkeys(out)))
PY
}
centre() { python3 - "$OUT/$1.xml" "$2" <<'PY'
import re, sys
x, want = open(sys.argv[1], encoding="utf-8", errors="ignore").read(), sys.argv[2]
hit = None
for m in re.finditer(r'<node [^>]*>', x):
    n = m.group(0); t = re.search(r' text="([^"]*)"', n); d = re.search(r' content-desc="([^"]*)"', n)
    if want in ((t.group(1) if t else None), (d.group(1) if d else None)):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b: x1, y1, x2, y2 = map(int, b.groups()); hit = ((x1 + x2) // 2, (y1 + y2) // 2)
if hit: print(*hit)
PY
}

# 1. the bar with Data (page 4 of 5) and the expanded bar with the Data row
open_route "page:configs/general"; sleep 3
open_route "page:text/data-browser"; shot bar-data
s=" $(shown bar-data) "; miss=""; for i in text media bin; do case "$s" in *" $i "*) ;; *) miss="$miss $i";; esac; done
[ -z "$miss" ] && ok "bar: the Data page shows Text, Media, Bin" || fail "bar: Data page lacks$miss (shown:$s)"
B=$(python3 -c "import re,sys;m=re.search(r'bottomnav_island\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',open(sys.argv[1],errors='replace').read());print(' '.join(m.groups()) if m else '')" "$OUT/bar-data.xml")
read -r L Tp R Bt <<<"$B"
if [ -n "${L:-}" ]; then x=$(( (L + R) / 2 )); $T adb shell input swipe "$x" $((Bt - 20)) "$x" $((Tp - 400)) 200; sleep 3; shot bar-expanded
    for n in Lnktree Buro Vault Data Configs; do has bar-expanded "text=\"$n\"" || fail "expanded: no page name $n"; done
    ok "expanded: the rows are named Lnktree, Buro, Vault, Data, Configs"
    $T adb shell input swipe "$x" $((Tp - 300)) "$x" $((Bt - 10)) 200; sleep 2
else fail "bar: no bottomnav_island in the dump"; fi

# 2. each Data subpage: the page is drawn and every source shows a route line (rows or a reason)
for r in text/data-browser text/data-nav text/data-tasks text/data-mail text/data-notes media/data-gallery bin/data-drive bin/data-installers; do
    n="$(echo "$r" | tr '/' '-' | sed 's/data-//')"; open_route "page:$r"; shot "$n"
    if has "$n" 'Route: '; then ok "$n: drawn with its routes"; elif has "$n" 'Missing routes'; then ok "$n: drawn with its missing route"; else fail "$n: no Data page or route line"; fi
done
has text-notes 'Missing routes' && ok "Notes names its missing route" || fail "Notes does not name its missing route"
has bin-installers 'Cloud-Seed-2058.apk' && ok "Installers lists the APK in Download/" || fail "Installers does not list the seeded APK"
has media-gallery 'seed-2058.png' && ok "Gallery lists the seeded image" || fail "Gallery does not list the seeded image"

# 3. the SuperApp's Cloud > Apps > Me row and each tile landing on its Cloud Me page
sa() { wake; $T adb shell am start -n "$SA/.MainActivity" --es shortcut_action "section:cloud" >/dev/null; sleep 10
    dump sa-open; if has sa-open "text=\"Skip\""; then xy=$(centre sa-open "Skip"); [ -n "$xy" ] && $T adb shell input tap $xy; sleep 2; fi; }
find_tile() { local k; for k in 1 2 3 4 5 6 7 8; do dump find; if has find "text=\"$1\""; then return 0; fi
    read -r W H < <($T adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' '); $T adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*35/100)) 400; sleep 2; done; return 1; }
sa; if find_tile "Me-Lnktree"; then shot me-tiles
    for l in Me-Lnktree Me-Buro Me-Vault Me-Data Me-Configs Me-Invent.; do has me-tiles "text=\"$l\"" || fail "Me row: no $l"; done; ok "Me row: the five tiles and Me-Invent. are drawn"
else fail "Me row: Me-Lnktree not found on Cloud > Apps"; shot me-tiles; fi
land() {  # LABEL STATE "bar ids that must be shown" TEXT-on-page
    sa; find_tile "$1" || { fail "$2: no tile $1"; return; }
    xy=$(centre find "$1"); $T adb shell input tap $xy; sleep 10; shot "$2"
    if [ "$($T adb shell dumpsys window | grep -m1 -oE 'mCurrentFocus=[^ ]+ [^ ]+ [^/ ]+' | grep -c "$ME")" != 1 ]; then fail "$2: Cloud Me is not in front"; return; fi
    s=" $(shown "$2") "; for i in $3; do case "$s" in *" $i "*) ;; *) fail "$2: the bar does not show $i (shown:$s)"; return;; esac; done
    if [ -n "$4" ] && ! has "$2" "$4"; then fail "$2: no '$4' on the page"; return; fi
    ok "$2: $1 lands on its page (bar:$s)"
}
land Me-Lnktree tile-lnktree "prof lnktree pers" ""
land Me-Buro    tile-buro    "inventory buro llc" "Accounts"
land Me-Vault   tile-vault   "id secrets money" "Logins"
land Me-Data    tile-data    "text media bin" "Route: "
land Me-Configs tile-configs "declarative" "Repos"
$T adb logcat -d -s AndroidRuntime:E > "$OUT/crashes.txt" 2>&1 || true
grep -qE "Process: ($ME|$SA)" "$OUT/crashes.txt" && fail "an app crashed (crashes.txt)"
$T adb logcat -d -s CloudMeData:I > "$OUT/data-log.txt" 2>&1 || true
exit $rc
