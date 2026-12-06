#!/bin/bash
# #2056 emulator walk (test-clock-2056-walk.yml, API 34 pixel_5) of a Ship Cloud Tasks x86_64 debug APK:
#   2056-perms                Configs > Perms opened from the Alarms page's link (the page itself asks for nothing): notifications,
#                             alarms, Do Not Disturb access, full-screen notifications, Turn screen on, each with its real state
#   2056-perms-granted        the same page once full-screen, Turn screen on and Do Not Disturb are granted (adb, as the owner would)
#   2056-alarms-status        the Alarms page with every grant: no banner, the status line
#   2056-editor-title         a new alarm: the name prefilled "Alarm 07:00" (required)
#   2056-mode-toggles         the editor's Sound / Vibration / Hybrid switch rows (exactly one on), Hybrid switched on in -hybrid
#   2056-dnd-range-editor     Add DND entry: its own editor, Start / End wheels, "22:00 to 07:00 · 9 h 0 min", days, title, on/off
#   2056-titled-rows          the rows: "Alarm 07:00", "Gym" and "DND 22:00 to 07:00", each with its title
#   2056-ring-screen          the alarm rings with the screen OFF and a PIN lock, full-screen access granted: the ring screen over it
#   2056-lock-screen-card     the shade pulled down over the lock screen: the ring card is there (dumpsys notification too)
#   2056-ring-report          after Volume Down, unlocked: the Alarms page's ring report (card in the notification centre: yes)
# Writes walk-out/shots/2056-*.png, walk-out/summary.txt, walk-out/ui-*.xml, walk-out/notifications-*.txt, walk-out/ring-report-*.txt.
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
find_xy() {
  python3 -I - walk-out/ui.xml "$1" "${2:-1}" "${3:-exact}" <<'PY'
import re, sys, html
x = open(sys.argv[1], encoding="utf-8").read(); want, nth, mode = sys.argv[2], int(sys.argv[3]), sys.argv[4]
hits = []
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0)
    t = re.search(r'\btext="([^"]*)"', n); d = re.search(r'content-desc="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    vals = [html.unescape(v.group(1)) for v in (t, d) if v]
    ok = any(v == want for v in vals) if mode == "exact" else any(v.startswith(want) for v in vals)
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
at_time() { # the clock set to day +$1 at $2 (HH:MM:SS, UTC)
  ts=$(date -u -d "$(date -u -d "+$1 day" +%Y-%m-%d) $2" +%s)
  adb shell cmd alarm set-time "$((ts * 1000))" >/dev/null 2>&1 || adb shell date -u "$(date -u -d @"$ts" +%m%d%H%M%Y.%S)"
  adb shell date | tee -a walk-out/summary.txt
}
# the ring card as the system holds it, and the app's ring report lines
evidence() {
  adb shell dumpsys notification --noredact > "walk-out/notifications-$1.txt" 2>&1 || true
  c=$(grep -c "clock_alarm_v2" "walk-out/notifications-$1.txt" || true)
  m=$(grep -c "com.diegonmarcos.clocktools.RING" "walk-out/notifications-$1.txt" || true)
  echo "$1: ring channel records: $c, ring-marked records: $m" | tee -a walk-out/summary.txt
  adb logcat -d -s ClockRingReport:I > "walk-out/ring-report-$1.txt" 2>&1 || true
  tail -1 "walk-out/ring-report-$1.txt" | tee -a walk-out/summary.txt
}
clear_field() { adb shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 16); do adb shell input keyevent KEYCODE_DEL; done; }
PIN=1234
lock() { adb shell locksettings set-pin $PIN >/dev/null 2>&1 || true; }
unlock() {
  adb shell input keyevent KEYCODE_WAKEUP; sleep 1
  adb shell locksettings clear --old $PIN >/dev/null 2>&1 || true
  adb shell wm dismiss-keyguard || true; sleep 2
}

# the Perms page's datasets (seed-*.json, materialised by the workflow) as the app's last-known-good copies, as Cloud Store
# would have served them: files/fleetdata-lkg/<path with / as __>.json, owned by the app
seed() {
  d=/data/data/$1/files/fleetdata-lkg
  adb shell mkdir -p $d
  adb push seed-perms-catalogue.json $d/shared__fleet__perms-catalogue.json >/dev/null
  adb push seed-app-perms.json $d/shared__app-perms.json >/dev/null
  adb push seed-fleet-perms.json $d/shared__fleet-perms.json >/dev/null
  u=$(adb shell stat -c %u /data/data/$1 | tr -d '\r')
  adb shell chown -R $u:$u /data/data/$1/files; adb shell restorecon -R /data/data/$1/files >/dev/null 2>&1 || true
  adb shell ls -l $d | tee -a walk-out/summary.txt
}
PKG=com.diegonmarcos.cloudagenda
adb install -r -g tasks.apk || echo "::error::tasks install failed"
seed $PKG
adb shell setprop persist.sys.timezone UTC || true
adb shell cmd alarm set-timezone UTC >/dev/null 2>&1 || true
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
for k in com.google.android.inputmethod.latin com.android.inputmethod.latin; do adb shell pm disable-user --user 0 $k >/dev/null 2>&1 || true; done
for i in $( (adb shell ime list -s; adb shell cmd input_method list -s) 2>/dev/null | tr -d '\r' | sort -u); do adb shell ime disable "$i" >/dev/null 2>&1 || true; done
# the phone's grants start refused where Android refuses them: full-screen (an app outside the alarm role), Turn screen on, DND
adb shell appops set --uid $PKG USE_FULL_SCREEN_INTENT deny || true
adb shell appops set $PKG USE_FULL_SCREEN_INTENT deny || true
adb shell appops set $PKG TURN_SCREEN_ON default || true
at_time 1 06:00:00
open_alarms() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8; dump; grep -q 'text="Alarms"' walk-out/ui.xml || tap Clock; tap Alarms; sleep 2; }

# ── Configs > Perms, reached only through the Alarms page's link ──
open_alarms
shot 2056-alarms-missing-grants; keep_ui alarms-missing
tap "Open Configs > Perms"; sleep 4
shot 2056-perms; keep_ui perms
adb shell input swipe 540 1700 540 700 400; sleep 2; shot 2056-perms-scrolled; keep_ui perms-scrolled
adb shell appops set --uid $PKG USE_FULL_SCREEN_INTENT allow || true
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow || true
adb shell appops set $PKG TURN_SCREEN_ON allow || true
adb shell cmd notification allow_dnd $PKG || true
for op in USE_FULL_SCREEN_INTENT TURN_SCREEN_ON; do adb shell appops get $PKG $op | tee -a walk-out/summary.txt; done
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
shot 2056-perms-granted; keep_ui perms-granted
open_alarms
shot 2056-alarms-status; keep_ui alarms-status

# ── titles: a new alarm's name is prefilled "Alarm 07:00"; one kept, one renamed "Gym" ──
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
shot 2056-editor-title; keep_ui editor-title
tap Save; sleep 2
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
tap "Alarm 07:00"; clear_field; adb shell input text "Gym"; sleep 1
# the mode rows: Sound / Vibration / Hybrid, exactly one on
adb shell input swipe 540 2000 540 1300 500; sleep 2
shot 2056-mode-toggles; keep_ui mode-toggles
tap Hybrid; sleep 1
shot 2056-mode-toggles-hybrid; keep_ui mode-toggles-hybrid
tap Sound; sleep 1
tap Save; sleep 2

# ── a DND entry: its own range editor ──
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add DND entry"; sleep 2
shot 2056-dnd-range-editor; keep_ui dnd-range-editor
tap Save; sleep 2
adb shell input swipe 540 1200 540 1900 400; sleep 1
shot 2056-titled-rows; keep_ui titled-rows

# ── the ring: screen off, PIN lock, full-screen access granted ──
adb shell input keyevent KEYCODE_HOME; sleep 1
lock
at_time 1 06:59:40
adb shell input keyevent KEYCODE_SLEEP
sleep 45
shot 2056-ring-screen; keep_ui ring-screen
adb shell dumpsys window | grep -E "mCurrentFocus|isKeyguardShowing|mShowingLockscreen|KeyguardShowing" | tee -a walk-out/summary.txt
evidence ringing
adb shell cmd statusbar expand-notifications; sleep 3
shot 2056-lock-screen-card; keep_ui lock-screen-card
adb shell cmd statusbar collapse; sleep 1
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
evidence after-volume-down
unlock
open_alarms
shot 2056-ring-report; keep_ui ring-report
adb logcat -d -s ClockRingReport:I > walk-out/ring-report-all.txt 2>&1 || true
timeout 30 adb logcat -d -v threadtime "*:E" > walk-out/logcat-errors.txt || true
# ── (SuperApp) its Configs > Perms with the notification access row (the Notify > Cards > Background pill opens it) ──
if [ -f superapp.apk ]; then
  SPKG=com.diegonmarcos.superapp
  adb install -r -g superapp.apk || echo "::error::superapp install failed"
  seed $SPKG
  adb shell am start -n $SPKG/com.diegonmarcos.superapp.perms.PermsActivity >/dev/null 2>&1; sleep 8
  shot 2056-perms-superapp; keep_ui perms-superapp
  for i in 1 2 3 4 5 6; do adb shell input swipe 540 1800 540 600 400; sleep 1; dump; grep -q 'Notification access\|notification access\|Notification listener' walk-out/ui.xml && break; done
  shot 2056-perms-superapp-listener; keep_ui perms-superapp-listener
fi
echo "walk done" | tee -a walk-out/summary.txt
