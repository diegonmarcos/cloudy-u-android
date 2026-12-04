# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/emulator-configs-tabs.sh ───
#!/usr/bin/env bash
# emulator-configs-tabs — #1443 screenshots on a booted emulator of one app's Configs screen: open Configs from the app's
# own entry (the first row's three dots; Cloud C3's top bar menu), then each shared tab (#1852: {own tabs} | General, Agents,
# Perms, Logcat, X-Ray App, About; the strip scrolls; the General shot is the compact data-dense page), taken from the APK a
# Ship run built. Exit 1 when a shared tab cannot be reached or the strip is not {own tabs} then the six shared tabs in that order.
# Usage: emulator-configs-tabs.sh APK PACKAGE NAME OUT_DIR
set -uo pipefail
APK="$1"; PKG="$2"; NAME="$3"; OUT="$4"; mkdir -p "$OUT"
T="timeout 120"; rc=0
$T adb wait-for-device
$T adb install -r -g "$APK" || { echo "FAIL install"; exit 1; }
$T adb shell settings put global window_animation_scale 0
$T adb shell svc power stayon true; $T adb shell input keyevent KEYCODE_WAKEUP; $T adb shell wm dismiss-keyguard
$T adb logcat -c || true

dump() { $T adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; $T adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; }
shot() { sleep "${2:-4}"; $T adb exec-out screencap -p > "$OUT/$NAME-$1.png"; dump "$NAME-$1"; echo "shot $NAME-$1"; }
# tap_node XML REGEX — tap the centre of the first node whose text, content-desc or resource-id matches REGEX
tap_node() {
    local p; p="$(python3 - "$1" "$2" <<'PY'
import re, sys
x = open(sys.argv[1], errors="ignore").read(); rx = re.compile(sys.argv[2], re.I)
for m in re.finditer(r'<node ([^>]*)>', x):
    a = m.group(1)
    g = lambda k: (re.search(k + r'="([^"]*)"', a) or [None, ""])[1]
    if any(rx.search(g(k)) for k in ("text", "content-desc", "resource-id")):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', a)
        if b:
            l, t, r, d = map(int, b.groups())
            if r > l and d > t: print((l + r) // 2, (t + d) // 2); break
PY
)"
    [ -n "$p" ] || return 1
    $T adb shell input tap $p; return 0
}

# a system dialog over the app (Cloud Account's wireless-debugging probe): Cancel it; a start gate: continue
dismiss() {
    for _ in 1 2 3; do
        dump cur
        # Cloud Drive's start gate (no terminal installed): continue with local files
        if grep -q 'Continue with local files' "$OUT/cur.xml"; then tap_node "$OUT/cur.xml" '^Continue with local files$'; sleep 6; continue; fi
        # Cloud Gallery's first-run welcome (Get Started): enter the app
        if grep -q 'text="Get Started"' "$OUT/cur.xml" && tap_node "$OUT/cur.xml" '^Get Started$'; then sleep 5; continue; fi
        # Android's "access all device logs" ask (the Logcat tab reads the log): Don't allow
        if grep -qiE 'access all device logs' "$OUT/cur.xml" && tap_node "$OUT/cur.xml" '^don.t allow$'; then sleep 2; continue; fi
        # Cloud Code's (Acode) update-check confirm: Cancel
        if grep -q 'Enable update' "$OUT/cur.xml" && tap_node "$OUT/cur.xml" '^cancel$'; then sleep 2; continue; fi
        # the fleet's own install-source ask (Skip), or Android's "not allowed to install unknown apps" (Cancel)
        if grep -q 'text="Install unknown apps"' "$OUT/cur.xml" && tap_node "$OUT/cur.xml" '^Skip$'; then sleep 3; continue; fi
        if grep -qiE 'allowed to install unknown apps' "$OUT/cur.xml"; then tap_node "$OUT/cur.xml" '^cancel$' || $T adb shell input keyevent KEYCODE_BACK; sleep 2; continue; fi
        if grep -qiE 'wireless debugging|Allow .* on this network' "$OUT/cur.xml"; then tap_node "$OUT/cur.xml" '^cancel$|^don.t allow$' || $T adb shell input keyevent KEYCODE_BACK; sleep 2; else break; fi
    done
}
# a first-run walk (Cloud Gallery: welcome, then "Step N of M" pages with Continue / Next / Finish): tap through to the app
onboard() {
    for _ in $(seq 1 14); do
        dump cur
        if grep -q 'package="com.android.permissioncontroller"\|package="com.google.android.permissioncontroller"' "$OUT/cur.xml"; then
            tap_node "$OUT/cur.xml" 'permission_allow_button|^allow$|while using' || $T adb shell input keyevent KEYCODE_BACK; sleep 2; continue
        fi
        if grep -qE 'text="Step [0-9]+ of [0-9]+"|text="Get Started"' "$OUT/cur.xml"; then
            tap_node "$OUT/cur.xml" '^(Get Started|Continue|Next|Finish|Done|Start|Skip( for now)?)$' || break; sleep 3
        else break; fi
    done
}
$T adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 20
dismiss
onboard
dismiss
# first start can show a start-up permission walk (a Settings page of another package): bring the app back on top
dump cur
if ! grep -q "package=\"$PKG\"" "$OUT/cur.xml"; then
    $T adb shell input keyevent KEYCODE_BACK; sleep 2
    $T adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
    dismiss
fi
shot start 2

dump cur
if tap_node "$OUT/cur.xml" 'configs'; then :; elif tap_node "$OUT/cur.xml" 'more options|settings'; then sleep 2; dump cur; tap_node "$OUT/cur.xml" '^configs$' || true; fi
dismiss
dump cur
if ! grep -qE 'text="(General|Agents|Cache &amp; Data|Perms|Logcat|X-Ray App|About)"' "$OUT/cur.xml"; then
    if tap_node "$OUT/cur.xml" 'configs'; then :; elif tap_node "$OUT/cur.xml" 'more options|settings'; then sleep 2; dump cur; tap_node "$OUT/cur.xml" '^configs$' || true; fi
    dismiss
fi
# a WebView / Cordova host has no native gear the uiautomator tree can see (Cloud Code): its Configs reach is the launcher shortcut
# (guard shortcut_reach). Start the shortcut's target, FleetConfigsActivity, as root (it is not exported) and assert its strip.
dump cur
if ! grep -qE 'content-desc="(Logcat|X-Ray App)"' "$OUT/cur.xml"; then
    $T adb root >/dev/null 2>&1; sleep 3; $T adb wait-for-device
    $T adb shell am start -n "$PKG/com.diegonmarcos.superapp.fleetconfigs.FleetConfigsActivity" --es fleet_configs_page general >/dev/null 2>&1
    sleep 5; dismiss
fi
shot configs-open 6
# #1852: every strip is {own tabs} | General, Agents, Perms, Logcat, X-Ray App, About. The strip scrolls, so the tail can sit
# off screen: walk it right to left with swipes on the strip row, collecting the labels in on-screen order.
strip_labels() { # XML -> "y label x" per tab of the Configs strip: the first row of tab nodes under the top bar
    python3 - "$1" <<'PY'
import html, re, sys
x = open(sys.argv[1], errors="ignore").read()
tabs = []
for m in re.finditer(r'<node ([^>]*)>', x):
    a = m.group(1)
    d = html.unescape((re.search(r'content-desc="([^"]*)"', a) or [None, ""])[1])   # "Cache &amp; Data" in the dump is the tab "Cache & Data"
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', a)
    if d and b:
        l, t, r, dn = map(int, b.groups())
        if r > l and dn > t: tabs.append((t, l, d, (t + dn) // 2))
tops = sorted({t for t, *_ in tabs})
if len(tops) < 2: sys.exit(0)
bar = tops[0]  # the top bar's icons (AI, Account, Configs)
row = next((t for t in tops if t > bar + 20), None)
if row is None: sys.exit(0)
for t, l, d, cy in sorted(tabs, key=lambda n: n[1]):
    if t == row and len(d) <= 24: print(cy, d, l, sep="\t")
PY
}
order=()
merge() { # append labels not seen yet, in on-screen order
    local y lab x seen o
    while IFS=$'\t' read -r y lab x; do
        [ -n "$lab" ] || continue; seen=0
        for o in "${order[@]}"; do [ "$o" = "$lab" ] && seen=1; done
        [ $seen = 1 ] || order+=("$lab"); ROW_Y="$y"
    done < <(strip_labels "$1")
}
ROW_Y=""
merge "$OUT/$NAME-configs-open.xml"
W="$($T adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f1)"; W="${W:-1080}"
# the strip opens scrolled to the selected tab (General), so the app's own tabs and the `|` can sit off screen to the left: go back to the
# strip's start first (a screenshot as evidence), then read it left to right
if [ -n "$ROW_Y" ]; then
    for i in 1 2 3 4 5 6; do $T adb shell input swipe $((W * 2 / 10)) "$ROW_Y" $((W * 8 / 10)) "$ROW_Y" 300; done
    shot strip-home 1; order=(); merge "$OUT/$NAME-strip-home.xml"
fi
for i in 1 2 3 4 5 6; do
    [ -n "$ROW_Y" ] || break
    $T adb shell input swipe $((W * 8 / 10)) "$ROW_Y" $((W * 2 / 10)) "$ROW_Y" 400; sleep 1; dump "strip-$i"; merge "$OUT/strip-$i.xml"
done
echo "strip order: ${order[*]}"
# tap every shared tab: from the strip's right end, swipe back left until the label is on screen
for tab in General Agents "Cache & Data" Perms Logcat "X-Ray App" About; do
    dismiss; found=0
    for i in 0 1 2 3 4 5 6; do
        dump cur
        hit="$(strip_labels "$OUT/cur.xml" | awk -F'\t' -v t="$tab" '$2==t {print $3+20, $1; exit}')"
        if [ -n "$hit" ]; then $T adb shell input tap $hit; found=1; break; fi
        [ -n "$ROW_Y" ] && $T adb shell input swipe $((W * 2 / 10)) "$ROW_Y" $((W * 8 / 10)) "$ROW_Y" 400; sleep 1
    done
    if [ $found = 1 ]; then shot "tab-$(printf '%s' "$tab" | tr -c 'A-Za-z0-9' '-')" 5; else echo "FAIL $NAME: no $tab tab on the Configs strip"; rc=1; fi
    # back to the strip's right end for the next one
    [ -n "$ROW_Y" ] && for i in 1 2 3; do $T adb shell input swipe $((W * 8 / 10)) "$ROW_Y" $((W * 2 / 10)) "$ROW_Y" 300; done
done
# the strip must end with the shared tabs in that order (an app with tabs of its own has them first, before the divider);
# #2031 Cache & Data is one of them in every app, right before Perms
python3 - "${order[@]}" <<'PY' || rc=1
import sys
o = sys.argv[1:]; tail = ["General", "Agents", "Cache & Data", "Perms", "Logcat", "X-Ray App", "About"]
pos = [o.index(t) if t in o else None for t in tail]
print("shared tab positions in the strip:", dict(zip(tail, pos)))
# Agents, Logcat and X-Ray App come from opt-in libs (an app may lack one); General, Cache & Data, Perms and About are always there
req = [pos[0], pos[2], pos[3], pos[6]]
present = [p for p in pos if p is not None]
ok = None not in req and present == sorted(present) and pos[6] == len(o) - 1 and pos[3] == pos[2] + 1
sys.exit(0 if ok else 1)
PY
[ $? -eq 0 ] || { echo "FAIL $NAME: the Configs strip is not {own tabs} | General, Agents, Cache & Data, Perms, Logcat, X-Ray App, About"; rc=1; }
$T adb logcat -d -t 30000 > "$OUT/$NAME-logcat.txt"; $T adb logcat -d -b crash > "$OUT/$NAME-logcat-crash.txt" 2>&1 || true
cat "$OUT/$NAME-logcat.txt" "$OUT/$NAME-logcat-crash.txt" | grep -E "FATAL EXCEPTION" -A12 | grep -B2 -A12 "$PKG" | head -40 > "$OUT/$NAME-crash.txt" || true
[ -s "$OUT/$NAME-crash.txt" ] && { echo "FAIL $NAME: crash in logcat"; rc=1; }
exit $rc
