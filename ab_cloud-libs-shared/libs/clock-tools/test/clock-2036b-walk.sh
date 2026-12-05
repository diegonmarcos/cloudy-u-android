#!/bin/bash
# #2036 reopened 2026-12-05 emulator walk (test-clock-2036b-walk.yml, API 34 pixel_5). The #1986 walk held every grant and
# had the lock screen disabled; this one rings the same 07:05 daily alarm of Cloud Tasks with a PIN lock set:
#   1  full-screen access DENIED (appops USE_FULL_SCREEN_INTENT deny, uid and package modes: -g leaves the uid mode allow), screen off and locked: the card on the lock screen,
#      the card expanded with Stop / Snooze / +5 / +10 / Dismiss, then KEYCODE_VOLUME_DOWN on the lock screen stops it
#   2  full-screen access ALLOWED, screen off and locked: the ring screen over the lock screen, then the screen switched off
#      (KEYCODE_SLEEP): the ring turns it on again, and KEYCODE_VOLUME_DOWN stops it
#   3  notifications REVOKED (pm revoke POST_NOTIFICATIONS): the ring has no card; KEYCODE_VOLUME_DOWN stops it; the Alarms
#      page's ring report names the failed step
#   4  the app in front, unlocked: the ring screen opens directly; KEYCODE_VOLUME_DOWN on it stops the ring
# After each ring: dumpsys notification and the ClockRingReport log lines (the app's log route) are kept.
# Writes walk-out/shots/clock-2036b-*.png, walk-out/summary.txt, walk-out/ui-*.xml, walk-out/notifications-*.txt, walk-out/ring-report-*.txt.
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
shot() { adb exec-out screencap -p > "walk-out/shots/clock-2036b-$1.png"; echo "shot $1" >> walk-out/summary.txt; }
dump() { for t in 1 2 3 4; do adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > walk-out/ui.xml; grep -q "<hierarchy" walk-out/ui.xml && break; sleep 2; done; }
# prints "x y" of the [n]th (default 1st) node whose text or content-desc is exactly $1 (optionally starting with it: $3=prefix)
find_xy() {
  python3 -I - walk-out/ui.xml "$1" "${2:-1}" "${3:-exact}" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read(); want, nth, mode = sys.argv[2], int(sys.argv[3]), sys.argv[4]
hits = []
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0)
    t = re.search(r'\btext="([^"]*)"', n); d = re.search(r'content-desc="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    vals = [v.group(1) for v in (t, d) if v]
    ok = any(v == want for v in vals) if mode == "exact" else any(v.startswith(want) for v in vals)
    if b and ok:
        a, bb, c, dd = map(int, b.groups())
        if c > a and dd > bb: hits.append(((a + c) // 2, (bb + dd) // 2))
if len(hits) >= nth: print(*hits[nth - 1])
PY
}
tap() { # tap node $1 (nth $2)
  dump
  if grep -q "isn't responding" walk-out/ui.xml; then echo "ANR dialog dismissed" >> walk-out/summary.txt; adb shell input keyevent KEYCODE_BACK; sleep 2; dump; fi
  xy=$(find_xy "$1" "${2:-1}" "${3:-exact}")
  echo "tap '$1' -> '${xy:-NOT FOUND}'" | tee -a walk-out/summary.txt
  [ -n "$xy" ] && adb shell input tap $xy
  sleep "${TAP_WAIT:-3}"
}
keep_ui() { n=$((n + 1)); dump; cp walk-out/ui.xml "walk-out/ui-$n-$1.xml"; }
PIN=1234
# the ring of day $1 (0 = today) at 07:05: the clock set to 07:04:40 of that day; the alarm repeats every day
ring_on_day() {
  ts=$(date -u -d "$(date -u -d "+$1 day" +%Y-%m-%d) 07:04:40" +%s)
  adb shell cmd alarm set-time "$((ts * 1000))" >/dev/null 2>&1 || adb shell date -u "$(date -u -d @"$ts" +%m%d%H%M%Y.%S)"
  adb shell date | tee -a walk-out/summary.txt
}
# whether the ring card is up (dumpsys notification) and the app's ring report lines, kept as files
evidence() {
  adb shell dumpsys notification --noredact > "walk-out/notifications-$1.txt" 2>&1 || true
  c=$(grep -c "clock_alarm_v2" "walk-out/notifications-$1.txt" || true)
  echo "$1: ring card records in dumpsys notification: $c" | tee -a walk-out/summary.txt
  adb logcat -d -s ClockRingReport:I > "walk-out/ring-report-$1.txt" 2>&1 || true
  tail -1 "walk-out/ring-report-$1.txt" | tee -a walk-out/summary.txt
  adb shell dumpsys media_session > "walk-out/media-session-$1.txt" 2>&1 || true
  adb shell dumpsys audio > "walk-out/audio-$1.txt" 2>&1 || true
  grep -E "STREAM_ALARM|adjustSuggestedStreamVolume|adjustStreamVolume" "walk-out/audio-$1.txt" | tail -8 >> walk-out/summary.txt
}
unlock() {
  adb shell input keyevent KEYCODE_WAKEUP; sleep 1
  adb shell locksettings clear --old $PIN >/dev/null 2>&1 || true
  adb shell wm dismiss-keyguard || true; sleep 2
}
lock() { adb shell locksettings set-pin $PIN >/dev/null 2>&1 || true; }

PKG=com.diegonmarcos.cloudagenda
adb install -r -g tasks.apk || echo "::error::tasks install failed"
adb shell setprop persist.sys.timezone UTC || true
adb shell cmd alarm set-timezone UTC >/dev/null 2>&1 || true
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
tap Clock
tap Alarms; shot tasks-06-alarms
tap "Add alarm"; sleep 2
# the reference's state: 07:05, every day, Sound off, Snooze 5 minutes
TAP_WAIT=1
for v in 01 02 03 04 05; do tap "$v"; done
dump
for i in 1 2 3 4 5 6 7; do
  xy=$(python3 -I - walk-out/ui.xml "$i" <<'PY'
import re, sys
x = open(sys.argv[1], encoding="utf-8").read(); i = int(sys.argv[2]); hits = []
for m in re.finditer(r'<node\b[^>]*>', x):
  n = m.group(0); t = re.search(r'\btext="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
  if t and t.group(1) in ("M", "T", "W", "F", "S") and b:
      a, bb, c, dd = map(int, b.groups()); hits.append(((a + c) // 2, (bb + dd) // 2))
hits.sort()
if len(hits) >= i: print(*hits[i - 1])
PY
)
  [ -n "$xy" ] && adb shell input tap $xy && sleep 1
done
# the alarm keeps its sound (the system alarm sound): a phone's ring plays on the alarm stream, and a volume key with the
# screen off only reaches a stream that is really playing
TAP_WAIT=2
tap Snooze; tap "5 min"; tap OK
TAP_WAIT=3
shot tasks-07-alarm-editor; keep_ui alarm-editor
adb shell input swipe 540 2000 540 1300 500; sleep 2; shot tasks-08-alarm-editor-sheet-scrolled
tap Save; sleep 2; shot tasks-09-alarms-saved

# ── 1: full-screen access DENIED, screen off and locked ──
adb shell appops set --uid $PKG USE_FULL_SCREEN_INTENT deny || true
adb shell appops set $PKG USE_FULL_SCREEN_INTENT deny || true
adb shell appops get $PKG USE_FULL_SCREEN_INTENT | tee -a walk-out/summary.txt
adb shell input keyevent KEYCODE_HOME; sleep 2
lock; ring_on_day 0
adb shell input keyevent KEYCODE_SLEEP
sleep 40
adb shell input keyevent KEYCODE_WAKEUP; sleep 3
shot 1a-lock-screen-card-fsi-denied; keep_ui lock-card
adb shell cmd statusbar expand-notifications; sleep 3
dump; ex=$(find_xy "Expand"); [ -z "$ex" ] && ex=$(find_xy "Expand button")
# uiautomator cannot dump a secure lock screen: the card's chevron is tapped where the lock-screen shot shows it (pixel_5,
# 1080 x 2340: the first card's right edge), and a downward swipe on the card expands it if the tap did not
if [ -n "$ex" ]; then adb shell input tap $ex; else adb shell input tap 958 729; fi; sleep 2
shot card-expanded-fsi-denied-tap
adb shell input swipe 540 700 540 1300 400; sleep 2
shot card-expanded-fsi-denied; keep_ui card-expanded
evidence 1-ringing
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
shot stopped-by-volume-down-1-lock-screen; keep_ui stopped-1
evidence 1-after-volume-down
adb shell cmd statusbar collapse; sleep 1

# ── 2: full-screen access ALLOWED, screen off and locked: the ring screen over the lock screen; Volume Down, screen off ──
adb shell appops set --uid $PKG USE_FULL_SCREEN_INTENT allow || true
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow || true
adb shell appops get $PKG USE_FULL_SCREEN_INTENT | tee -a walk-out/summary.txt
ring_on_day 1
adb shell input keyevent KEYCODE_SLEEP
sleep 40
shot ring-screen-over-lock; keep_ui ring-over-lock
adb shell dumpsys window | grep -E "mCurrentFocus|isKeyguardShowing|mShowingLockscreen|KeyguardShowing" | tee -a walk-out/summary.txt
evidence 2-ringing
adb shell input keyevent KEYCODE_SLEEP; sleep 3
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
adb shell input keyevent KEYCODE_WAKEUP; sleep 3
shot stopped-by-volume-down-2-screen-off; keep_ui stopped-2
evidence 2-after-volume-down

# ── 3: notifications REVOKED: no card at all; Volume Down still stops it; the report names the step ──
adb shell pm revoke $PKG android.permission.POST_NOTIFICATIONS || true
ring_on_day 2
adb shell input keyevent KEYCODE_SLEEP
sleep 40
adb shell input keyevent KEYCODE_WAKEUP; sleep 3
shot 3a-notifications-off-ringing; keep_ui notifications-off
evidence 3-ringing
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
evidence 3-after-volume-down
unlock
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
tap Clock; tap Alarms; sleep 2
shot alarms-ring-report-notifications-off; keep_ui alarms-report-3
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true

# ── 4: the app in front, unlocked: the ring screen opens directly; Volume Down on it ──
ring_on_day 3
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 35
shot 4a-ring-screen-app-in-front; keep_ui ring-in-front
evidence 4-ringing
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
shot stopped-by-volume-down-4-ring-screen; keep_ui stopped-4
evidence 4-after-volume-down
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
tap Clock; tap Alarms; sleep 2
shot alarms-ring-report; keep_ui alarms-report-4
adb logcat -d -s ClockRingReport:I > walk-out/ring-report-all.txt 2>&1 || true
timeout 30 adb logcat -d -v threadtime "*:E" > walk-out/logcat-errors.txt || true
