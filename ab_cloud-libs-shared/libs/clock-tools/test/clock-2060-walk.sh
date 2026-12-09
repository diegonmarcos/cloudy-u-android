#!/bin/bash
# #2060 emulator walk (test-clock-2060-walk.yml, API 34 pixel_5) of a Ship Cloud Tasks x86_64 debug APK: the next-alarm card
# stays in the notification centre while an alarm is on, through everything that removes a card:
#   2060-card-shown                    an alarm "Gym" on: the card in the shade
#   2060-card-after-swipe              the card swiped sideways in the shade: back at once (its delete intent re-posts it)
#   2060-alarms-guard                  the Alarms page line: in the notification centre, put back N× after a swipe
#   2060-card-after-clear-all          the shade's Clear all: the card stays
#   2060-card-after-force-stop         am force-stop: the system removed it (expected: a stopped app runs nothing)
#   2060-card-after-force-stop-restart the app started again (not on the Alarms page): the startup provider put it back
#   2060-card-after-update             adb install -r (an app update): back (MY_PACKAGE_REPLACED / process start)
#   2060-card-after-reboot             adb reboot: back after BOOT_COMPLETED
# Each scene also writes the system's own record (dumpsys notification, tag=clock_next) to walk-out/summary.txt and
# walk-out/card-counts.txt; the verdict step fails the job when a scene that must hold the card does not.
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
  echo "$1 $c" >> walk-out/card-counts.txt
  echo "$1: next-alarm card records (tag=clock_next): $c" | tee -a walk-out/summary.txt
  grep -A40 "tag=clock_next" "walk-out/notifications-$1.txt" | grep -E "android.title=|android.text=|channel=|when=" | head -6 | sed "s/^/$1: /" >> walk-out/summary.txt
}
shade() { adb shell cmd statusbar expand-notifications; sleep 3; shot "$1"; keep_ui "$1"; card "$1"; }
collapse() { adb shell cmd statusbar collapse; sleep 1; }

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

PKG=com.diegonmarcos.cloudagenda
adb install -r -g tasks.apk || echo "::error::tasks install failed"
adb shell setprop persist.sys.timezone UTC || true
adb shell cmd alarm set-timezone UTC >/dev/null 2>&1 || true
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
for k in com.google.android.inputmethod.latin com.android.inputmethod.latin; do adb shell pm disable-user --user 0 $k >/dev/null 2>&1 || true; done
for i in $( (adb shell ime list -s; adb shell cmd input_method list -s) 2>/dev/null | tr -d '\r' | sort -u); do adb shell ime disable "$i" >/dev/null 2>&1 || true; done
at_time 1 06:00:00
open_alarms() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8; dump; grep -q 'text="Alarms"' walk-out/ui.xml || tap Clock; tap Alarms; sleep 2; }

# ── an alarm "Gym" on (every day) ──
open_alarms
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
tap "Alarm name"; type_text "Gym"
tap Save; sleep 2
shade 2060-card-shown

# ── swiped sideways in the shade ──
dump; xy=$(find_xy "Today 07:00" 1 prefix)
echo "swipe card at '${xy:-NOT FOUND}'" >> walk-out/summary.txt
if [ -n "$xy" ]; then set -- $xy; adb shell input swipe $1 $2 $(($1 + 900)) $2 250; fi
sleep 4
shot 2060-card-after-swipe; keep_ui after-swipe; card 2060-card-after-swipe
# a second swipe: back again
dump; xy=$(find_xy "Today 07:00" 1 prefix); if [ -n "$xy" ]; then set -- $xy; adb shell input swipe $1 $2 $(($1 + 900)) $2 250; fi
sleep 4; card 2060-card-after-swipe-2
collapse
adb logcat -d -v threadtime | grep -iE "clock_next|next_repost|ClockReceiver" | tail -40 > walk-out/logcat-swipe.txt || true

# ── the Alarms page line: the card's real state and the put-back counts ──
open_alarms
adb shell input swipe 540 1200 540 1900 400; sleep 1
shot 2060-alarms-guard; keep_ui alarms-guard
python3 -I - walk-out/ui.xml <<'PY2' | tee -a walk-out/summary.txt
import re, sys, html
x = open(sys.argv[1], encoding="utf-8").read()
g = [html.unescape(m.group(1)) for m in re.finditer(r' text="(Next-alarm card:[^"]*)"', x)]
print("guard line:", g)
m = re.search(r"put back (\d+)\u00d7 after a swipe", g[0]) if g else None
open("walk-out/card-counts.txt", "a").write("2060-guard-swipes %s\n" % (m.group(1) if m else 0))
PY2

# ── Clear all (a clearable notification first: the shade shows Clear all only when something can be cleared) ──
adb shell cmd notification post -t "Walk 2060" walk2060 "a clearable notification" >/dev/null 2>&1 || true
sleep 2
adb shell cmd statusbar expand-notifications; sleep 3
tap "Clear all"; sleep 3
adb shell cmd statusbar expand-notifications; sleep 2
shot 2060-card-after-clear-all; keep_ui after-clear-all; card 2060-card-after-clear-all
echo "2060-clearable-left $(grep -c "tag=walk2060" walk-out/notifications-2060-card-after-clear-all.txt || true)" >> walk-out/card-counts.txt
collapse

# ── force-stop, then the app started again (its launcher page, not the Alarms page) ──
adb shell am force-stop $PKG; sleep 3
card 2060-card-after-force-stop
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
adb shell input keyevent KEYCODE_HOME; sleep 2
shade 2060-card-after-force-stop-restart
collapse

# ── an app update ──
adb install -r tasks.apk || echo "::error::reinstall failed"
sleep 12
shade 2060-card-after-update
collapse

# ── reboot ──
adb reboot
adb wait-for-device
for i in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
adb root >/dev/null 2>&1; sleep 3
adb wait-for-device
sleep 40
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true; sleep 2
shade 2060-card-after-reboot
collapse
timeout 30 adb logcat -d -v threadtime "*:E" > walk-out/logcat-errors.txt || true
