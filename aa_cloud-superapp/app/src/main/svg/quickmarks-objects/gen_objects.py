#!/usr/bin/env python3
"""Source of the Quickmarks group object icons (#2146). Original artwork, 96x96 canvas, front / three-quarter view,
simple volumes, layered fills with light and shadow shapes, no glyphs or letters. Run: python3 gen_objects.py
Writes <name>.svg here (the source kept for a later 3D model) and ../../res/drawable/ic_qm_obj_<name>.xml (what the app draws).
A fill is '#RRGGBB' / '#AARRGGBB' or ('g', top, bottom) for a vertical gradient over the layer's own box."""
import os, re, sys

def R(x, y, w, h, r=0):
    if not r: return f"M{x},{y}H{x+w}V{y+h}H{x}Z"
    return (f"M{x+r},{y}H{x+w-r}A{r},{r} 0 0 1 {x+w},{y+r}V{y+h-r}A{r},{r} 0 0 1 {x+w-r},{y+h}"
            f"H{x+r}A{r},{r} 0 0 1 {x},{y+h-r}V{y+r}A{r},{r} 0 0 1 {x+r},{y}Z")
def E(cx, cy, rx, ry=None):
    ry = rx if ry is None else ry
    return f"M{cx-rx},{cy}A{rx},{ry} 0 1 0 {cx+rx},{cy}A{rx},{ry} 0 1 0 {cx-rx},{cy}Z"
def P(*pts): return "M" + "L".join(f"{x},{y}" for x, y in pts) + "Z"
SH = lambda cx=48, cy=88, rx=30, ry=5: (E(cx, cy, rx, ry), "#2E000000")
G = lambda a, b: ("g", a, b)
W = "#55FFFFFF"   # soft highlight
D = "#33000000"   # soft shade

OBJ = {}
# Primary: compass (Nav, Camera, Canvas, Keyboard, Calc: the core navigation-and-capture tools)
OBJ["compass"] = [SH(48, 88, 28, 4),
    (E(48, 54, 36), "#7A4C0E"), (E(48, 47, 36), G("#F7D36B", "#B97E1A")), (E(48, 47, 31), "#8A5A12"),
    (E(48, 47, 29), G("#FFF8E1", "#E6D5A5")),
    (R(46, 21, 4, 7, 1), "#8A5A12"), (R(46, 66, 4, 7, 1), "#8A5A12"), (R(22, 45, 7, 4, 1), "#8A5A12"), (R(67, 45, 7, 4, 1), "#8A5A12"),
    (P((48, 22), (40, 47), (56, 47)), G("#F0554A", "#C42B22")), (P((48, 72), (40, 47), (56, 47)), G("#F4F6F8", "#BFC8D0")),
    (P((48, 22), (48, 47), (56, 47)), D), (E(48, 47, 4.5), G("#E2B04A", "#8A5A12")), (E(48, 47, 1.8), "#FFF1C2"),
    (R(42, 3, 12, 8, 3), G("#F7D36B", "#B97E1A")), (E(48, 7, 2.2), "#8A5A12"),
    ("M20,36A31,31 0 0 1 44,18A28,28 0 0 0 20,36Z", W)]
# Communication: mailbox (Mail, Chat, Messenger, Dialer, Contacts)
OBJ["mailbox"] = [SH(46, 90, 30, 4),
    (R(40, 62, 12, 28, 2), G("#B07A3E", "#7A4E22")), (R(40, 62, 4, 28, 1), W),
    ("M12,66V50A18,18 0 0 1 30,32H58A18,18 0 0 1 76,50V66Z", G("#4C98DB", "#2A66A8")),
    ("M58,32A18,18 0 0 1 76,50V66H62V50A18,18 0 0 0 58,32Z", D),
    (E(14, 49, 7, 17), "#1E4C7F"), (E(14, 49, 4, 13), "#10294A"),
    (R(18, 56, 52, 4, 2), "#33FFFFFF"), (R(26, 36, 30, 4, 2), W),
    (R(70, 14, 5, 30, 2), "#9AA3AD"), (P((75, 14), (92, 14), (92, 26), (75, 26)), G("#F0554A", "#C42B22")),
    (R(8, 66, 70, 5, 2), "#1E4C7F")]
# Data: filing cabinet (Drive, Browser, Gallery, Notes, Tasks, Vault, Wallet, Office)
OBJ["cabinet"] = [SH(52, 90, 34, 4),
    (P((22, 14), (32, 7), (84, 7), (74, 14)), G("#C9D6E3", "#9FB1C4")), (P((74, 14), (84, 7), (84, 80), (74, 87)), G("#6B8097", "#465A70")),
    (R(22, 14, 52, 73, 3), G("#9DB0C4", "#667C93"))] + sum([[
    (R(27, y, 42, 21, 3), G("#C4D3E2", "#8FA4BA")), (R(27, y + 17, 42, 4, 2), D), (R(38, y + 8, 20, 5, 2.5), G("#4A5868", "#2D3742")),
    (R(34, y + 2.5, 28, 3.5, 1.5), "#FFF4D6")] for y in (19, 42, 65)], []) + [(R(27, 19, 42, 2, 1), W)]
# Me: backpack (Lnktree, Me-Pers, Me-Prof, Me-Prj, Me-Buro: what one carries)
OBJ["backpack"] = [SH(48, 90, 30, 4),
    (R(34, 8, 28, 22, 10), "#6B3210"),
    (R(12, 54, 11, 26, 5), G("#D2631A", "#9C4410")), (R(73, 54, 11, 26, 5), G("#D2631A", "#9C4410")),
    (R(20, 20, 56, 68, 20), G("#F7973F", "#D2631A")), (R(66, 34, 10, 40, 5), D),
    ("M20,42V40A20,20 0 0 1 40,20H56A20,20 0 0 1 76,40V44Q48,58 20,44Z", G("#FFB066", "#E7772A")),
    ("M20,42Q48,56 76,42V46Q48,60 20,46Z", D),
    (R(28, 58, 40, 26, 9), G("#E8782A", "#BC5313")), (R(34, 64, 28, 3, 1.5), "#6B3210"), (R(44, 61, 8, 9, 2), G("#F4D06B", "#C8962C")),
    (R(41, 42, 14, 9, 2), G("#F4D06B", "#C8962C")), (R(44, 45, 8, 3, 1), "#8A5A12"), (R(24, 24, 14, 5, 2.5), W)]
# Services City: city bus (Money, Shopping, Health, Real Estate, Jobs, City Mobility, Transports, Hotels)
OBJ["bus"] = [SH(48, 90, 38, 4),
    (R(12, 14, 72, 66, 11), G("#FFD047", "#E79A12")), (R(12, 62, 72, 12, 3), D),
    (R(19, 21, 58, 30, 6), "#26425B"), (R(21, 23, 54, 26, 5), G("#D9F1FF", "#7DB8DD")),
    (R(47, 23, 2, 26), "#6A99B5"), (P((24, 49), (36, 23), (46, 23), (34, 49)), "#66FFFFFF"),
    (R(32, 15, 32, 6, 3), "#2B3440"), (R(37, 16.8, 22, 2.4, 1.2), "#FFB84D"),
    (R(18, 56, 60, 5, 2.5), "#8A5A00"),
    (E(24, 67, 6), "#5A3A00"), (E(24, 67, 4.2), G("#FFFBE0", "#FFE070")), (E(72, 67, 6), "#5A3A00"), (E(72, 67, 4.2), G("#FFFBE0", "#FFE070")),
    (R(37, 62, 22, 9, 2), "#2B3440"), (R(40, 64, 16, 1.6, 0.8), "#6B7785"), (R(40, 67, 16, 1.6, 0.8), "#6B7785"),
    (R(10, 73, 76, 8, 4), G("#9AA6B4", "#5F6B79")),
    (R(17, 78, 16, 11, 5), "#1F252D"), (R(63, 78, 16, 11, 5), "#1F252D"), (R(21, 80, 8, 7, 3), "#8A97A6"), (R(67, 80, 8, 7, 3), "#8A97A6"),
    (R(16, 18, 10, 3, 1.5), W)]
# Services Leisure: game controller (News, Events, Media Center, Social, Games)
OBJ["gamepad"] = [SH(48, 86, 38, 4),
    (R(15, 22, 18, 8, 4), "#9AA3AD"), (R(63, 22, 18, 8, 4), "#9AA3AD"),
    ("M16,40Q16,26 30,26H66Q80,26 80,40L88,66Q90,80 79,80Q71,80 67,72L63,66H33L29,72Q25,80 17,80Q6,80 8,66Z", G("#8A6BF0", "#4328A8")),
    ("M8,66Q6,80 17,80Q25,80 29,72L33,66H40Q30,72 22,76Q12,78 8,66Z", D),
    ("M20,34Q22,29 30,29H66Q74,29 76,34Q60,31 48,31Q32,31 20,34Z", W),
    (E(29, 48, 11), "#2A1F63"), (R(22, 45, 14, 6, 2), "#EDEAF8"), (R(26, 41, 6, 14, 2), "#EDEAF8"),
    (E(42, 60, 6), "#2A1F63"), (E(42, 59, 4), G("#6E6A86", "#3B3552")),
    (E(56, 60, 6), "#2A1F63"), (E(56, 59, 4), G("#6E6A86", "#3B3552")),
    (E(68, 40, 4.2), G("#8EE07A", "#2E9B3F")), (E(76, 48, 4.2), G("#FF8A80", "#D32F2F")),
    (E(68, 56, 4.2), G("#7FC4FF", "#1F6FD1")), (E(60, 48, 4.2), G("#FFE27A", "#E0A100"))]
# AGI: light bulb (AI, Code, Terminal, Search: ideas and reasoning)
OBJ["bulb"] = [SH(48, 90, 20, 3.5),
    ("M48,10A27,27 0 0 1 64,58Q60,62 60,68H36Q36,62 32,58A27,27 0 0 1 48,10Z", G("#FFF6B0", "#FFC72E")),
    ("M60,26A27,27 0 0 1 64,58Q60,62 60,68H52Q56,50 60,26Z", "#26C26A00"),
    ("M41,56V46A7,7 0 0 1 55,46V56H51.5V46A3.5,3.5 0 0 0 44.5,46V56Z", G("#FFA000", "#E65100")),
    (R(42, 60, 12, 8, 1), "#B0B7BF"),
    (R(35, 67, 26, 7, 3), G("#C9D0D8", "#8C96A2")), (R(35, 75, 26, 7, 3), G("#AEB6BF", "#78828F")), (R(40, 82, 16, 8, 4), G("#4B5560", "#2A323B")),
    (R(35, 71, 26, 1.6, 0.8), D), (R(35, 79, 26, 1.6, 0.8), D),
    (E(36, 28, 5, 11), "#99FFFFFF"), (E(32, 44, 2, 4), "#66FFFFFF")]
# Setup: toolbox (Launcher, NG Firewall, Store, C3, About)
OBJ["toolbox"] = [SH(48, 90, 40, 4),
    (R(31, 14, 34, 24, 9), "#505A66"),
    ("M33,40V24Q33,16 41,16H55Q63,16 63,24V40H58V25Q58,21 54,21H42Q38,21 38,25V40Z", G("#B5BEC9", "#6B7683")),
    (R(8, 42, 80, 46, 7), G("#EF5B49", "#B02B20")), (R(8, 34, 80, 15, 6), G("#FF7563", "#D1382B")),
    (R(8, 58, 80, 3, 1), "#66000000"), (R(8, 49, 80, 2.5, 1), D),
    (R(8, 62, 80, 26, 7), "#12000000"), (R(12, 38, 12, 4, 2), W),
    (R(22, 46, 13, 15, 3), G("#F7D36B", "#B97E1A")), (R(61, 46, 13, 15, 3), G("#F7D36B", "#B97E1A")),
    (E(28.5, 53.5, 2.2), "#6B4A12"), (E(67.5, 53.5, 2.2), "#6B4A12"),
    (R(8, 78, 14, 10, 4), "#7C1E16"), (R(74, 78, 14, 10, 4), "#7C1E16"),
    (P((70, 66), (78, 66), (86, 78), (78, 78)), "#1AFFFFFF")]
# Projects: signpost (the Linktree link tile: where a link leads)
OBJ["signpost"] = [SH(48, 90, 30, 4),
    (E(48, 86, 24, 6), G("#7BC96F", "#3E8E3A")), (R(43, 12, 10, 76, 3), G("#C08A4F", "#7A4E22")), (R(43, 12, 3.5, 76, 1.5), W),
    (E(48, 11, 6), G("#F7D36B", "#B97E1A")),
    (P((18, 20), (68, 20), (80, 29), (68, 38), (18, 38)), G("#5DD36B", "#2A9142")), (P((18, 33), (68, 33), (68, 38), (18, 38)), D),
    (R(22, 24, 38, 3, 1.5), "#66FFFFFF"),
    (P((78, 44), (28, 44), (16, 53), (28, 62), (78, 62)), G("#5AA7FF", "#2160C4")), (P((78, 57), (28, 57), (28, 62), (78, 62)), D),
    (R(34, 48, 38, 3, 1.5), "#66FFFFFF"),
    (E(48, 20, 2), "#1B5E20"), (E(48, 44, 2), "#0D3B8C")]

def hex8(c):
    c = c.lstrip("#")
    return ("#" + c) if len(c) == 6 else ("#" + c)  # Android reads #AARRGGBB, SVG 8-digit is #RRGGBBAA, converted per target
def svg_color(c):
    c = c.lstrip("#")
    return f"#{c}" if len(c) == 6 else (f"#{c[2:]}", int(c[:2], 16) / 255.0)
def ybox(d):
    """Vertical extent of an absolute-coordinate path (M L H V Q A Z), so a gradient spans the layer, not the canvas."""
    ys, cmd, nums = [], None, []
    def flush():
        if cmd in ("M", "L", "T"): ys.extend(nums[1::2])
        elif cmd == "V": ys.extend(nums)
        elif cmd == "Q": ys.extend(nums[1::2])
        elif cmd == "A":
            for i in range(0, len(nums) - 6, 7): ys.append(nums[i + 6])
    for tok in re.findall(r"[A-Za-z]|-?\d+\.?\d*", d):
        if tok.isalpha():
            flush(); cmd, nums = tok.upper(), []
        else: nums.append(float(tok))
    flush()
    return min(ys), max(ys)

def svg(layers):
    defs, body = [], []
    for i, (d, f) in enumerate(layers):
        if not d.endswith("Z") and not d.endswith("z") or f == "#00000000": continue
        if isinstance(f, tuple):
            defs.append(f'<linearGradient id="g{i}" gradientUnits="userSpaceOnUse" x1="0" y1="{ybox(d)[0]}" x2="0" y2="{ybox(d)[1]}"><stop offset="0" stop-color="{svg_color(f[1])}"/><stop offset="1" stop-color="{svg_color(f[2])}"/></linearGradient>')
            body.append(f'<path d="{d}" fill="url(#g{i})" fill-rule="evenodd"/>')
        else:
            c = svg_color(f)
            body.append(f'<path d="{d}" fill="{c}" fill-rule="evenodd"/>' if isinstance(c, str) else f'<path d="{d}" fill="{c[0]}" fill-opacity="{c[1]:.2f}" fill-rule="evenodd"/>')
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96" width="96" height="96">\n<defs>' + "".join(defs) + "</defs>\n" + "\n".join(body) + "\n</svg>\n")

def xml(layers, name):
    o = ['<?xml version="1.0" encoding="utf-8"?>',
         f'<!-- #2146 Quickmarks object icon "{name}": GENERATED by app/src/main/svg/quickmarks-objects/gen_objects.py (source SVG beside it). Edit the generator, not this file. -->',
         '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"',
         '    android:width="96dp" android:height="96dp" android:viewportWidth="96" android:viewportHeight="96">']
    for d, f in layers:
        if f == "#00000000" or not d.upper().endswith("Z"): continue
        if isinstance(f, tuple):
            o += [f'    <path android:fillType="evenOdd" android:pathData="{d}">', '        <aapt:attr name="android:fillColor">',
                  f'            <gradient android:type="linear" android:startX="0" android:startY="{ybox(d)[0]}" android:endX="0" android:endY="{ybox(d)[1]}">',
                  f'                <item android:offset="0" android:color="{f[1]}"/>', f'                <item android:offset="1" android:color="{f[2]}"/>',
                  '            </gradient>', '        </aapt:attr>', '    </path>']
        else:
            o.append(f'    <path android:fillType="evenOdd" android:fillColor="{f}" android:pathData="{d}"/>')
    o.append('</vector>')
    return "\n".join(o) + "\n"

# #2431 the fallback folder "Others": a woven basket of odds and ends
OBJ["basket"] = [SH(48, 90, 36, 4),
    ("M26,44Q26,14 48,14Q70,14 70,44H62Q62,22 48,22Q34,22 34,44Z", G("#B07A3E", "#7A4E22")),
    (E(34, 40, 12), G("#F0554A", "#C42B22")), (R(46, 26, 16, 24, 3), G("#4C98DB", "#2A66A8")), (E(68, 42, 10), G("#8EE07A", "#2E9B3F")),
    (R(10, 44, 76, 10, 5), G("#D9A35B", "#A8712F")),
    (P((14, 54), (82, 54), (72, 86), (24, 86)), G("#C98F46", "#8C5A20")),
    (R(20, 62, 56, 4, 2), D), (R(23, 73, 50, 4, 2), D), (R(32, 56, 4, 28, 2), "#33FFFFFF"), (R(60, 56, 4, 28, 2), "#33FFFFFF"),
    (R(16, 46, 30, 3, 1.5), W)]

here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, here)
import folder_objects
OBJ.update(folder_objects.build(R, E, P, SH, G, W, D))
for _n in ("backpack", "cabinet", "bulb", "toolbox", "signpost"): OBJ.pop(_n, None)  # group-only objects: headings carry none any more
res = os.path.normpath(os.path.join(here, "..", "..", "res", "drawable"))
for name, layers in OBJ.items():
    open(os.path.join(here, name + ".svg"), "w").write(svg(layers))
    open(os.path.join(res, f"ic_qm_obj_{name}.xml"), "w").write(xml(layers, name))
print("wrote", len(OBJ), "objects")
