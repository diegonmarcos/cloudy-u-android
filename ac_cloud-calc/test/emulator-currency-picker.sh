#!/bin/bash
# Emulator walk (#1988): Calc > Finance > Exchange > the "Choose a currency" picker, OFFLINE (Cloud-Lib-Calc not installed: the rate feed is empty).
# The picker must still list the whole ISO 4217 set (a currency with no rate carries a "no rate" mark) and its search must match the country
# ("sri" -> LKR, "brazil" -> BRL) and the currency name ("yen" -> JPY). Shots: picker-00-all, picker-01-sri, picker-02-brazil, picker-03-yen.
# Usage: emulator-currency-picker.sh <calc.apk> <outdir>
set -u
APK=${1:?calc apk}; OUT=${2:-out}; LIB=${3:-}
PKG=com.diegonmarcos.cloudcalc
mkdir -p "$OUT/shots"
fail() { echo "::error title=Calc Exchange::$*"; adb exec-out screencap -p > "$OUT/shots/fail.png" 2>/dev/null; adb logcat -d -v threadtime > "$OUT/logcat.txt" 2>/dev/null; exit 1; }
dump() { local i; for i in 1 2 3; do adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/ui.xml > "$OUT/ui.xml" 2>/dev/null; grep -q '<node' "$OUT/ui.xml" && break; sleep 2; done; cat "$OUT/ui.xml"; }
shot() { adb exec-out screencap -p > "$OUT/shots/$1.png"; dump > "$OUT/ui-$1.xml"; }
box() { dump | python3 -I -c '
import re,sys
x=sys.stdin.read(); pat=re.compile(sys.argv[1],re.I)
for m in re.finditer(r"<node [^>]*>",x):
    n=m.group(0); t=re.search(r"\btext=\"([^\"]*)\"",n); d=re.search(r"content-desc=\"([^\"]*)\"",n); b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n)
    if b and ((t and pat.search(t.group(1))) or (d and pat.search(d.group(1)))): print(*b.groups()); break
else: sys.exit(1)' "$1"; }
tap() { box "$1" | { read -r a b c d && adb shell input tap $(( (a + c) / 2 )) $(( (b + d) / 2 )); }; }
texts() { grep -oE '(text|content-desc)="[^"]+"' "$OUT/ui.xml" | sed 's/^[a-z-]*="//;s/"$//' | sort -u | tr '\n' ';'; }
has() { grep -qiE "(text|content-desc)=\"$1\"" "$OUT/ui.xml"; }
swipe() { local W H; read -r W H < <(adb shell wm size | tr -d '\r' | tail -1 | sed 's/.*: //; s/x/ /')
  adb shell input swipe $((W / 2)) $((H * $1 / 100)) $((W / 2)) $((H * $2 / 100)) 400; }

adb shell cmd uimode night yes; adb shell wm size 1080x2400; adb shell wm density 420
adb install -r -g "$APK" || fail "install failed"
adb uninstall com.diegonmarcos.cloudlib.calc >/dev/null 2>&1 || true
act=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" | tr -d '\r' | tail -1)
adb shell am force-stop "$PKG"; sleep 2
for i in 1 2 3; do
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  timeout 120 adb shell am start -W -n "$act" >/dev/null; sleep 8
  dump | grep -q "package=\"$PKG\"" && break
done
dump | grep -q "package=\"$PKG\"" || fail "Calc never came to the front"
tap '^Exchange$' || fail "no Exchange page pill in Calc: $(texts)"
sleep 8; dump >/dev/null
tap '^INR$' || fail "no INR chip on the Exchange page: $(texts)"
sleep 3; dump >/dev/null
has 'Choose a currency' || fail "the picker did not open: $(texts)"
shot picker-00-all
has 'no rate' || fail "no currency is marked 'no rate' with an empty feed: $(texts)"
search() {  # search <query> <shot>: the first EditText on screen is the picker's search field
  dump | python3 -I -c '
import re,sys
x=sys.stdin.read()
for m in re.finditer(r"<node [^>]*>",x):
    n=m.group(0)
    if "android.widget.EditText" in n:
        a,b,c,d=map(int,re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",n).groups()); print((a+c)//2,(b+d)//2); break
else: sys.exit(1)' | { read -r X Y && adb shell input tap "$X" "$Y"; } || fail "no search field: $(texts)"
  sleep 1
  adb shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 12); do adb shell input keyevent KEYCODE_DEL; done
  adb shell input text "$1"; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 2; dump | grep -q "Choose a currency" || fail "the picker closed when the keyboard was hidden: $(texts)"; shot "$2"
}
search sri picker-01-sri
has 'LKR' || fail "search 'sri' does not list LKR: $(texts)"
has 'BRL' && fail "search 'sri' still lists BRL: $(texts)"
search brazil picker-02-brazil
has 'BRL' || fail "search 'brazil' does not list BRL: $(texts)"
has 'LKR' && fail "search 'brazil' still lists LKR: $(texts)"
search yen picker-03-yen
has 'JPY' || fail "search 'yen' does not list JPY: $(texts)"
has 'BRL' && fail "search 'yen' still lists BRL: $(texts)"
adb logcat -d -v threadtime > "$OUT/logcat.txt" 2>/dev/null
echo "PICKER: sri -> LKR, brazil -> BRL, yen -> JPY with an empty rate feed"
