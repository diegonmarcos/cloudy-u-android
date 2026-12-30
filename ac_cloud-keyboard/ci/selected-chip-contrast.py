#!/usr/bin/env python3
"""#2499 the selected chip of the second top row is readable: in the raw screen capture, the pixels inside its bounds hold a
foreground and a background at least 3:1 apart (WCAG, large text and icons).
  selected-chip-contrast.py <uiautomator dump.xml> <raw `screencap` file>"""
import re, struct, sys
import xml.etree.ElementTree as ET

raw = open(sys.argv[2], "rb").read()
w, h = struct.unpack_from("<II", raw)
head = len(raw) - w * h * 4   # 12 bytes, 16 from Android 9 on (colour space)


def lum(x, y):
    o = head + (y * w + x) * 4
    c = [v / 255 for v in raw[o:o + 3]]
    r, g, b = [v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in c]
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


# the strips sit in the top half; the bottom bar's selected tab is not this check's
boxes = [list(map(int, re.findall(r"\d+", n.get("bounds", "")))) for n in ET.parse(sys.argv[1]).getroot().iter("node") if n.get("selected") == "true"]
boxes = [b for b in boxes if len(b) == 4 and b[3] < h // 2]
if not boxes:
    sys.exit("no selected chip in the dump")
bad = 0
for x0, y0, x1, y1 in boxes:
    # the fifth and the ninety-fifth percentile of the chip's inside: one stray pixel proves nothing
    values = sorted(lum(x, y) for y in range(y0 + 4, y1 - 4) for x in range(x0 + 4, x1 - 4))
    low, high = values[len(values) // 100], values[-1 - len(values) // 100]
    ratio = (high + 0.05) / (low + 0.05)
    print(f"selected chip at {x0},{y0}-{x1},{y1}: contrast {ratio:.1f}:1")
    bad += ratio < 3
sys.exit(1 if bad else 0)
