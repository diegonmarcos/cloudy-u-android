#!/bin/bash
# #1837 offline proof (workflow test-mail-core-offline-emulator.yml): the test variant is pointed at a fake JMAP server on the runner
# (test/fake-jmap-server.py, reached at 10.0.2.2), syncs it ONLINE through the Rust mail core, then the network is cut (the server is
# killed by pid and the emulator goes to airplane mode), the app is relaunched, and the Inbox, a second folder and an opened message
# are screenshotted and asserted through uiautomator dumps: the seeded subjects show and the reader shows "España" (the Latin-1 message).
# Needs $PKG and a running emulator. Evidence in $OUT (the workflow uploads it). Exit 1 when any assertion failed, after ALL evidence is taken.
set -u
OUT=${OUT:-walk-out-core}
PORT=8099
UI="python3 -I ac_cloud-mail/test/mail-offline-ui.py"
FAIL=0
mkdir -p "$OUT"
fail() { echo "::error::$1"; echo "FAIL: $1" >> "$OUT/summary.txt"; FAIL=1; }
note() { echo "$1" | tee -a "$OUT/summary.txt"; }

FAKE_JMAP_HELD=1 python3 -I ac_cloud-mail/test/fake-jmap-server.py --port $PORT > "$OUT/fake-jmap.log" 2>&1 &
SRV=$!
sleep 2
curl -s -m 5 "http://127.0.0.1:$PORT/__stats" > "$OUT/stats-00-start.json" || { fail "the fake JMAP server did not start"; exit 1; }

adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true
sleep 45 # let the launcher settle after boot
adb install -r -g app-under-test.apk || { echo "::error::adb install failed"; exit 2; }
# #2064 the full walk: Cloud Tasks installed beside Mail when the workflow fetched it (TASKS_APK), else the fallback is walked.
TASKS_PKG=com.diegonmarcos.cloudagenda
TASKS=0
if [ -n "${TASKS_APK:-}" ] && [ -f "$TASKS_APK" ]; then
  adb install -r -g "$TASKS_APK" || { echo "::error::Cloud Tasks install failed"; exit 2; }
  TASKS=1
fi
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb logcat -c
adb logcat -v threadtime "*:W" MailCore:I MailSync:I NavWalkSeed:I MailOpen:I MailPrefetch:I > "$OUT/logcat-online.txt" 2>&1 &
LP=$!

# the app's own database, copied out through run-as (a debug build), printed by mail-offline-db.py: the cached rows and the memberships
dbdump() { # $1 = name
  mkdir -p "$OUT/db-$1"
  for f in sterna.db sterna.db-wal sterna.db-shm; do adb exec-out run-as "$PKG" cat "databases/$f" > "$OUT/db-$1/$f" 2>/dev/null || true; done
  python3 -I ac_cloud-mail/test/mail-offline-db.py "$OUT/db-$1" > "$OUT/db-$1.txt" 2>&1 || true
}
shot() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1; adb exec-out screencap -p > "$OUT/$1.png"; }
dump() {
  for round in 1 2 3; do
    for t in 1 2 3 4 5 6; do
      adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
      adb exec-out cat /sdcard/ui.xml > "$OUT/$1.xml"; grep -q "<hierarchy" "$OUT/$1.xml" && break; sleep 3
    done
    $UI texts "$OUT/$1.xml" > "$OUT/$1.texts.txt" 2>/dev/null || true
    # a system ANR dialog (the emulator's launcher is slow) hides the app from uiautomator: press Wait and dump again
    if grep -q "isn't responding" "$OUT/$1.texts.txt"; then
      pt=$($UI tap "$OUT/$1.xml" "Wait" exact) && adb shell input tap $pt; sleep 2
    else
      break
    fi
  done
}
# tap the first node starting with $1 ("exact" as $2: equal to it) in a fresh dump
tapt() { dump scan; pt=$($UI tap "$OUT/scan.xml" "$1" "${2:-}") || return 1; adb shell input tap $pt; }
skip_welcome() { if tapt "Skip" exact; then sleep 4; fi; }
# The folders are a vertical rail with three-letter labels (Inb, Dra, Sen, Tra, Spa, Arc, Rec), not a drawer.
go_folder() { # $1 = the folder's name; $2 = seconds to let it load
  case "$1" in Inbox) lbl=Inb;; Archive) lbl=Arc;; Receipts) lbl=Rec;; *) lbl="$1";; esac
  tapt "$lbl" exact || { fail "no $1 ($lbl) entry in the folder rail"; return 1; }
  sleep "${2:-8}"
}

adb shell am broadcast -n "$PKG/app.sterna.navwalk.NavWalkSeedReceiver" -a app.sterna.test.navwalk.SEED --es jmap "http://10.0.2.2:$PORT"
sleep 3
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1
sleep 15
skip_welcome
# ---- online: the sync through the Rust core fills the list --------------------------------------------------------------------
synced=0
for i in $(seq 1 24); do
  dump 01-online-inbox
  if $UI has "$OUT/01-online-inbox.xml" "Weekly Digest 42" >/dev/null 2>&1; then synced=1; break; fi
  skip_welcome; sleep 5
done
shot 01-online-inbox
[ "$synced" = 1 ] || fail "the online sync never showed the seeded Inbox (see 01-online-inbox)"
sleep 20 # the core's body prefetch and the worker's pass over every folder
go_folder "Archive" 10; shot 02-online-archive; dump 02-online-archive
go_folder "Receipts" 10; shot 03-online-receipts; dump 03-online-receipts
$UI has "$OUT/03-online-receipts.xml" "Label only: Warranty card" "Receipt 1001 from Shop" \
  || fail "the online Receipts label must list its own message AND the Inbox message that is also in the label"
go_folder "Inbox" 5; shot 04-online-inbox-again
dbdump online
curl -s -m 5 "http://127.0.0.1:$PORT/__stats" > "$OUT/stats-01-online.json"
note "fake JMAP server after the online sync: $(cat "$OUT/stats-01-online.json")"
python3 -I - "$OUT/stats-01-online.json" <<'PY' || fail "the app did not sync against the fake server (no API calls or no raw message downloads)"
import json, sys
s = json.load(open(sys.argv[1]))
sys.exit(0 if s["api"] > 0 and s["download"] > 0 else 1)
PY
# #2064 step 6 on the device: the core's first pass is breadth-first (the newest headers of every folder before any walk,
# each one query + get round trip), later passes are one-round-trip deltas (the updated ids read by reference with only
# their two mutable properties), and each pass is sized by the scheduler from the link (the plan is logged).
grep -h "MailCore" "$OUT/logcat-online.txt" | grep -E "sync .*mode=|pass plan" | head -20 > "$OUT/step6-passes.txt" || true
note "#2064 step 6 core passes: $(tr '\n' '|' < "$OUT/step6-passes.txt" | cut -c1-600)"
grep -Eq "MailCore.*sync .*mode=initial.* heads=[1-9]" "$OUT/logcat-online.txt" \
  || fail "#2064 step 6: the core's first pass did not fill the newest headers first (no 'mode=initial ... heads=N' line)"
grep -q "MailCore.*pass plan .*CorePassPlan(mode=" "$OUT/logcat-online.txt" \
  || fail "#2064 step 6: no core pass ran with a scheduler plan"
python3 -I - "$OUT/stats-01-online.json" <<'PY' || fail "#2064 step 6: the fake server saw no one-round-trip head fill or delta from the core"
import json, sys
s = json.load(open(sys.argv[1]))
print("head_one_trip=%s delta_one_trip=%s" % (s.get("head_one_trip", 0), s.get("delta_one_trip", 0)))
sys.exit(0 if s.get("head_one_trip", 0) > 0 and s.get("delta_one_trip", 0) > 0 else 1)
PY

# ---- cut the network, relaunch --------------------------------------------------------------------------------------------------
kill "$SRV" 2>/dev/null; wait "$SRV" 2>/dev/null
if curl -s -m 3 "http://127.0.0.1:$PORT/__stats" >/dev/null 2>&1; then fail "the fake server is still answering"; fi
adb shell cmd connectivity airplane-mode enable || true
adb shell svc wifi disable || true
adb shell svc data disable || true
sleep 6
note "network cut: the fake JMAP server is killed (connection refused) and the emulator is in airplane mode"
kill "$LP" 2>/dev/null
adb logcat -c
adb logcat -v threadtime "*:W" MailCore:I MailSync:I MailOpen:I > "$OUT/logcat-offline.txt" 2>&1 &
LP=$!
adb shell am force-stop "$PKG"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1
sleep 14
skip_welcome
dump 05-offline-inbox; shot 05-offline-inbox
$UI has "$OUT/05-offline-inbox.xml" "España: reunión de equipo" "Weekly Digest 42 - Newsletter" "Receipt 1001 from Shop" "Plain hello 1" \
  || fail "the offline Inbox does not show every seeded subject"
go_folder "Archive" 6; dump 06-offline-archive; shot 06-offline-archive
$UI has "$OUT/06-offline-archive.xml" "Archived: Tax documents 2025" || fail "the offline Archive does not show its seeded message"
dbdump offline-before-receipts
go_folder "Receipts" 6; dump 07-offline-receipts; shot 07-offline-receipts
sleep 20; dump 07b-offline-receipts-later; shot 07b-offline-receipts-later; dbdump offline-after-receipts
# #1837 membership table: the label lists its own message AND the one that is also in the Inbox (filed under the Inbox)
$UI has "$OUT/07-offline-receipts.xml" "Label only: Warranty card" "Receipt 1001 from Shop" \
  || fail "the offline Receipts label must list its own message AND the Inbox message that is also in the label"
# #1837: offline, the list ends quietly (no "Couldn't load more" / Retry footer), and the top bar's path names the open folder
# the list is two rows long, so its footer (if any) is on screen in 07 and 07b
for d in 07-offline-receipts 07b-offline-receipts-later; do
  $UI lacks "$OUT/$d.xml" "load more" || fail "offline Receipts ($d) shows the load-more error footer"
  # #2064: the offline cache banner (design B.7.2: reason, last sync, Retry) carries ONE Retry of its own; any other Retry on
  # this two-row list is a footer's, so the Retry count may not exceed the banners shown.
  banners=$($UI count "$OUT/$d.xml" "You're offline"); retries=$($UI count "$OUT/$d.xml" "Retry")
  [ "${retries:-9}" -le "${banners:-0}" ] || fail "offline Receipts ($d) shows a Retry beyond the offline banner's own ($retries Retry, $banners banner)"
done
$UI has "$OUT/07-offline-receipts.xml" "Receipts" || fail "the top bar's breadcrumb does not name the open Receipts label (07)"
go_folder "Inbox" 5
if tapt "España: reunión"; then
  sleep 6
  dump 08-offline-reader-espana; shot 08-offline-reader-espana
  $UI has "$OUT/08-offline-reader-espana.xml" "España" || fail "the offline reader does not show España"
  if grep -q $'\xef\xbf\xbd' "$OUT/08-offline-reader-espana.texts.txt"; then fail "the Latin-1 message shows a replacement character"; fi
  $UI has "$OUT/08-offline-reader-espana.xml" "Bienvenidos a España" >/dev/null 2>&1 \
    && note "the reader body text itself is in the dump: Bienvenidos a España" \
    || echo "::warning::the body paragraph is not in the dump (a WebView body may not be exposed); the screenshot 08 shows it"
  # #2064 the reader menu with the network off: Add to a Task / Add to Event are there (local hand-offs). Cloud Tasks is
  # not installed on this emulator, so Add to a Task falls back to the Assign dialog: the app stays up, no network.
  if tapt "More" exact; then
    sleep 2; found=0
    for i in 1 2 3 4 5; do
      dump 10-offline-reader-menu
      if $UI has "$OUT/10-offline-reader-menu.xml" "Add to a Task" "Add to Event" >/dev/null 2>&1; then found=1; break; fi
      adb shell input swipe 800 1500 800 700 300; sleep 1
    done
    shot 10-offline-reader-menu
    if [ "$found" = 1 ] && [ "$TASKS" = 1 ]; then
      note "#2064 the reader menu offers Add to a Task and Add to Event offline (Cloud Tasks installed)"
      # Add to a Task: Cloud Tasks comes to the front with its New task sheet prefilled with the subject; nothing saved yet.
      tapt "Add to a Task" exact; sleep 4
      dump 11-offline-add-to-task; shot 11-offline-add-to-task
      adb shell dumpsys activity activities 2>/dev/null | grep -m1 "mResumedActivity\|topResumedActivity" | grep -q "$TASKS_PKG" \
        || fail "#2064 Add to a Task did not open Cloud Tasks"
      $UI has "$OUT/11-offline-add-to-task.xml" "España" || fail "#2064 Cloud Tasks' New task sheet is not prefilled with the subject"
      adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
      adb shell am start -W -n "$PKG/$(adb shell cmd package resolve-activity --brief "$PKG" | tail -1 | cut -d/ -f2)" >/dev/null 2>&1 || true
      sleep 3
      # Add to Event: the reader is still there (or reopened); the menu again, then Cloud Tasks' event sheet with the title.
      if tapt "More" exact; then
        sleep 2
        for i in 1 2 3 4 5; do
          dump 12-offline-reader-menu-again
          $UI has "$OUT/12-offline-reader-menu-again.xml" "Add to Event" >/dev/null 2>&1 && break
          adb shell input swipe 800 1500 800 700 300; sleep 1
        done
        tapt "Add to Event" exact; sleep 4
        dump 13-offline-add-to-event; shot 13-offline-add-to-event
        adb shell dumpsys activity activities 2>/dev/null | grep -m1 "mResumedActivity\|topResumedActivity" | grep -q "$TASKS_PKG" \
          || fail "#2064 Add to Event did not open Cloud Tasks"
        $UI has "$OUT/13-offline-add-to-event.xml" "España" || fail "#2064 Cloud Tasks' event sheet is not prefilled with the subject"
        adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
      else
        note "#2064 the reader was not in front after Cloud Tasks; Add to Event not walked this run (see 12)"
      fi
    elif [ "$found" = 1 ]; then
      note "#2064 the reader menu offers Add to a Task and Add to Event offline"
      tapt "Add to a Task" exact; sleep 3
      dump 11-offline-add-to-task; shot 11-offline-add-to-task
      adb shell dumpsys activity activities 2>/dev/null | grep -m1 "mResumedActivity\|topResumedActivity" | grep -q "$PKG" \
        || fail "#2064 after Add to a Task (Cloud Tasks absent) the app is no longer in front"
      adb shell input keyevent KEYCODE_BACK; sleep 1
    else
      fail "#2064 the reader menu does not offer Add to a Task / Add to Event (see 10-offline-reader-menu)"
      adb shell input keyevent KEYCODE_BACK; sleep 1
    fi
  else
    fail "#2064 no More button on the offline reader"
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
else
  fail "the España message is not on screen to open offline"
fi
# #2064 step 8: a message whose header is on the phone and whose body never came (the server held it): offline, the reader
# shows its header and "Not downloaded yet" with a Retry and queues the body, never the error page.
if go_folder "Spa" 6; then
  dump 14-offline-spam; shot 14-offline-spam
  if tapt "Spam: body held"; then
    sleep 6; dump 15-offline-not-downloaded; shot 15-offline-not-downloaded
    $UI has "$OUT/15-offline-not-downloaded.xml" "Not downloaded yet" "Retry" \
      || fail "#2064 step 8: a message with no stored body does not show 'Not downloaded yet' with a Retry offline (see 15)"
    $UI lacks "$OUT/15-offline-not-downloaded.xml" "Could not load message" \
      || fail "#2064 step 8: the not-downloaded message shows the error page"
    adb shell input keyevent KEYCODE_BACK; sleep 2
  else
    fail "#2064 step 8: the held Spam message is not listed offline (see 14)"
  fi
  go_folder "Inbox" 5
fi
if tapt "Weekly Digest 42"; then
  sleep 6; dump 09-offline-reader-newsletter; shot 09-offline-reader-newsletter
  adb shell input keyevent KEYCODE_BACK; sleep 2
else
  fail "the newsletter is not on screen to open offline"
fi
# #2064 folder ops local first: offline, a new folder is on the phone at once (a queued Mailbox/set create).
FOLDER=Trips2064
created_offline=0
if tapt "Menu" exact; then sleep 2; fi
for i in 1 2 3 4 5; do
  dump 16-offline-drawer
  $UI has "$OUT/16-offline-drawer.xml" "New folder" >/dev/null 2>&1 && break
  adb shell input swipe 300 1500 300 600 300; sleep 1
done
if tapt "New folder" exact; then
  sleep 2; adb shell input text "$FOLDER"; sleep 1
  tapt "Create" exact || adb shell input keyevent KEYCODE_ENTER
  sleep 3; shot 17-offline-folder-created
  if tapt "Menu" exact; then sleep 2; fi
  for i in 1 2 3 4 5; do
    dump 17-offline-folder-created
    if $UI has "$OUT/17-offline-folder-created.xml" "$FOLDER" >/dev/null 2>&1; then created_offline=1; break; fi
    adb shell input swipe 300 1500 300 600 300; sleep 1
  done
  [ "$created_offline" = 1 ] && note "#2064 a folder created offline is on the phone at once ($FOLDER)" \
    || fail "#2064 folder ops: the folder created offline is not listed on the phone (see 17)"
  adb shell input keyevent KEYCODE_BACK; sleep 1
else
  fail "#2064 folder ops: no New folder entry in the drawer offline (see 16)"
fi
timeout 60 adb logcat -d -v threadtime > "$OUT/logcat-offline-full.txt" || true
kill "$LP" 2>/dev/null
grep -h "MailCore" "$OUT/logcat-online.txt" "$OUT/logcat-offline.txt" | sort -u | head -60 > "$OUT/mailcore-log.txt" || true
grep -q "MailCore.*sync " "$OUT/logcat-online.txt" || fail "no Rust core sync line in the app's log: the core did not run (libmail_core.so missing?)"
if grep -q "core pass failed" "$OUT/logcat-online.txt"; then echo "::warning::a core pass failed in the online run (see mailcore-log.txt)"; fi
# #2064 step 1: the database open recorded what the platform kept (PRAGMA synchronous read back on the write connection)
grep -h "MailDbHealth" "$OUT/logcat-offline-full.txt" | sort -u | head -20 > "$OUT/db-health.txt" || true
grep -q "MailDbHealth.*open synchronous=2 journal_mode=wal" "$OUT/logcat-offline-full.txt" \
  || fail "#2064 the database did not open with synchronous=FULL (2) and WAL (see db-health.txt)"
grep -q "MailDbHealth.*quick_check result=ok" "$OUT/logcat-offline-full.txt" \
  || fail "#2064 no quick_check result=ok line after the open (see db-health.txt)"
# #2064 back online: the queued folder create replays (Mailbox/set with its creation id) against a fresh server.
if [ "$created_offline" = 1 ]; then
  FAKE_JMAP_HELD=1 python3 -I ac_cloud-mail/test/fake-jmap-server.py --port $PORT > "$OUT/fake-jmap-2.log" 2>&1 &
  SRV=$!
  sleep 2
  adb shell cmd connectivity airplane-mode disable || true
  adb shell svc wifi enable || true
  adb shell svc data enable || true
  replayed=0
  for i in $(seq 1 30); do
    curl -s -m 5 "http://127.0.0.1:$PORT/__stats" > "$OUT/stats-02-back-online.json" || true
    if grep -q "\"$FOLDER\"" "$OUT/stats-02-back-online.json" 2>/dev/null; then replayed=1; break; fi
    sleep 6
  done
  note "fake JMAP server back online: $(cat "$OUT/stats-02-back-online.json" 2>/dev/null)"
  [ "$replayed" = 1 ] && note "#2064 back online, the folder created offline reached the server (Mailbox/set create)" \
    || fail "#2064 folder ops: back online, the queued create never reached the server (see stats-02-back-online.json)"
  kill "$SRV" 2>/dev/null
fi
note "done: failures=$FAIL"
exit $FAIL
