#!/usr/bin/env bash
# #2039 item 5: an app on a METERED network, its declared background jobs forced to run, and not one byte moved.
# Usage: emulator-me-bgnet-metered-2039.sh APK OUT [PKG]
# Cloud Me declares lnktree-prefetch and lnktree-refresh never on metered (build.json::background_network.jobs). The walk:
#   1. install the shipped APK; Wi-Fi OFF so the only network is the emulator's cellular one (metered); the evidence records it
#   2. open the app once (it schedules its jobs; what the open page loads is the user's foreground, not a background job), HOME,
#      then the process is killed in the background (am kill: its scheduled jobs stay, unlike force-stop)
#   3. the app's UID byte counters (dumpsys netstats after a forced poll) are read, every JobScheduler job of the package is
#      forced to run (cmd jobscheduler run -f: the scheduler's UNMETERED constraint is bypassed on purpose, so the job itself
#      must refuse), 60 s pass, the counters are read again
#   4. negative control: the app opened in the foreground on the same network must show bytes > 0 on the same counter
#   5. PASS = at least one declared job ran, the BackgroundNet gate logged its refusal (skipped=bgnet), the UID moved 0 bytes in
#      step 3, and the control saw bytes (so a counter that always reads 0 fails the run)
set -u
APK="$1"; OUT="$2"; PKG="${3:-com.diegonmarcos.cloudme}"
mkdir -p "$OUT"
V="$OUT/verdict.txt"; : > "$V"
say() { echo "$*" | tee -a "$V"; }
fails=0
bad() { say "FAIL: $*"; fails=$((fails + 1)); }

uid_bytes() {  # rx+tx of the app's UID across every network, after a forced poll
  adb shell dumpsys netstats --poll >/dev/null 2>&1
  adb shell dumpsys netstats detail 2>/dev/null > "$OUT/netstats-$1.txt"
  awk -v U="$UID_" '
    /ident=/ && /uid=/ { inb = ($0 ~ ("uid=" U "[ ,]")) && ($0 ~ /tag=0x0/) }
    inb && /rb=/ { for (i = 1; i <= NF; i++) { if ($i ~ /^rb=/) { v = $i; sub("rb=", "", v); s += v } if ($i ~ /^tb=/) { v = $i; sub("tb=", "", v); s += v } } }
    END { print s + 0 }' "$OUT/netstats-$1.txt"
}

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
adb shell pm list packages -U | tr -d '\r' | sort > "$OUT/packages-before.txt"
adb install -r -g "$APK" > "$OUT/install.txt" 2>&1 || { bad "install: $(tail -1 "$OUT/install.txt")"; exit 1; }
adb shell pm list packages -U | tr -d '\r' | sort > "$OUT/packages-after.txt"
# the package the APK installed (the release's applicationId may differ from the default): the one line the install added
NEW=$(comm -13 "$OUT/packages-before.txt" "$OUT/packages-after.txt" | sed -n 's/^package:\([^ ]*\) .*/\1/p' | head -1)
[ -n "$NEW" ] && PKG="$NEW"
UID_=$(grep "^package:$PKG uid:" "$OUT/packages-after.txt" | sed -n 's/.* uid:\([0-9][0-9]*\).*/\1/p' | head -1)
[ -n "$UID_" ] || { bad "no uid for $PKG (installed: $(comm -13 "$OUT/packages-before.txt" "$OUT/packages-after.txt" | tr '\n' ' '))"; exit 1; }
say "package $PKG uid $UID_"

# 1. metered: Wi-Fi off, cellular only
adb shell svc wifi disable; adb shell svc data enable; sleep 8
adb shell dumpsys connectivity > "$OUT/connectivity.txt" 2>&1
if grep -q "NOT_METERED" <(sed -n '/Active default network/,/^$/p' "$OUT/connectivity.txt") 2>/dev/null; then bad "the active network is not metered"; fi
adb shell dumpsys wifi | grep -m1 "Wi-Fi is" | tee -a "$V"

# 2. open once, HOME, kill in the background (jobs stay scheduled)
adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 25
adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell am kill "$PKG"; sleep 5
adb shell dumpsys jobscheduler > "$OUT/jobs.txt" 2>&1
JOBS=$(sed -n "s#.*JOB \#u[0-9]*a[0-9]*/\([0-9][0-9]*\): [0-9a-f]* $PKG/.*#\1#p" "$OUT/jobs.txt" | sort -u)
say "scheduled job ids of $PKG: $(echo $JOBS)"
[ -n "$JOBS" ] || bad "the app scheduled no background job: nothing to test"

# 3. bytes before, every job forced, bytes after
B0=$(uid_bytes before)
adb logcat -c
for j in $JOBS; do adb shell cmd jobscheduler run -f "$PKG" "$j" | tee -a "$V"; done
sleep 60
B1=$(uid_bytes after)
adb logcat -d > "$OUT/logcat.txt" 2>&1
grep -E "CloudMeWeb|BackgroundNet|WM-" "$OUT/logcat.txt" | grep -E "skipped=|CACHE_PROGRESS|AUTO_FETCH_RUN|Worker result" | head -40 | tee -a "$V" >/dev/null
say "uid bytes before $B0 after $B1 (delta $((B1 - B0)))"

# 4. negative control: the same counter must SEE bytes when the app does move them (the foreground page over the same metered
#    network). A counter that reads 0 whatever happens would make step 3 green by default: then the run fails.
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 30
B2=$(uid_bytes control)
say "control: foreground open moved $((B2 - B1)) bytes"
[ "$((B2 - B1))" -gt 0 ] || bad "negative control: the counter saw 0 bytes for a foreground page load, so a 0 above proves nothing"

# 5. verdict
grep -q "skipped=bgnet" "$OUT/logcat.txt" || bad "no declared job reached the BackgroundNet gate (no skipped=bgnet line)"
grep -q "AUTO_FETCH_RUN" "$OUT/logcat.txt" && bad "a job ran its fetch pass on a metered network"
[ "$((B1 - B0))" -eq 0 ] || bad "the declared jobs moved $((B1 - B0)) bytes on a metered network"
adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "$OUT/screen.png" >/dev/null 2>&1
if [ "$fails" -eq 0 ]; then say "PASS: $PKG's declared background jobs moved 0 bytes on a metered network"; exit 0; fi
say "RESULT: $fails failure(s)"; exit 1
