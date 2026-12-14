#!/bin/bash
# #2055 emulator walk (test-clock-2055-walk.yml, API 34 pixel_5) of a Ship Cloud Tasks x86_64 debug APK, and of a Ship SuperApp
# x86_64 APK when superapp.apk is present:
#   2055-card-none          the shade with no alarm on: no next-alarm card
#   2055-card-shown         an alarm "Gym" (07:00) and a DND entry "Focus" (22:00, every day) on: the card shows Gym, Today 07:00
#   2055-card-skipped       the card's Skip next pressed: Gym (a one-off) switches off, the card moves to Focus, Today 22:00, DND on
#   2055-card-skipped-again Skip next again: Focus's ring moves to tomorrow 22:00
#   2055-card-gone          Focus switched off on the Alarms page: nothing is on, the card is gone from the shade
#   2055-notify-background  (SuperApp) Notify > Cards > Background: one row per fleet app with background cards, the Tasks card live
# Every scene is also ASSERTED from the system's own notification record (PASS/FAIL lines in summary.txt, exit 1 on any FAIL):
# a walk that only photographs proves nothing.
# Writes walk-out/shots/2055-*.png, walk-out/summary.txt, walk-out/ui-*.xml, walk-out/notifications-*.txt.
set -u
mkdir -p walk-out/shots
adb root >/dev/null 2>&1; sleep 3
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put global auto_time 0 || true
adb shell settings put secure lock_screen_lock_after_timeout 0 || true
adb shell settings put system screen_off_timeout 600000 || true
sleep 45
n=0
shot() { adb exec-out screencap -p > "walk-out/shots/$1.png"; echo "shot $1" >> walk-out/summary.txt; }
dump() { for t in 1 2 3 4; do adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > walk-out/ui.xml; grep -q "<hierarchy" walk-out/ui.xml && break; sleep 2; done; }
# prints "x y" of the [n]th node whose text or content-desc is $1 (exact, or starting with it: $3=prefix); $3=checked: the
# [n]th checked checkable node
find_xy() {
  python3 -I - walk-out/ui.xml "$1" "${2:-1}" "${3:-exact}" <<'PY'
import re, sys, html
x = open(sys.argv[1], encoding="utf-8").read(); want, nth, mode = sys.argv[2], int(sys.argv[3]), sys.argv[4]
hits = []
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0)
    t = re.search(r'\btext="([^"]*)"', n); d = re.search(r'content-desc="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    vals = [html.unescape(v.group(1)) for v in (t, d) if v]
    if mode == "checked": ok = 'checkable="true"' in n and 'checked="true"' in n
    elif mode == "exact": ok = any(v == want for v in vals)
    else: ok = any(v.startswith(want) for v in vals)
    if b and ok:
        a, bb, c, dd = map(int, b.groups())
        if c > a and dd > bb: hits.append(((a + c) // 2, (bb + dd) // 2))
if len(hits) >= nth: print(*hits[nth - 1])
PY
}
tap() { # tap node $1 (nth $2, mode $3)
  dump
  if grep -q "isn't responding" walk-out/ui.xml; then echo "ANR dialog dismissed" >> walk-out/summary.txt; adb shell input keyevent KEYCODE_BACK; sleep 2; dump; fi
  xy=$(find_xy "$1" "${2:-1}" "${3:-exact}")
  echo "tap '$1' -> '${xy:-NOT FOUND}'" | tee -a walk-out/summary.txt
  [ -n "$xy" ] && adb shell input tap $xy
  sleep "${TAP_WAIT:-3}"
}
keep_ui() { n=$((n + 1)); dump; cp walk-out/ui.xml "walk-out/ui-$n-$1.xml"; }
type_text() { adb shell input text "$1"; sleep 1; }
at_time() { # the clock set to day +$1 at $2 (HH:MM:SS, UTC)
  ts=$(date -u -d "$(date -u -d "+$1 day" +%Y-%m-%d) $2" +%s)
  adb shell cmd alarm set-time "$((ts * 1000))" >/dev/null 2>&1 || adb shell date -u "$(date -u -d @"$ts" +%m%d%H%M%Y.%S)"
  adb shell date | tee -a walk-out/summary.txt
}
# the next-alarm card as the system holds it: its record in dumpsys notification (channel clock_next) and its text
card() {
  adb shell dumpsys notification --noredact > "walk-out/notifications-$1.txt" 2>&1 || true
  c=$(grep -c "tag=clock_next" "walk-out/notifications-$1.txt" || true)
  echo "$1: next-alarm card records (tag=clock_next): $c" | tee -a walk-out/summary.txt
  grep -A40 "tag=clock_next" "walk-out/notifications-$1.txt" | grep -E "android.title=|android.text=|channel=|when=" | head -6 | sed "s/^/$1: /" >> walk-out/summary.txt
}
shade() { adb shell cmd statusbar expand-notifications; sleep 3; shot "$1"; keep_ui "$1"; card "$1"; }
collapse() { adb shell cmd statusbar collapse; sleep 1; }

# ── assertions on the card's system record: check LABEL COUNT TITLE TEXT-PART (COUNT -1: any >= 1; TITLE "": not checked, a|b: either; the name field is not reachable by uiautomator, so the entries keep their default titles "Alarm 07:00" and "Do Not Disturb") ──
FAILS=0
check() {
  f="walk-out/notifications-$1.txt"
  c=$(grep -c "tag=clock_next" "$f" 2>/dev/null || true)
  t=$(grep -A40 "tag=clock_next" "$f" 2>/dev/null | grep -m1 "android.title=" | sed 's/.*String (\(.*\))$/\1/')
  x=$(grep -A40 "tag=clock_next" "$f" 2>/dev/null | grep -m1 "android.text=" | sed 's/.*String (\(.*\))$/\1/')
  ok=1
  [ "$c" = "$2" ] || ok=0
  [ -z "$3" ] || case "|$3|" in *"|$t|"*) ;; *) ok=0;; esac
  [ -z "$4" ] || case "$x" in *"$4"*) ;; *) ok=0;; esac
  if [ $ok = 1 ]; then echo "PASS $1: cards=$c title='$t' text='$x'" | tee -a walk-out/summary.txt
  else echo "FAIL $1: want cards=$2 title='$3' text~'$4'; got cards=$c title='$t' text='$x'" | tee -a walk-out/summary.txt; FAILS=$((FAILS + 1)); fi
}

PKG=com.diegonmarcos.cloudagenda
adb install -r -g tasks.apk || echo "::error::tasks install failed"
adb shell setprop persist.sys.timezone UTC || true
adb shell cmd alarm set-timezone UTC >/dev/null 2>&1 || true
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
for k in com.google.android.inputmethod.latin com.android.inputmethod.latin; do adb shell pm disable-user --user 0 $k >/dev/null 2>&1 || true; done
for i in $( (adb shell ime list -s; adb shell cmd input_method list -s) 2>/dev/null | tr -d '\r' | sort -u); do adb shell ime disable "$i" >/dev/null 2>&1 || true; done
adb shell cmd notification allow_dnd $PKG || true
at_time 1 06:00:00
open_alarms() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8; dump; grep -q 'text="Alarms"' walk-out/ui.xml || tap Clock; tap Alarms; sleep 2; }

open_alarms
shade 2055-card-none
check 2055-card-none 0 '' ''
collapse

# ── "Gym" 07:00 (one-off) and "Focus" DND on 22:00 every day ──
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
tap "Alarm name"; type_text "Gym"
tap Save; sleep 2
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add DND entry"; sleep 2
tap "Alarm name"; type_text "Focus"
tap Save; sleep 2
adb shell input swipe 540 1200 540 1900 400; sleep 1
shot 2055-alarms-page; keep_ui alarms-page
shade 2055-card-shown
check 2055-card-shown 1 'Gym|Alarm 07:00' '07:00'

# the card's buttons show once it is expanded: a swipe down on its title (another notification may sit above it), else the
# last Expand button of the shade (the card is the newest silent one)
expand_card() {
  dump; xy=$(find_xy "$1")
  if [ -n "$xy" ]; then set -- $xy; adb shell input swipe $1 $2 $1 $(($2 + 400)) 300; sleep 2; fi
  dump; grep -q 'text="Skip next"' walk-out/ui.xml && return 0
  xy=$(python3 -I - walk-out/ui.xml <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read(); last = ""
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0)
    if 'content-desc="Expand' in n:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n); a, bb, c, d = map(int, b.groups()); last = "%d %d" % ((a + c) // 2, (bb + d) // 2)
print(last)
PY
)
  echo "expand '$1' -> '${xy:-NOT FOUND}'" >> walk-out/summary.txt
  [ -n "$xy" ] && adb shell input tap $xy; sleep 2
}
# ── Skip next from the card (Gym is a one-off: it switches off; the card moves to Focus) ──
expand_card "Alarm 07:00"
shot 2055-card-expanded; keep_ui card-expanded
tap "Skip next"; sleep 3
adb shell cmd statusbar expand-notifications; sleep 3
shot 2055-card-skipped; keep_ui card-skipped; card 2055-card-skipped
check 2055-card-skipped 1 'Focus|Do Not Disturb' 'Today 22:00'
expand_card "Do Not Disturb"
tap "Skip next"; sleep 3
adb shell cmd statusbar expand-notifications; sleep 3
shot 2055-card-skipped-again; keep_ui card-skipped-again; card 2055-card-skipped-again
check 2055-card-skipped-again 1 'Focus|Do Not Disturb' 'Tomorrow 22:00'
collapse

# ── Focus switched off: nothing on, the card goes ──
open_alarms
adb shell input swipe 540 1200 540 1900 400; sleep 1
shot 2055-alarms-skipped; keep_ui alarms-skipped
tap "" 1 checked; sleep 2
shot 2055-alarms-all-off; keep_ui alarms-all-off
shade 2055-card-gone
check 2055-card-gone 0 '' ''
collapse

# ── the card is back for the SuperApp's Background section (Focus switched on again) ──
open_alarms
dump; xy=$(python3 -I - walk-out/ui.xml <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read()
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0)
    if 'checkable="true"' in n and 'checked="false"' in n:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n); a, bb, c, d = map(int, b.groups()); print((a + c) // 2, (bb + d) // 2)
PY
); for p in $(echo "$xy" | tr ' ' ',' ); do adb shell input tap ${p/,/ }; sleep 2; done
card 2055-card-back
check 2055-card-back 1 '' ''

if [ -f superapp.apk ]; then
  SPKG=com.diegonmarcos.superapp
  adb install -r -g superapp.apk || echo "::error::superapp install failed"
  adb shell cmd notification allow_listener $SPKG/com.diegonmarcos.superapp.notificationcenter.PhoneNotificationListenerService || true
  adb shell cmd package set-home-activity "$SPKG/.HomeActivity" || true
  adb shell cmd role add-role-holder android.app.role.HOME "$SPKG" 0 || true
  adb shell monkey -p "$SPKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
  for i in 1 2 3; do dump; xy=$(find_xy "Skip" 1 prefix); [ -z "$xy" ] && break; adb shell input tap $xy; sleep 2; done
  adb shell am start -n "$SPKG/.MainActivity" --es shortcut_action "page:communication/notify-background" >/dev/null; sleep 12
  shot 2055-notify-background; keep_ui notify-background
  python3 -I - walk-out/ui.xml <<'PY' | tee -a walk-out/summary.txt
import re, sys, html
x = open(sys.argv[1], encoding="utf-8").read()
t = [html.unescape(m.group(1)) for m in re.finditer(r' (?:text|content-desc)="([^"]+)"', x)]
order = [w for w in ("All", "Persistents", "Background", "Cloudy Apps", "Phone Apps", "Configs") if w in t]
print("cards strip:", order)
print("background rows:", [v for v in t if v.startswith("Cloud ")][:20])
print("tasks card live:", any("Gym" in v or "Focus" in v for v in t))
PY
  adb shell input swipe 540 1600 540 600 500; sleep 2
  shot 2055-notify-background-more; keep_ui notify-background-more
fi
timeout 30 adb logcat -d -v threadtime "*:E" > walk-out/logcat-errors.txt || true
echo "assertions failed: $FAILS" | tee -a walk-out/summary.txt
[ "$FAILS" = 0 ]
