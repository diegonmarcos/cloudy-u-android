#!/usr/bin/env bash
# #2039 item 5: an app on a METERED network, its declared background jobs forced to run, and not one byte moved.
# Usage: emulator-me-bgnet-metered-2039.sh APK OUT [PKG]
# Cloud Me declares lnktree-prefetch and lnktree-refresh never on metered (build.json::background_network.jobs). The walk:
#   1. install the shipped APK; Wi-Fi OFF so the only network is the emulator's cellular one (metered); the evidence records it
#   2. open the app once (it schedules its jobs; what the open page loads is the user's foreground, not a background job), HOME,
#      then the process is killed in the background (am kill: its scheduled jobs stay, unlike force-stop)
#   3. every JobScheduler job of the package is forced to run ONE AT A TIME (cmd jobscheduler run -f -n <namespace>: the
#      scheduler's constraint is bypassed on purpose, so the job itself must refuse); the app UID's bytes (dumpsys netstats after a
#      forced poll) are read before and after each, and the window's worker class is taken from WorkManager's own log line
#   4. negative control: the app opened in the foreground on the same network must show bytes > 0 on the same counter
#   5. PASS = a worker declared never on metered ([NEVER_CLASSES]) ran, moved 0 bytes and logged the BackgroundNet refusal
#      (skipped=bgnet); every other job stayed under [ALLOWED_MAX_BYTES] (allowed jobs stop at KB on metered: no APK, no fill);
#      and the control saw bytes (a counter that always reads 0 fails the run)
# walk-autoupdate-kept: its subject is the background jobs on a metered network, the self-update job among them (an allowed job stops at KB, never an APK)
set -u
APK="$1"; OUT="$2"; PKG="${3:-com.diegonmarcos.cloudme}"
# workers whose job is declared never on metered (build.json::background_network.jobs): 0 bytes and the gate's refusal
NEVER_CLASSES="${NEVER_CLASSES:-LnktreePrefetchWorker}"
# a job declared allowed on metered (libs:updater self-update: the manifest only, the APK waits for Wi-Fi) may move KB, never an APK
ALLOWED_MAX_BYTES="${ALLOWED_MAX_BYTES:-262144}"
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

adb shell touch /data/local/tmp/cloud-updater-on-emulator   # #2237 the self-update job is under test here: not held
# 2. open once, HOME, kill in the background (jobs stay scheduled)
adb logcat -c
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 25
adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell am kill "$PKG"; sleep 5
adb shell dumpsys jobscheduler > "$OUT/jobs.txt" 2>&1
# API 34: "JOB <namespace>:u0a192/<id>: <hash> @<namespace>@<pkg>/<service>" (WorkManager uses the androidx.work.systemjobscheduler namespace)
JOBS=$(sed -n "s#^ *JOB \([^ :]*\):u[0-9]*a[0-9]*/\([0-9][0-9]*\): [0-9a-f]* @[^@]*@$PKG/.*#\1|\2#p; s#^ *JOB \#u[0-9]*a[0-9]*/\([0-9][0-9]*\): [0-9a-f]* $PKG/.*#|\1#p" "$OUT/jobs.txt" | sort -u)
say "scheduled jobs of $PKG (namespace|id): $(echo $JOBS)"
[ -n "$JOBS" ] || bad "the app scheduled no background job: nothing to test"

# 3. one job at a time: bytes before, the job forced, bytes after; the window's worker class from WorkManager's own log line
NEVER_RAN=0
for nj in $JOBS; do
  ns="${nj%%|*}"; id="${nj#*|}"
  b0=$(uid_bytes "before-$id")
  adb logcat -c
  if [ -n "$ns" ]; then adb shell cmd jobscheduler run -f -n "$ns" "$PKG" "$id" >> "$OUT/run.txt" 2>&1; else adb shell cmd jobscheduler run -f "$PKG" "$id" >> "$OUT/run.txt" 2>&1; fi
  sleep 40
  b1=$(uid_bytes "after-$id")
  adb logcat -d > "$OUT/logcat-$id.txt" 2>&1
  classes=$(grep "WM-WorkerWrapper" "$OUT/logcat-$id.txt" | grep -o "class=[A-Za-z0-9_.\$]*" | sed 's/class=//' | sort -u | tr '\n' ' ')
  d=$((b1 - b0))
  say "job $id: workers [${classes}] moved $d bytes"
  for c in $classes; do
    case " $NEVER_CLASSES " in
      *" ${c##*.} "*)
        NEVER_RAN=$((NEVER_RAN + 1))
        [ "$d" -eq 0 ] || bad "${c##*.} (declared never on metered) moved $d bytes on a metered network"
        grep -q "skipped=bgnet" "$OUT/logcat-$id.txt" || bad "${c##*.} ran without the BackgroundNet gate's refusal (no skipped=bgnet line)"
        grep -q "AUTO_FETCH_RUN" "$OUT/logcat-$id.txt" && bad "${c##*.} ran its fetch pass on a metered network" ;;
      *) [ "$d" -le "$ALLOWED_MAX_BYTES" ] || bad "job $id [${classes}] moved $d bytes on a metered network (an allowed job stops at KB: limit $ALLOWED_MAX_BYTES)" ;;
    esac
  done
done
[ "$NEVER_RAN" -gt 0 ] || bad "no job declared never on metered ran (${NEVER_CLASSES}): nothing to test"
B1=$(uid_bytes after)

# 4. negative control: the same counter must SEE bytes when the app does move them (the foreground page over the same metered
#    network). A counter that reads 0 whatever happens would make step 3 green by default: then the run fails.
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 30
B2=$(uid_bytes control)
say "control: foreground open moved $((B2 - B1)) bytes"
[ "$((B2 - B1))" -gt 0 ] || bad "negative control: the counter saw 0 bytes for a foreground page load, so a 0 above proves nothing"

# 5. verdict
adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "$OUT/screen.png" >/dev/null 2>&1
if [ "$fails" -eq 0 ]; then say "PASS: $PKG's declared background jobs moved 0 bytes on a metered network"; exit 0; fi
say "RESULT: $fails failure(s)"; exit 1
