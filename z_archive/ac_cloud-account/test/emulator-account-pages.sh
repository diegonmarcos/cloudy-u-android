#!/usr/bin/env bash
# #1438 / #2091 step 4 Cloud Account forwards every old section/page id to the Cloud Me page that took it over. One screenshot (+ ui dump)
# per page: the OPEN intent of Cloud Account (extras section / page = MainActivity.EXTRA_SECTION / EXTRA_PAGE) is sent with the OLD id and the
# shot must be Cloud Me, drawing the page's label. On Pay Cards a fake card is typed in through Cloud Me's page and the shot must show its last four digits only.
# An unknown id must stay in Cloud Account (the link page).
# Usage: emulator-account-pages.sh <account-apk> <out-dir> <me-apk>. Run by .github/workflows/account-pages-emulator.yml.
# Exit 1 when an app does not start, an id does not land on Cloud Me, a page does not draw its label, the card number shows unmasked, or it crashes.
set -u
APK="$1"; OUT="$2"; ME_APK="${3:-}"
PKG=com.diegonmarcos.cloudaccount; ME=com.diegonmarcos.cloudme
mkdir -p "$OUT"
# adb reads stdin: inside the `while read` loop below it would swallow the page list, so it never gets one.
adb() { command adb "$@" </dev/null; }
fail=0
bad() { echo "FAIL  $*"; fail=1; }

adb wait-for-device
for _ in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0
adb shell svc power stayon true; adb shell input keyevent 82 || true
adb install -r -g "$APK" >/dev/null || { echo "FAIL  install"; exit 1; }
[ -f "$ME_APK" ] || { echo "FAIL  no Cloud Me apk (third argument)"; exit 1; }
adb install -r -g "$ME_APK" >/dev/null || { echo "FAIL  install Cloud Me"; exit 1; }
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell pm grant "$ME" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb logcat -c || true

dump() { adb exec-out uiautomator dump /dev/tty > "$1" 2>/dev/null || true; }
# The system "Allow wireless debugging" prompt (the app's own adb channel asking) can sit over a page: answer Cancel, then shoot.
clear_prompt() {
  for _ in 1 2 3; do
    dump "$OUT/_prompt.xml"
    grep -q 'Allow wireless debugging' "$OUT/_prompt.xml" || return 0
    tap_in "$OUT/_prompt.xml" "Cancel"; sleep 2
  done
}
shot() { sleep "${2:-4}"; clear_prompt; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; dump "$OUT/$1.xml"; }
tap_in() {  # tap the centre of the first node in dump $1 whose text is $2
  local b; b=$(grep -o "text=\"$2\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" "$1" | head -1 | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
  [ -n "$b" ] || return 1
  set -- $b; adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 1
}
read -r W H < <(adb shell wm size | tr -d '\r' | sed -nE 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/p' | tail -1)
up() { adb shell input swipe $((W/2)) $((H*65/100)) $((W/2)) $((H*30/100)) 300; sleep 1; }
has() { grep -q -- "$2" "$OUT/$1.xml"; }
open_page() { adb shell am start -W -n "$PKG/.MainActivity" --es section "$1" --es page "$2" >/dev/null 2>&1; }

# the foreground package after a shot (the dump names it on every node)
on_pkg() { grep -q "package=\"$1\"" "$OUT/$2.xml"; }
# Cloud Me's first start runs its permission walk: open once, come back on top of it.
open_page vault ids; shot 00-first-start 12; adb shell input keyevent 4; sleep 2
# old Account section/page  wait  labels Cloud Me's page must show (ui.account_parity rows; ac_cloud-me/test/test-account-forward-2091.sh proves every old id forwards)
while read -r sec page wait labels; do
  [ -z "$sec" ] && continue
  open_page "$sec" "$page"; shot "$sec-$page" "$wait"
  on_pkg "$ME" "$sec-$page" || bad "$sec-$page: did not land on Cloud Me"
  for l in ${labels//,/ }; do has "$sec-$page" "${l//_/ }" || bad "$sec-$page: label '${l//_/ }' missing"; done
done <<'PAGES'
vault ids 5 Account_IDs
vault cards 5 PayCards
vault entries 5 Entries
vault personal 5 Personal
vault sites 5 Sites
vault snippets 5 Snippets
devices me 6 Backup
devices mesh 5 Mesh
devices peer-control 5 Peer_Control
config cloud-apps 6 Cloud_Apps
config phone-apps 6 Phone_Apps
config runbook 5 Runbook
config desktop 8 Desktop
config infra 10 Infra
config containers 10 Containers
config repos 8 Repos
PAGES
# an id no layout ever had stays in Cloud Account (the link page)
open_page nonesuch nope; shot unknown-id 4
on_pkg "$PKG" unknown-id || bad "unknown id: did not land on the Cloud Account link page"

# #2091 owner correction: Cloud Account's bottom nav is exactly Connect | Sync, both links to Cloud Me > Profile; its Configs (General | Perms | About) is the top bar's
adb shell am force-stop "$PKG" >/dev/null 2>&1; adb shell am start -W -n "$PKG/.MainActivity" >/dev/null 2>&1; shot bar 4
on_pkg "$PKG" bar || bad "bar: Cloud Account did not open"
has bar 'text="Connect"' || bad "bar: no Connect tab"
has bar 'text="Sync"' || bad "bar: no Sync tab"
dump "$OUT/_bar.xml"; tap_in "$OUT/_bar.xml" "Sync"; shot bar-sync 6
on_pkg "$ME" bar-sync || bad "bar: the Sync tab did not open Cloud Me"
open_page sync ""; shot sync-open 6
on_pkg "$ME" sync-open || bad "sync: the OPEN intent for the Sync section did not land on Cloud Me"
open_page configs about; shot configs-about 4
on_pkg "$PKG" configs-about || bad "configs/about: Account's own Configs left Cloud Account"
has configs-about "About" || bad "configs/about: the About page is not drawn"
open_page configs general; shot configs-general 4
on_pkg "$PKG" configs-general || bad "configs/general: Account's own Configs left Cloud Account"
has configs-general "General" || bad "configs/general: the General page is not drawn"

# Pay Cards: add a fake card through the form; the list must show •••• 0002 and never the full number.
open_page vault cards; sleep 6
tap_text() { dump "$OUT/_tap.xml"; tap_in "$OUT/_tap.xml" "$1"; }
if tap_text "Add"; then
  # Fields in order Label, Holder, Number: TAB moves focus, so no tap can land on the wrong field.
  tap_text "Label" && adb shell input text "Test"
  adb shell input keyevent 61; adb shell input keyevent 61; sleep 1
  adb shell input text "4000000000000002"
  adb shell input keyevent 4; sleep 1   # Back with the keyboard up only closes the keyboard
  saved=0; for _ in 1 2 3 4 5; do tap_text "Save" && { saved=1; break; }; up; done; [ "$saved" = 1 ] || bad "cards: no Save"
  shot vault-cards-added 3
  has vault-cards-added "0002" || bad "cards: the masked last four are not shown"
  has vault-cards-added "4000000000000002" && bad "cards: the full number is on screen"
  has vault-cards-added "4000 0000 0000 0002" && bad "cards: the full number is on screen"
else
  bad "cards: no Add action"
fi

adb logcat -d -t 3000 > "$OUT/logcat.txt" 2>/dev/null || true
grep -A20 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -80 > "$OUT/crash.txt" || true
[ -s "$OUT/crash.txt" ] && bad "a crash in logcat (crash.txt)"
grep -q "4000000000000002" "$OUT/logcat.txt" && bad "the card number reached logcat"
ls -la "$OUT"
exit $fail
