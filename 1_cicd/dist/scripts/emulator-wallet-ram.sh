# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/emulator-wallet-ram.sh ───
#!/usr/bin/env bash
# #2489 Cloud Wallet memory in use on an emulator: install the APK, open it, visit every bottom-nav item (scrolling its list), and
# read `dumpsys meminfo` TOTAL PSS after each one. The figure judged is the PEAK; the budget is build.json::tests.memory.max_pss_kb.
#   emulator-wallet-ram.sh <apk> <out-dir>
set -euo pipefail
APK="$1"; OUT="$2"; mkdir -p "$OUT"
PKG=com.diegonmarcos.cloudwallet
BUDGET=$(python3 -c 'import json;print(json.load(open("ac_cloud-wallet/build.json"))["tests"].get("memory",{}).get("max_pss_kb",0))')
adb install -g -r "$APK" >/dev/null
trap 'adb logcat -d > "$OUT/logcat.txt" 2>&1 || true' EXIT   # why a run is red: the app's own crash or error is in here
pss() { adb shell dumpsys meminfo "$PKG" | tee "$OUT/meminfo-$1.txt" | awk '/TOTAL PSS:/&&!f{print $3; f=1} /^ *TOTAL /&&!f{t=$2} END{if(!f)print t}'; }  # reads to the end: an early exit kills tee (141)
# tap the lowest node whose text or content-desc equals $1 (any case: the bottom bar, not a page's heading of the same name); 1 when none
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1 || return 1
  xy=$(python3 - "$OUT/ui.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
found = [list(map(int, re.findall(r"\d+", n.get("bounds")))) for n in ET.parse(sys.argv[1]).iter("node")
         if sys.argv[2].lower() in (n.get("text", "").lower(), n.get("content-desc", "").lower())]
if found:
    x1, y1, x2, y2 = max(found, key=lambda b: b[1])
    print((x1 + x2) // 2, (y1 + y2) // 2)
PY
)
  [ -n "$xy" ] && adb shell input tap $xy
}
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null
sleep 30
# what is resident, by mapping and by class (the profile the budget's figure is explained with). Taken AFTER the last reading: a heap
# dump walks every class and collects, which faults pages into the process and would count in every screen read after it
prof() {
  adb root >/dev/null 2>&1 || true; adb wait-for-device
  p=$(adb shell pidof "$PKG" | tr -d '\r')
  adb shell cat "/proc/$p/smaps" > "$OUT/smaps-$1.txt" || true
  adb shell am dumpheap "$p" /data/local/tmp/heap.hprof >/dev/null 2>&1 && sleep 5 && adb pull /data/local/tmp/heap.hprof "$OUT/heap-$1.hprof" >/dev/null || true
  python3 - "$OUT/smaps-$1.txt" <<'PY' | tee "$OUT/maps-$1.txt" || true
import re, sys, collections
pss, swap, name = collections.Counter(), collections.Counter(), ""
for line in open(sys.argv[1]):
    if re.match(r"[0-9a-f]+-[0-9a-f]+ ", line):
        parts = line.split(None, 5); name = parts[5].strip() if len(parts) > 5 else "[anonymous]"
    elif line.startswith("Pss:"): pss[name] += int(line.split()[1])
    elif line.startswith("SwapPss:"): swap[name] += int(line.split()[1])
print("kB pss+swap / pss / swap / mapping")
for n in sorted(set(pss) | set(swap), key=lambda n: -(pss[n] + swap[n]))[:45]:
    print(pss[n] + swap[n], pss[n], swap[n], n)
PY
}
peak=0; rows=""
note() { v=$(pss "$1"); adb exec-out screencap -p > "$OUT/$1.png"; rows="$rows $1=$v"; [ "$v" -gt "$peak" ] && peak=$v; echo "$1: TOTAL PSS ${v} kB"; }
note start
visited=0
for label in IDs Pay Home VCards Events; do
  if tap "$label"; then
    sleep 4
    for _ in 1 2 3 4; do adb shell input swipe 500 1500 500 500 200; sleep 1; done
    sleep 4; note "$label"; visited=$((visited + 1))
  fi
done
prof end
[ "$visited" -ge 4 ] || { echo "::error::only $visited bottom-nav items found on screen"; exit 1; }
# a changed font size recreates the activity (as a theme change or a rotation does): the bar must be drawn again. After the readings,
# so no screen's figure counts it
adb shell settings put system font_scale 1.15
sleep 10
tap IDs && again=1 || again=0
sleep 4; adb exec-out screencap -p > "$OUT/recreated.png"
adb shell settings put system font_scale 1.0
[ "$again" = 1 ] || { echo "::error::no bottom bar after the activity was recreated"; exit 1; }
apk_bytes=$(stat -c %s "$APK")
{
  echo "### Cloud Wallet memory (emulator)"
  echo "peak TOTAL PSS: ${peak} kB (budget ${BUDGET} kB, 0 = measure only)"
  echo "per screen (kB):${rows}"
  echo "APK size: ${apk_bytes} bytes"
} | tee "$OUT/ram.md"
echo "::notice::wallet peak_pss_kb=${peak} apk_bytes=${apk_bytes}${rows}"
if [ "$BUDGET" -gt 0 ] && [ "$peak" -gt "$BUDGET" ]; then echo "::error::peak PSS ${peak} kB is over the budget ${BUDGET} kB"; exit 1; fi
