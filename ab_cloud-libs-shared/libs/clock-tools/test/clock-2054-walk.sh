#!/bin/bash
# #2054 emulator walk (test-clock-2054-walk.yml, API 34 pixel_5) of a Ship Cloud Tasks x86_64 debug APK:
#   2054-top-bar            the Clock's subpages on the fleet's top subpage bar: World clock, Alarms, then the rest (no island)
#   2054-mode-picker        the alarm editor's Ring mode picker (Sound / Vibration only / Hybrid)
#   2054-titled-alarms      two titled alarms on the Alarms page, each row with its title and mode
#   2054-dnd-on             a DND-on entry ("Focus", 22:00) firing: Do Not Disturb on (status bar icon), and its note
#   2054-hybrid-before-60s  the Hybrid alarm ("Gym", 07:00) ringing 20 s in, while Do Not Disturb is on: vibration only
#   2054-hybrid-after-60s   the same ring 70 s in: its sound has started (dumpsys audio: an alarm player started; the ring
#                           report's sound_at), the vibration going on; then Volume Down stops it
# Writes walk-out/shots/2054-*.png, walk-out/summary.txt, walk-out/ui-*.xml, walk-out/notifications-*.txt, walk-out/ring-report-*.txt.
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
# no soft keyboard: typed text goes to the focused field as key events and never covers the editor's Save pill
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
# the keyboard apps themselves are switched off (adb root): with no input method the field still takes key events
for k in com.google.android.inputmethod.latin com.android.inputmethod.latin; do adb shell pm disable-user --user 0 $k >/dev/null 2>&1 || true; done
for i in $( (adb shell ime list -s; adb shell cmd input_method list -s) 2>/dev/null | tr -d '\r' | sort -u); do adb shell ime disable "$i" >/dev/null 2>&1 || true; done
# types $1 into the focused field as key events (no soft keyboard: Back would close the editor, the keyboard covers Save)
type_text() {
  adb shell input text "$1"; sleep 1
  adb shell dumpsys input_method | grep -q "mInputShown=true" && echo "soft keyboard still up after typing $1" >> walk-out/summary.txt || true
}
at_time() { # the clock set to day +$1 at $2 (HH:MM:SS, UTC)
  ts=$(date -u -d "$(date -u -d "+$1 day" +%Y-%m-%d) $2" +%s)
  adb shell cmd alarm set-time "$((ts * 1000))" >/dev/null 2>&1 || adb shell date -u "$(date -u -d @"$ts" +%m%d%H%M%Y.%S)"
  adb shell date | tee -a walk-out/summary.txt
}
open_alarms() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8; dump; grep -q 'text="Alarms"' walk-out/ui.xml || tap Clock; tap Alarms; sleep 2; }

adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
tap Clock; sleep 2
shot 2054-top-bar; keep_ui top-bar
# the bar's order as drawn (left to right), and no island left at the bottom
python3 -I - walk-out/ui.xml <<'PY' | tee -a walk-out/summary.txt
import re, sys
x = open(sys.argv[1], encoding="utf-8").read(); names = ["World clock", "Alarms", "Stopwatch", "Timers", "Interval", "Bedtime", "Pomodoro"]; seen = {}
for m in re.finditer(r'<node\b[^>]*>', x):
    n = m.group(0); t = re.search(r'\btext="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
    if t and b and t.group(1) in names and t.group(1) not in seen: seen[t.group(1)] = (int(b.group(2)), int(b.group(1)))
order = [k for k, _ in sorted(seen.items(), key=lambda kv: (kv[1][0] // 40, kv[1][1]))]
print("top bar order:", order, "y:", sorted({v[0] for v in seen.values()}))
print("top bar order ok" if order[:2] == ["World clock", "Alarms"] and len(order) >= 4 else "top bar order NOT as expected")
PY
tap Alarms; sleep 2

# ── the Hybrid alarm "Gym" at 07:00 (one-off), chosen in the Ring mode picker ──
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
tap "Alarm name"; type_text "Gym"
tap "Ring mode"; sleep 1
shot 2054-mode-picker; keep_ui mode-picker
tap "Hybrid: 1 min vibration, then sound"; sleep 1
shot 2054-mode-picker-hybrid
tap OK
shot 2054-editor-hybrid-titled; keep_ui editor-gym
tap Save; sleep 2

# ── a second titled alarm "Pills" at 08:00, Vibration only ──
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add alarm"; sleep 2
TAP_WAIT=1; tap "08"; TAP_WAIT=3
tap "Alarm name"; type_text "Pills"
tap "Ring mode"; tap "Vibration only"; tap OK
tap Save; sleep 2

# ── the DND entry "Focus": on at 22:00 every day ──
adb shell cmd notification allow_dnd $PKG || true
adb shell input swipe 540 1900 540 500 400; sleep 1; tap "Add DND entry"; sleep 2
tap "Alarm name"; type_text "Focus"
shot 2054-dnd-editor; keep_ui dnd-editor
tap Save; sleep 2
dump; grep -q "Focus" walk-out/ui.xml && echo "DND entry saved" >> walk-out/summary.txt || echo "DND entry NOT saved" >> walk-out/summary.txt
adb shell input swipe 540 1200 540 1900 400; sleep 1
shot 2054-titled-alarms; keep_ui titled-alarms

# ── the DND entry fires at 22:00 of day +1 ──
adb shell settings get global zen_mode | sed 's/^/zen_mode before: /' | tee -a walk-out/summary.txt
adb shell input keyevent KEYCODE_HOME; sleep 2
at_time 1 21:59:40
sleep 40
adb shell settings get global zen_mode | sed 's/^/zen_mode after the DND-on entry (1 = priority): /' | tee -a walk-out/summary.txt
adb shell dumpsys notification > walk-out/notifications-dnd.txt 2>&1 || true
grep -E "mZenMode|clock_dnd" walk-out/notifications-dnd.txt | head -6 >> walk-out/summary.txt
adb logcat -d -s ClockDnd:I | tail -3 | tee -a walk-out/summary.txt
shot 2054-dnd-on
adb shell cmd statusbar expand-notifications; sleep 3
shot 2054-dnd-on-note; keep_ui dnd-note
adb shell cmd statusbar collapse; sleep 1

# ── the Hybrid ring of day +2 at 07:00, Do Not Disturb still on, the app in front ──
open_alarms
at_time 2 06:59:40
sleep 40
shot 2054-hybrid-before-60s; keep_ui hybrid-before
adb shell dumpsys audio > walk-out/audio-hybrid-before.txt 2>&1 || true
grep -E "usage=USAGE_ALARM|state:started|AudioPlaybackConfiguration" walk-out/audio-hybrid-before.txt | head -8 | sed 's/^/before 60 s: /' >> walk-out/summary.txt
adb logcat -d -s ClockRingReport:I > walk-out/ring-report-before.txt 2>&1 || true
tail -1 walk-out/ring-report-before.txt | tee -a walk-out/summary.txt
adb shell settings get global zen_mode | sed 's/^/zen_mode while it rings: /' | tee -a walk-out/summary.txt
sleep 55
shot 2054-hybrid-after-60s; keep_ui hybrid-after
adb shell dumpsys audio > walk-out/audio-hybrid-after.txt 2>&1 || true
grep -E "usage=USAGE_ALARM|state:started|AudioPlaybackConfiguration" walk-out/audio-hybrid-after.txt | head -8 | sed 's/^/after 60 s: /' >> walk-out/summary.txt
adb shell dumpsys vibrator_manager > walk-out/vibrator-after.txt 2>&1 || true
adb logcat -d -s ClockRingReport:I > walk-out/ring-report-after.txt 2>&1 || true
tail -1 walk-out/ring-report-after.txt | tee -a walk-out/summary.txt
adb shell input keyevent KEYCODE_VOLUME_DOWN; sleep 4
shot 2054-hybrid-stopped-by-volume-down
open_alarms
shot 2054-alarms-ring-report; keep_ui alarms-report
adb logcat -d -s ClockRingReport:I > walk-out/ring-report-all.txt 2>&1 || true
timeout 30 adb logcat -d -v threadtime "*:E" > walk-out/logcat-errors.txt || true
