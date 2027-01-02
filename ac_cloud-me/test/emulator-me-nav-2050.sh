#!/usr/bin/env bash
# emulator-me-nav-2050 — #2050 Cloud Me's bottom nav on a booted emulator: the four bar pages (Lnktree | Buro | Vault | Configs), the wrap
# swipe (a swipe right on page 1 shows Configs, the last page), the expanded bar (a swipe up: one named row per page) and the moved Buro
# pages (the old deep link page:buro/ids lands on Vault > ID > IDs; Buro no longer holds the ID & DD, Secrets and Money rows).
# Each state: a screenshot and a uiautomator dump (the bar exposes its test tags as resource ids). Usage: emulator-me-nav-2050.sh ME_APK OUT_DIR.
# Exit 1 when a state does not show what it must. Writes OUT_DIR/verdict.txt.
set -uo pipefail
ME_APK="$1"; OUT="$2"; mkdir -p "$OUT"
T="timeout 120"; ME=com.diegonmarcos.cloudme; rc=0
HERE="$(cd "$(dirname "$0")" && pwd)"
fail() { echo "FAIL $*" | tee -a "$OUT/verdict.txt"; rc=1; }
ok() { echo "PASS $*" | tee -a "$OUT/verdict.txt"; }
$T adb wait-for-device
$T adb uninstall "$ME" >/dev/null 2>&1 || true
$T adb install -r -g "$ME_APK" || { echo "install failed"; exit 1; }
. "$HERE/walk-no-autoupdate.sh"; no_autoupdate
$T adb shell settings put global window_animation_scale 0
$T adb shell locksettings set-disabled true; $T adb shell settings put system screen_off_timeout 1800000
$T adb shell cmd uimode night yes; $T adb shell wm size 1080x2400; $T adb shell wm density 420
wake() { $T adb shell svc power stayon true; $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard; }
launcher() { $T adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$1" | tail -1 | tr -d '\r'; }
open_route() { wake; $T adb shell am start -W -n "$(launcher "$ME")" -f 0x14000000 --es shortcut_action "$1" >/dev/null; sleep 8; }
for op in GET_USAGE_STATS SYSTEM_ALERT_WINDOW MANAGE_EXTERNAL_STORAGE; do $T adb shell appops set "$ME" "$op" allow; done
alive() { [ "$($T adb get-state 2>/dev/null | tr -d '\r')" = device ]; }
# a uiautomator dump can miss while a WebView animates: tried up to four times
dump() { local i; for i in 1 2 3 4; do $T adb shell rm -f /sdcard/ui.xml; $T adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    $T adb shell cat /sdcard/ui.xml > "$OUT/$1.xml" 2>/dev/null; [ -s "$OUT/$1.xml" ] && grep -q '<hierarchy' "$OUT/$1.xml" && return 0; sleep 3; done
    alive || fail "$1: the emulator is gone (adb lost the device)"; return 1; }
shot() { $T adb exec-out screencap -p > "$OUT/2050-$1.png"; dump "$1"; echo "shot $1"; }
has() { grep -q "$2" "$OUT/$1.xml"; }
dumped() { [ -s "$OUT/$1.xml" ]; }
# shown: the bar items whose node lies inside the screen (a page off screen sits outside 0..1080)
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
bar() { python3 - "$OUT/$1.xml" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8", errors="replace").read()
m = re.search(r'resource-id="(?:[^"]*:id/)?bottomnav_island"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
print(" ".join(m.groups()) if m else "")
PY
}
want_page() {  # NAME ROUTE "ids that must be shown"
    open_route "$2"; shot "$1"; local s; s=" $(shown "$1") "
    for i in $3; do case "$s" in *" $i "*) ;; *) fail "$1: the bar does not show $i (shown:$s)"; return;; esac; done
    ok "$1: the bar shows$s"
}
open_route "page:configs/general"; sleep 4
want_page page1-lnktree "page:pers/health"       "prof lnktree pers"
want_page page2-buro    "page:buro"               "inventory buro llc"
want_page page3-vault   "page:id/ids"             "id pay secrets"
want_page page4-configs "page:declarative/repos"  "declarative"
# the bar's bounds are the same on every page: from the first dump that holds them
BAR=""; for f in page2-buro page3-vault page4-configs page1-lnktree; do BAR="$(bar $f 2>/dev/null)"; [ -n "$BAR" ] && break; done
# the wrap: on page 1 a swipe RIGHT shows the last page (Configs)
open_route "page:pers/health"; dump wrap-before; read -r L Tp R B <<<"$BAR"
if [ -z "${L:-}" ]; then fail "wrap: no bottomnav_island in the dump"; else
    y=$(( (Tp + B) / 2 )); $T adb shell input swipe $((L + 80)) "$y" $((R - 80)) "$y" 250; sleep 3; shot wrap-right
    case " $(shown wrap-right) " in *" declarative "*) ok "wrap: a swipe right on page 1 shows Configs (the declarative files), the last page";; *) fail "wrap: a swipe right on page 1 shows $(shown wrap-right)";; esac
    $T adb shell input swipe $((R - 80)) "$y" $((L + 80)) "$y" 250; sleep 3; shot wrap-left
    case " $(shown wrap-left) " in *" lnktree "*) ok "wrap: a swipe left on the last page shows page 1";; *) fail "wrap: a swipe left on the last page shows $(shown wrap-left)";; esac
fi
# the expanded bar: a swipe up on the bar shows every page, one named row each
open_route "page:pers/health"; dump expand-before; read -r L Tp R B <<<"$BAR"
if [ -z "${L:-}" ]; then fail "expand: no bottomnav_island in the dump"; else
    x=$(( (L + R) / 2 )); $T adb shell input swipe "$x" $((B - 20)) "$x" $((Tp - 400)) 200; sleep 3; shot expanded
    if has expanded 'bottomnav_expanded'; then ok "expand: a swipe up expands the bar"; else fail "expand: no bottomnav_expanded after a swipe up"; fi
    for n in Lnktree Buro Vault Configs; do has expanded "text=\"$n\"" || fail "expand: no page name $n"; done
    s=" $(shown expanded) "; for i in prof lnktree pers inventory buro llc id pay secrets declarative; do case "$s" in *" $i "*) ;; *) fail "expand: $i is not on screen";; esac; done
    ok "expand: rows named Lnktree, Buro, Vault, Configs with every section"
    # fold it with a swipe down (the app stays open: a later route is a selection change the bar follows; after a cold start the bar opens
    # on its remembered page, the #2043 rule)
    $T adb shell input swipe "$x" $((Tp - 300)) "$x" $((B - 10)) 200; sleep 3; shot folded
    if has folded 'bottomnav_expanded'; then fail "expand: a swipe down does not fold the bar"; else ok "expand: a swipe down folds the bar"; fi
fi
# the swipe-up cue: a grabber handle at the top of the bar; a tap on it expands the bar too
open_route "page:pers/health"; shot handle
if has handle 'bottomnav_handle'; then ok "handle: the bar shows the swipe-up handle"; else fail "handle: no bottomnav_handle on the bar"; fi
python3 - "$OUT/handle.xml" > "$OUT/.tap" <<'PY' || true
import re, sys
x = open(sys.argv[1], errors="ignore").read()
m = re.search(r'resource-id="(?:[^"]*:id/)?bottomnav_handle"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
if m: a, b, c, d = map(int, m.groups()); print((a + c) // 2, (b + d) // 2)
PY
if [ -s "$OUT/.tap" ]; then $T adb shell input tap $(cat "$OUT/.tap"); sleep 3; shot handle-tapped
    if has handle-tapped 'bottomnav_expanded'; then ok "handle: a tap on it expands the bar"; else fail "handle: a tap does not expand the bar"; fi
    $T adb shell input tap $(cat "$OUT/.tap" | awk '{print $1}') $(python3 - "$OUT/handle-tapped.xml" <<'PY'
import re, sys
x = open(sys.argv[1], errors="ignore").read()
m = re.search(r'resource-id="(?:[^"]*:id/)?bottomnav_handle"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
print((int(m.group(2)) + int(m.group(4))) // 2 if m else 0)
PY
); sleep 3
else fail "handle: no bounds to tap"; fi
# the app's Configs screen is behind the gear only: off the bar
open_route "page:configs/general"; shot app-configs-gear
case " $(shown app-configs-gear) " in *" configs "*) fail "the app Configs screen is on the bar";; *) ok "the app Configs screen is not a bar entry";; esac
# Buro > ID & DD moved to Vault > ID: the old link lands on ID > IDs, Buro shows its other rows only
open_route "page:buro/ids"; shot old-link-buro-ids
case " $(shown old-link-buro-ids) " in *" id "*) ok "page:buro/ids turns the bar to the Vault page";; *) fail "page:buro/ids: the bar shows $(shown old-link-buro-ids)";; esac
has old-link-buro-ids 'text="IDs"' && ok "page:buro/ids opens ID > IDs" || fail "page:buro/ids does not show the IDs tab"
open_route "page:buro"; shot buro-rows
if ! dumped buro-rows; then fail "Buro: no dump to check"; elif has buro-rows 'text="ID &amp; DD"' || has buro-rows 'text="Secrets · Web"'; then fail "Buro still shows the ID & DD or Secrets row"; else ok "Buro no longer holds ID & DD or Secrets"; fi
open_route "page:id/due-diligence"; shot id-dd
has id-dd 'text="Dossier"' && ok "ID > DD holds the Dossier (the former Pers > DD)" || fail "ID > DD shows no Dossier tab"
# #2536 #2537 every new ID and Pay page: a screenshot each, and the app is still drawing its bar page
for r in id/id-scroll id/ids id/id-vcards id/id-tickets id/id-bookings id/id-passes id/id-cal id/autocomplete-es id/autocomplete-br id/autocomplete-professional id/autocomplete-personal id/autocomplete-vault id/acct-autocomplete pay/pay-scroll pay/pay-revolut pay/pay-wise pay/pay-santander cfg-infra/vault-repo; do
    n="2536-${r//\//-}"; open_route "page:$r"; shot "$n"
    if dumped "$n" && has "$n" "package=\"$ME\""; then ok "page:$r is drawn"; else fail "page:$r: the app is not on screen"; fi
done
# #2538 Pers: the hub, Personal Cards, a page of the Socials row and the Scanners placeholder, a screenshot each; the old Media path forwards
for r in "personal-hub|Scanners" "pers-cards|Fit width" "story|Socials ▾" "biomed|Scanners ▾" "pers-profiles|MySocials"; do
    id="${r%%|*}"; n="2538-$id"; open_route "page:pers/$id"; sleep 6; shot "$n"
    if dumped "$n" && has "$n" "${r#*|}"; then ok "page:pers/$id shows '${r#*|}'"; else fail "page:pers/$id does not show '${r#*|}'"; fi
done
echo "rc=$rc" | tee -a "$OUT/verdict.txt"
exit $rc
