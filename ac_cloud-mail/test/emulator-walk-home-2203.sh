#!/bin/bash
# #2203 Home is never blank (the walk had passed while Cloud Mail > Home drew only a back arrow and its title). Opens Home from the first row (#2499) and
# asserts the page holds the declared section tiles that are NOT on the bar (Mail, Alerts, Video), plus Webmail. The seeded test account has
# no reachable server, so this also proves Home needs no mail session. Args as the walk gives every flow: <apk> <outdir>. Needs $PKG.
set -u
OUT=${2:-walk-out-home}
UI="python3 -I ac_cloud-mail/test/mail-offline-ui.py"
mkdir -p "$OUT"
FAIL=0
fail() { echo "::error::$1"; echo "FAIL: $1" >> "$OUT/summary.txt"; FAIL=1; }

dump() {
  for t in 1 2 3 4 5 6; do
    adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml > "$OUT/$1.xml"; grep -q "<hierarchy" "$OUT/$1.xml" && break; sleep 3
  done
  $UI texts "$OUT/$1.xml" > "$OUT/$1.texts.txt" 2>/dev/null || true
}

adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true
adb shell am broadcast -n "$PKG/app.sterna.navwalk.NavWalkSeedReceiver" -a app.sterna.test.navwalk.SEED >/dev/null 2>&1
sleep 3
adb shell am force-stop "$PKG"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 15
dump start
if pt=$($UI tap "$OUT/start.xml" "Skip" exact); then adb shell input tap $pt; sleep 4; fi
dump bar
# #2203 design: Video left the bottom bar (Sender, Proj, Pipes, Home, Task, Contacts, Chat); it is reached from a Home tile only.
[ "$($UI count "$OUT/bar.xml" "Video" 2>/dev/null || echo 0)" -eq 0 ] || fail "Video is on the bottom bar: #2203 removed it (Home tile only)"
pt=$($UI tap "$OUT/bar.xml" "Home" exact) || { fail "no Home icon in the first row"; exit 1; }
adb shell input tap $pt
sleep 8
dump home
adb exec-out screencap -p > "$OUT/home.png" 2>/dev/null || true
# The tiles are a lazy list: the last ones (Video, Contacts) sit below the fold on a phone screen, so the page is scrolled and dumped again and
# a tile counts when either frame shows it.
sz=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${sz%x*}; H=${sz#*x}
# #2499 the generated grid sits above the former content: a tile counts when any frame on the way down shows it
for k in 1 2 3 4 5 6; do adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 400; sleep 2; dump "home-$k"; done
for want in "Mail" "Alerts" "Video" "Webmail"; do
  seen=0; for f in "$OUT"/home.xml "$OUT"/home-*.xml; do seen=$((seen + $($UI count "$f" "$want" 2>/dev/null || echo 0))); done
  [ "$seen" -ge 1 ] || fail "Home does not show the section tile '$want' (an exact text of its own)"
done
n=$(wc -l < "$OUT/home.texts.txt")
[ "$n" -ge 8 ] || fail "Home is nearly blank ($n texts on screen)"
if grep -q "Home / Home" "$OUT/home.texts.txt"; then fail "the title path doubles Home"; fi
[ "$FAIL" = 0 ] && echo "Home shows its declared sections ($n texts)"
exit $FAIL
