#!/usr/bin/env bash
# emulator-me-vcard-2048 — #2048 the vCard pages inside the Cloud Me WebView on a booted emulator (google_apis image: adb root).
# Prof > Contact > VCard Professional is opened cold, then Lnktree's VCard Professional (same URL), Prof's again (the kept WebView),
# VCard Personal, then after a restart with the page cache filled (warm). Each state: a screenshot, the DOM of the page (does #vcard hold
# the card face), its resource timings and the DevTools Log (blocked or failed loads), and the app's page-cache entries of the vCard files.
# Usage: emulator-me-vcard-2048.sh ME_APK OUT_DIR EVAL_JS. Exit 1 when a state shows no card face. Writes OUT_DIR/verdict.txt.
set -uo pipefail
ME_APK="$1"; OUT="$2"; EVAL="$3"; mkdir -p "$OUT"
T="timeout 120"; ME=com.diegonmarcos.cloudme; rc=0; PORT=9222
HERE="$(cd "$(dirname "$0")" && pwd)"
fail() { echo "FAIL $*" | tee -a "$OUT/verdict.txt"; rc=1; }
ok() { echo "PASS $*" | tee -a "$OUT/verdict.txt"; }
$T adb wait-for-device; $T adb root >/dev/null 2>&1 || true; $T adb wait-for-device
$T adb uninstall "$ME" >/dev/null 2>&1 || true
$T adb install -r -g "$ME_APK" || { echo "install failed"; exit 1; }
. "$HERE/walk-no-autoupdate.sh"; no_autoupdate
$T adb shell settings put global window_animation_scale 0
$T adb shell locksettings set-disabled true; $T adb shell settings put system screen_off_timeout 1800000
$T adb shell cmd uimode night yes; $T adb shell wm size 1080x2400; $T adb shell wm density 420
$T adb shell touch /data/local/tmp/cloudme-webview-debug      # arms WebDebug1980 (debuggable build + marker)
wake() { $T adb shell svc power stayon true; $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard; }
launcher() { $T adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "$1" | tail -1 | tr -d '\r'; }
open_route() { wake; $T adb shell am start -W -n "$(launcher "$ME")" -f 0x14000000 --es shortcut_action "$1" >/dev/null; }
for op in GET_USAGE_STATS SYSTEM_ALERT_WINDOW MANAGE_EXTERNAL_STORAGE; do $T adb shell appops set "$ME" "$op" allow; done
shot() { $T adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
forward() { local sock; sock=$($T adb shell cat /proc/net/unix | tr -d '\r' | grep -o 'webview_devtools_remote_[0-9]*' | sort -u | tail -1)
    [ -n "$sock" ] || return 1; $T adb forward "tcp:$PORT" "localabstract:$sock" >/dev/null; }
CACHE="/data/data/$ME/cache/lnktree-cache"
state() {  # NAME ROUTE URL_REGEX
    local name="$1" route="$2" re="$3" res="" tries=0
    $T adb logcat -c; open_route "$route"; sleep 20; shot "me-2048-$name"
    while [ $tries -lt 6 ]; do forward && res=$(timeout 120 node "$EVAL" "$PORT" "$re" 2>>"$OUT/eval.err") && break; tries=$((tries+1)); sleep 6; done
    echo "$res" > "$OUT/$name.json"
    $T adb logcat -d > "$OUT/$name-logcat.txt"
    grep -E "CloudMeWeb|chromium|Console" "$OUT/$name-logcat.txt" | grep -iE "vcard|qrcodes|MAINFRAME|SUBRES|CACHE|console|Uncaught" | cut -c1-260 > "$OUT/$name-web.txt" || true
    if grep -q '"hasFace":true' <<<"$res"; then ok "$name: the card face is in #vcard"; else fail "$name: no card face in #vcard ($(head -c 400 <<<"$res"))"; fi
    { echo "== $name"; $T adb shell "for m in \$(find $CACHE -name '*.meta' -exec grep -l -E 'vcard|qrcodes' {} + 2>/dev/null); do echo \"-- \$m\"; cat \$m; b=\${m%.meta}.body; ls -l \$b; head -c 96 \$b | od -c | head -3; done"; } >> "$OUT/cache-entries.txt" 2>&1
}
open_route "page:configs/general"; sleep 12
state prof-cold     "page:prof/contact-vcard-professional" 'vcard-professional'
state lnktree       "page:lnktree/lt-vcard-professional"   'vcard-professional'
state prof-kept     "page:prof/contact-vcard-professional" 'vcard-professional'
state personal      "page:lnktree/lt-vcard-personal"       'vcard-personal'
# #2048 Pers > Connect: VCard Personal and QR Codes (moved from Lnktree), each drawn in the WebView (the card face; the QR thumbnail grid)
state pers-vcard    "page:pers/pers-vcard-personal"        'vcard-personal'
state pers-qrcode   "page:pers/pers-qrcode"                'qrcode'
# A stored known-missing mark (404 tombstone) of the card script, the state a fill leaves when the site answered 404 for it once (a deploy window):
# cache_ttl served the mark to the WebView for ttl_days (assets.permanent never asks again), so the script never ran and the page drew only its
# Back link. The app must not serve a mark for a page's script or stylesheet: the WebView's own network loads it and the card face is drawn.
tomb() {  # mark every stored copy of vcard-card.js as a 404 with no body
    $T adb shell am force-stop "$ME"; sleep 2
    $T adb shell "for m in \$(grep -l -E 'vcard-card[.]js' $CACHE/*/*.meta 2>/dev/null); do sed -i 's/^status=200/status=404/' \$m; : > \${m%.meta}.body; echo \$m; grep status \$m; done" | tee -a "$OUT/tombstones.txt"
    grep -q 'status=404' "$OUT/tombstones.txt" || fail "tombstone: no stored vcard-card.js copy to mark"
}
tomb
open_route "page:configs/general"; sleep 8
state prof-tomb     "page:prof/contact-vcard-professional" 'vcard-professional'
state lnktree-tomb  "page:lnktree/lt-vcard-professional"   'vcard-professional'
sleep 90   # the start-up cache job fills the copies (unmetered emulator network)
$T adb shell am force-stop "$ME"; sleep 3
open_route "page:configs/general"; sleep 10
state prof-warm     "page:prof/contact-vcard-professional" 'vcard-professional'
state lnktree-warm  "page:lnktree/lt-vcard-professional"   'vcard-professional'
$T adb shell "ls -laR $CACHE" > "$OUT/cache-tree.txt" 2>&1 || true
echo "rc=$rc" | tee -a "$OUT/verdict.txt"
exit $rc
