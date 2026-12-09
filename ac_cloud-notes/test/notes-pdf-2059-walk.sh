#!/bin/bash
# #2059 the PDF tools walk on the shared libs:pdf reader in Cloud Notes: open a PDF handed over with a temporary read grant (the share
# and Open-with path), read it (page, search), Edit, highlight a line of text, fill the form (text and checkbox), draw and place a
# signature, Save. The grant is read-only, so Save writes a copy to Downloads; the copy must carry the Highlight, the signature stamp
# and the filled value. A screenshot per step goes to walk-out/2059-*.png. Merge and split open the system pickers and are covered by
# the JVM suite (PdfPageToolsTest), not here. Needs PKG, adb, python3.
set -u
OUT=walk-out; mkdir -p "$OUT"
FIX=ac_cloud-notes/test/fixtures/pdf-2059.pdf
rc=0
fail() { echo "::error::$1"; rc=1; }
shot() { adb exec-out screencap -p > "$OUT/2059-$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb pull /sdcard/ui.xml "$OUT/ui-step.xml" >/dev/null; }
# node centre (or a bounds edge) of the first node whose text or content-desc equals $1: "x y" or "x1 y1 x2 y2" with $2=bounds
find() {
  dump
  python3 - "$OUT/ui-step.xml" "$1" "${2:-centre}" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).iter("node"):
    if sys.argv[2] in (n.get("text"), n.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
        print(f"{x1} {y1} {x2} {y2}" if sys.argv[3] == "bounds" else f"{(x1 + x2) // 2} {(y1 + y2) // 2}"); sys.exit(0)
sys.exit(1)
PY
}
# pixels of a colour family in a screenshot: the editor must SHOW what it saved (pdfium draws the annotations)
pixels() { # file kind(yellow|blue) minimum
  python3 - "$@" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert("RGB"); kind, need = sys.argv[2], int(sys.argv[3])
im = im.crop((0, im.size[1] // 4, im.size[0], im.size[1]))  # the page area: no status bar, no toolbars
test = (lambda r, g, b: r > 200 and g > 190 and b < 140) if kind == "yellow" else (lambda r, g, b: b > 120 and r < 70 and g < 110)
n = sum(1 for px in im.getdata() if test(*px))
print(kind, "pixels:", n); sys.exit(0 if n >= need else 1)
PY
}
tap() { local xy; xy=$(find "$1") || { fail "no '$1' on screen"; return 1; }; adb shell input tap $xy; sleep "${2:-2}"; }

adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard || true
adb shell settings put global hide_error_dialogs 1 || true
python3 -m pip install -q pillow
adb install -r app-under-test.apk || { echo "::error::adb install failed"; exit 2; }
adb push "$FIX" /sdcard/Download/pdf-2059.pdf
adb shell content call --uri content://media/ --method scan_file --arg /sdcard/Download/pdf-2059.pdf >/dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/pdf-2059.pdf >/dev/null
ID=""
for _ in $(seq 1 20); do
  ID=$(adb shell content query --uri content://media/external/file --projection _id:_display_name | tr -d '\r' | grep 'pdf-2059.pdf' | sed -n 's/.*_id=\([0-9]*\),.*/\1/p' | head -1)
  [ -n "$ID" ] && break; sleep 2
done
[ -n "$ID" ] || { echo "::error::the fixture is not in MediaStore"; exit 3; }
adb shell am start --grant-read-uri-permission -a android.intent.action.VIEW -t application/pdf -d "content://media/external/file/$ID" -n "$PKG/app.cloudnotes.pro.MainActivity"
sleep 10
# READ: Cloud Notes may first show its chooser row for PDFs; the reader is reached when the Edit toggle is on screen.
find "Edit" >/dev/null || { tap "Open in Cloud Notes" 6 || true; }
shot read
find "Edit" >/dev/null || fail "the reader did not open"
grep -q "pdf-2059.pdf" "$OUT/ui-step.xml" || fail "the reader title is not on screen"
tap "Search" 2 && { adb shell input text "ticket"; sleep 4; shot search; adb shell input keyevent KEYCODE_BACK; sleep 1; tap "Close search" 2 || true; }
tap "Outline" 2; shot outline; adb shell input keyevent KEYCODE_BACK; sleep 1

# EDIT
tap "Edit" 4; shot editmode
# HIGHLIGHT: the page image starts under the page's tool row; the 14 pt line (baseline 660 of 792) sits 121-135 pt below the top.
if tap "Highlight" 2; then
  read -r _ _ _ TOP <<<"$(find "Highlight" bounds)"
  W=$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x.*/\1/p' | tail -1)
  PH=$(( W * 792 / 612 )); Y1=$(( TOP + 8 + PH * 110 / 792 )); Y2=$(( TOP + 8 + PH * 145 / 792 ))
  adb shell input swipe $(( W * 60 / 612 )) $Y1 $(( W * 400 / 612 )) $Y2 900; sleep 5
  shot highlight
  pixels "$OUT/2059-highlight.png" yellow 800 || fail "the highlight is not shown on the page"
else fail "no Highlight tool"; fi
# FORM: the labelled text field, the checkbox, OK.
if tap "Fill form" 4; then
  shot form-open
  read -r FX1 _ FX2 FY2 <<<"$(find "Your name *" bounds)" && { adb shell input tap $(( (FX1 + FX2) / 2 )) $(( FY2 + 30 )); sleep 2; adb shell input text "Ada"; sleep 1; } || fail "the required field is not labelled 'Your name *'"
  tap "agree" 1 || true
  shot form-filled
  tap "OK" 4; shot form-applied
fi
# SIGN: draw on the pad (above Clear), OK, tap the page under the form.
if tap "Sign…" 3; then
  read -r CX1 CY1 _ _ <<<"$(find "Clear" bounds)"
  adb shell input swipe $(( CX1 + 40 )) $(( CY1 - 60 )) $(( CX1 + 500 )) $(( CY1 - 180 )) 600; sleep 1
  adb shell input swipe $(( CX1 + 120 )) $(( CY1 - 200 )) $(( CX1 + 300 )) $(( CY1 - 40 )) 600; sleep 1
  shot sign-pad
  tap "OK" 2
  read -r _ _ _ TOP2 <<<"$(find "Highlight" bounds)"
  adb shell input tap $(( W / 2 )) $(( TOP2 + PH * 2 / 3 )); sleep 5
  shot signed
  pixels "$OUT/2059-signed.png" blue 150 || fail "the signature is not shown on the page"
else fail "no Sign action"; fi
tap "Save" 6; shot saved
adb pull /sdcard/Download/pdf-2059-edited.pdf "$OUT/edited.pdf" >/dev/null 2>&1 || fail "no saved copy in Downloads"
if [ -f "$OUT/edited.pdf" ]; then
  python3 - "$OUT/edited.pdf" <<'PY' || rc=1
import re, sys, zlib
b = open(sys.argv[1], "rb").read()
text = b
for m in re.finditer(rb"stream\r?\n(.*?)\r?\nendstream", b, re.S):  # object streams are compressed: look inside them too
    try: text += zlib.decompress(m.group(1))
    except Exception: pass
checks = {"highlight": rb"/Highlight", "signature stamp": rb"/CloudSignature", "filled name": rb"\(Ada\)", "checkbox on": rb"/V\s*/Yes"}
bad = [k for k, p in checks.items() if not re.search(p, text)]
print("saved copy:", len(b), "bytes; missing:", bad)
sys.exit(1 if bad else 0)
PY
fi
timeout 60 adb logcat -d -v threadtime > "$OUT/logcat.txt" || true
exit $rc
