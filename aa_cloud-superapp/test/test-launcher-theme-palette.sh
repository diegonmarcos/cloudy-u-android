#!/usr/bin/env bash
# Tester: a launcher theme reaches EVERY surface, or it does not ship.
#
# WHY THIS EXISTS. Two themes shipped and the owner's report on them was:
# "they only break the bottom menu nav and the top status and the edge menu,
# they dont apply nothing of its new full colour design". That is not a vague
# complaint, it is a precise list of the only three surfaces in this app that
# take no colour from the app itself — the system bars (a WindowInsetsController
# appearance flag), the chrome islands (a visibility flip) and the floating edge
# menu (its own window, drawn by a service). Everything else painted 0xFF
# literals chosen by hand for the default gradient, and a literal is a colour
# chosen at BUILD time that no theme can reach. It was not that the two themes
# were wired badly; it was that content colour had no wire to be on.
#
# The fix is data: a theme declares a `palette` of ROLES, every role names a
# resource, LauncherPalette is the only thing that resolves them, and the
# surfaces read it. These assertions are what stop the NEXT theme shipping the
# same way, because a half-wired theme looks completely fine to whoever added
# it — it renders, it just renders as the theme before it.
#
# Static tester (no device, no build): build.json and colors.xml are read as
# data and the Kotlin is checked for the contracts that data relies on.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"          # → aa_cloud-superapp
BJ="$APP/build.json"
COLORS="$APP/app/src/main/res/values/colors.xml"
DRAWABLES="$APP/app/src/main/res/drawable"
SRC="$APP/app/src/main/java/com/diegonmarcos/superapp"
PALETTE="$SRC/ui/LauncherPalette.kt"
SHELL_ACT="$SRC/ShellActivity.kt"
RES_LAYOUT="$APP/app/src/main/res/layout/activity_main.xml"
RES_DIMENS="$APP/app/src/main/res/values/dimens.xml"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { if [ "$1" = "OK" ]; then ok "$2"; else bad "$2 — $1"; fi; }

echo "== T1: EVERY declared theme supplies EVERY role =="
# THE ASSERTION THIS FILE IS FOR, and the one that would have caught the bug.
# The role set is the UNION of what the themes declare, not a list written here:
# a list here would be a second place to edit, and adding a role while forgetting
# one theme is exactly the half-wiring being prevented. A new role is therefore
# not "optional until someone notices" — the first theme to declare it makes it
# mandatory for all of them, in the same commit.
while IFS=$'\t' read -r theme verdict; do
  [ "$verdict" = "OK" ] && ok "theme '$theme' declares every role" \
                        || bad "theme '$theme': $verdict"
done < <(python3 - "$BJ" <<'PY'
import json, sys
themes = json.load(open(sys.argv[1]))["ui"]["launcher_themes"]
roles = sorted({r for t in themes for r in (t.get("palette") or {})})
if not roles:
    print("(no themes)\tno theme declares a palette at all — content cannot follow any theme")
    sys.exit()
for t in themes:
    p = t.get("palette") or {}
    missing = [r for r in roles if not str(p.get(r, "")).strip()]
    print("%s\t%s" % (t["id"], "OK" if not missing else
        "declares no %s — those surfaces would silently keep the previous "
        "theme's colours, which is what 'the theme did nothing' looks like "
        "from the outside" % ", ".join(missing)))
PY
)

echo "== T2: every role names a resource that EXISTS =="
# A token that does not resolve falls back at runtime and looks deliberate on
# screen. getIdentifier returns 0 silently — there is no crash to notice.
while IFS=$'\t' read -r ref verdict; do
  [ "$verdict" = "OK" ] && ok "$ref resolves" || bad "$ref: $verdict"
done < <(python3 - "$BJ" "$COLORS" "$DRAWABLES" <<'PY'
import json, os, re, sys
themes = json.load(open(sys.argv[1]))["ui"]["launcher_themes"]
colours = set(re.findall(r'<color name="([^"]+)"', open(sys.argv[2]).read()))
drawables = {os.path.splitext(f)[0] for f in os.listdir(sys.argv[3])}
for t in themes:
    for role, name in sorted((t.get("palette") or {}).items()):
        # `window` may legitimately be a drawable: the default theme's backdrop
        # is a two-stop gradient no single colour can stand in for.
        okv = name in colours or (role == "window" and name in drawables)
        print("%s.%s -> %s\t%s" % (t["id"], role, name, "OK" if okv else
            "names neither a colors.xml token nor a res/drawable"))
PY
)

echo "== T3: no themed surface paints a colour literal =="
# The defect itself, asserted directly. The file list is declared in build.json
# and only grows: the rest of the app still paints literals, and a converted
# file joins the list so the ground already won cannot be lost.
while IFS=$'\t' read -r f verdict; do
  [ "$verdict" = "OK" ] && ok "$f takes every colour from the palette" \
                        || bad "$f: $verdict"
done < <(python3 - "$BJ" "$APP" <<'PY'
import json, os, re, sys
bj, app = sys.argv[1], sys.argv[2]
d = json.load(open(bj))["ui"]
for rel in d["launcher_theme_surfaces"]:
    path = os.path.join(app, rel)
    short = os.path.basename(rel)
    if not os.path.exists(path):
        print("%s\tdeclared a themed surface but the file does not exist" % short); continue
    body = open(path, encoding="utf-8").read()
    # Strip comments first: the files EXPLAIN which literals they replaced, and
    # a tester that cannot tell prose from code would forbid saying so.
    code = re.sub(r'/\*.*?\*/', '', body, flags=re.S)
    code = re.sub(r'//[^\n]*', '', code)
    hits = set(re.findall(r'0x[0-9A-Fa-f]{8}\b', code))
    hits |= set(re.findall(r'\bColor\.(?:BLACK|WHITE|RED|GREEN|BLUE|YELLOW|CYAN|MAGENTA|GRAY|LTGRAY|DKGRAY)\b', code))
    hits |= set(re.findall(r'Color\.parseColor\(', code))
    print("%s\t%s" % (short, "OK" if not hits else
        "still paints %s — a literal is chosen at build time and no theme can "
        "reach it" % ", ".join(sorted(hits))))
PY
)

echo "== T4: LauncherPalette is the ONLY thing that resolves a theme to a colour =="
# One definition driving every surface is the whole point. A second resolver, or
# a `when (theme)` over colours anywhere, is the shape that let the chrome and
# the content disagree in the first place.
grep -q 'object LauncherPalette' "$PALETTE" \
  && ok "LauncherPalette exists" || bad "LauncherPalette is missing"
# Comments are stripped first: these files EXPLAIN that there is deliberately no
# `when (theme)` here, and a grep that cannot tell prose from code would read
# that sentence as the thing it forbids.
check "$(python3 - "$SRC" <<'PYW'
import os, re, sys
hits = []
for root, _, files in os.walk(sys.argv[1]):
    for f in files:
        if not f.endswith('.kt'): continue
        body = open(os.path.join(root, f), encoding='utf-8').read()
        code = re.sub(r'/\*.*?\*/', '', body, flags=re.S)
        code = re.sub(r'//[^\n]*', '', code)
        if re.search(r'when *\( *theme *\)', code) and \
           re.search(r'setTextColor|setBackgroundColor|setColorFilter', code):
            hits.append(f)
print('; '.join('%s branches on the theme AND paints a colour — a second, '
                'hand-maintained theme-to-colour mapping' % h for h in hits) or 'OK')
PYW
)" "no Kotlin branches on the theme to pick a colour"
# The memo has to be dropped when the theme changes, or the first read after a
# switch answers with the theme the user just left — the "looks like it did
# nothing until you kill the app" failure.
grep -q 'fun invalidate()' "$PALETTE" \
  && ok "the memoised palette can be invalidated" \
  || bad "LauncherPalette caches with no way to invalidate — a theme change would not be seen until the process restarts"
grep -q 'LauncherPalette.invalidate()' "$SHELL_ACT" \
  && ok "ShellActivity drops the memo when the theme changes" \
  || bad "nothing calls LauncherPalette.invalidate() on a theme change"

echo "== T5: the window backdrop is repainted for EVERY theme, not one branch =="
# It was one setBackgroundColor(Color.BLACK) inside a single dark-mode arm and
# nothing in any other arm, so switching AWAY from that mode left the decor
# black until the process was killed. A surface painted in one branch of a
# `when` has to be repainted in all of them.
check "$(python3 - "$SHELL_ACT" <<'PY'
import re, sys
body = open(sys.argv[1], encoding='utf-8').read()
m = re.search(r'override fun applyLauncherChrome\(\).*?\n    \}\n', body, re.S)
if not m:
    print('applyLauncherChrome no longer has the shape this asserts about'); sys.exit()
fn = m.group(0)
problems = []
if 'setBackgroundDrawableResource' not in fn:
    problems.append('the window backdrop is never set from the palette')
# Inside the when-block a per-theme background call is the bug re-appearing.
w = re.search(r'\n        when \{.*?\n        \}\n', fn, re.S)
if w and re.search(r'(decorView|window)\s*\.?\s*set[A-Za-z]*Background', w.group(0)):
    problems.append('a background is painted inside one arm of the when — the other arms will not undo it')
print('; '.join(problems) or 'OK')
PY
)" "the backdrop is applied once, outside the per-theme branches"

echo "== T6: the OLED themes are TRUE black, and every text role is READABLE =="
# Two things at once because they are the same arithmetic. #000000 costs an OLED
# panel no power per pixel and #121212 does, so a dark theme that reuses the
# ordinary surface saves nothing it claims to. And a role is only a colour that
# follows the theme if it can still be READ on that theme — alpha composited
# over its own surface over its own window, not assumed opaque.
check "$(python3 - "$BJ" "$COLORS" "$DRAWABLES" <<'PY'
import json, os, re, sys
themes = json.load(open(sys.argv[1]))["ui"]["launcher_themes"]
xml = open(sys.argv[2]).read()
tok = dict(re.findall(r'<color name="([^"]+)">#([0-9A-Fa-f]{8})<', xml))

def argb(name):
    h = tok.get(name)
    return None if h is None else (int(h[0:2], 16), (int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16)))
def over(fg, bg):
    a, c = fg
    return tuple(round(c[i] * a / 255 + bg[i] * (1 - a / 255)) for i in range(3))
def lin(c):
    c /= 255.0
    return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
def lum(rgb):
    r, g, b = rgb
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
def ratio(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)

def window_colours(name):
    """Every colour this theme's backdrop actually paints. A gradient paints
       several, and a role has to be readable on the worst of them."""
    if name in tok:
        return [argb(name)[1]]
    path = os.path.join(sys.argv[3], name + ".xml")
    if not os.path.exists(path):
        return []
    return [(int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))
            for h in re.findall(r'Color="#[0-9A-Fa-f]{2}([0-9A-Fa-f]{6})"', open(path).read())]

problems, worst = [], []
for t in themes:
    p = t["palette"]
    bgs = window_colours(p["window"])
    if not bgs:
        problems.append("%s: window %r resolves to no colour to measure against" % (t["id"], p["window"]))
        continue
    if t["features"].get("oled_black") and any(b != (0, 0, 0) for b in bgs):
        problems.append("%s is oled_black but its window is #%02X%02X%02X, not true black — "
                        "an OLED panel spends power on every non-black pixel"
                        % ((t["id"],) + bgs[0]))
    surface = argb(p["surface"])
    for role in ("text_primary", "text_secondary", "accent"):
        fg = argb(p[role])
        if fg is None:
            problems.append("%s.%s names %r, which is not a colors.xml token" % (t["id"], role, p[role]))
            continue
        low, on = min(((ratio(over(fg, over(surface, b) if surface else b),
                              over(surface, b) if surface else b), b) for b in bgs),
                      key=lambda x: x[0])
        worst.append("%s/%s %.2f:1" % (t["id"], role, low))
        if low < 4.5:
            problems.append("%s.%s is %.2f:1 on its own surface — below the 4.5:1 AA floor "
                            "for the 11-14sp it is drawn at" % (t["id"], role, low))
sys.stderr.write("    worst case: " + "; ".join(worst) + "\n")
print("; ".join(problems) or "OK")
PY
)" "every OLED theme is #000000 and every text role clears WCAG AA on its own theme"

echo
# T7 (the bottom-nav pill ends and end insets, #473) is retired here (#531): the bar is
# libs:bottomnav's Compose island, its geometry is declared once in that module's dimens, and
# BottomNavGeometryTest (M4/M6) MEASURES the rendered end insets and pill insets instead of
# reading attributes off a layout tag that no longer carries them.

echo "== T12: #477 nav geometry — one dimen each, read from a real declaration =="
# #477. Two independent geometry defects in the nav chrome. Both are constants
# that live in a declaration, so a static tester that reads the REAL declaration
# is a genuine check — and this is that tester. The bottom-nav half is the
# anti-drift rule from #380/#381/#384/#408/#424: the item's VERTICAL inset must
# be declared ONCE (bottom_nav_item_vertical_pad) and read as BOTH
# app:itemPaddingTop and app:itemPaddingBottom, so the gap above the
# icon+label stack equals the gap below it BY CONSTRUCTION — Material 3's stock
# defaults are asymmetric (itemPaddingTop=4dp, itemPaddingBottom=8dp), which is
# exactly the "stack sits high, more space below than above" the owner reported.
# The top-strip half is the #407 rule: the tab strip's clearance must come from
# the real status-bar / display-cutout inset through an insets listener (not a
# hardcoded dp), reading a declared base dimen and NOT consuming the insets.
# A check that fails when the value is wrong must read the value — every
# assertion below reads the file on disk, never a hardcoded expectation.
# The bottom-nav half of #477 (one symmetric item pad) is measured on the rendered island by
# BottomNavGeometryTest M4 since #531. The tab-strip base dimen stays declared here.
# #876: dimens and the R.* reader stay in src/main (NavPlatformAndroid.kt); the strip's geometry
# is in commonMain (PageTabs.kt), which also compiles to Kotlin/Wasm and so names no R.*.
PAGETABS_DIR="$APP/../ab_cloud-libs-shared/libs/bottomnav/src/androidMain"
PAGETABS_KT="$APP/../ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/PageTabs.kt"
NAVPLAT_KT="$PAGETABS_DIR/kotlin/com/diegonmarcos/superapp/bottomnav/NavPlatformAndroid.kt"
_STRIP_BASE_VIOLATION=$(python3 - "$PAGETABS_DIR/res/values/dimens.xml" <<'PY'
import re, sys
dims = open(sys.argv[1], encoding='utf-8').read()
m = re.search(r'<dimen name="page_tabs_top_inset">([0-9.]+)dp</dimen>', dims)
if not m:
    print('page_tabs_top_inset is not declared as a literal dp in libs:bottomnav dimens.xml')
elif float(m.group(1)) <= 0:
    print('page_tabs_top_inset is %sdp - a zero/negative inset re-introduces the defect' % m.group(1))
else:
    print('OK')
PY
)
check "$_STRIP_BASE_VIOLATION" "page_tabs_top_inset is a real declared base"
# The TOP half: #477 strip clearance reads a REAL inset, non-consuming. Since #868 the ONE
# declaration for every strip (section, Profile, drawer, sheets) is libs:bottomnav's PageTabs,
# so that is the file read here; the section strip must NOT grow a copy back (T12 below).
_TOP_STRIP_VIOLATION=$(python3 - "$PAGETABS_KT" "$NAVPLAT_KT" <<'PY'
import re, sys
def code_of(path):
    text = open(path, encoding='utf-8').read()
    text = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
    return re.sub(r'//[^\n]*', '', text)
code, plat = code_of(sys.argv[1]), code_of(sys.argv[2])
problems = []
if 'WindowInsets.statusBars' not in code or 'displayCutout' not in code:
    problems.append('the strip reads no statusBars()/displayCutout() inset - clearance is a hardcoded dp, not the #407 rule')
if 'tabsTopInset = dp(R.dimen.page_tabs_top_inset)' not in plat or 'tokens.tabsTopInset' not in code:
    problems.append('the strip does not read the declared page_tabs_top_inset base (Android reads it into NavTokens, the strip reads the token)')
if 'topBase + liveTop' not in code:
    problems.append('the strip top is not base + live inset')
# Non-consuming: the inset is only READ (WindowInsets.getTop), never handed to a consuming listener.
if 'setOnApplyWindowInsetsListener' in code or 'consumeWindowInsets' in code:
    problems.append('the strip consumes the insets - siblings are starved')
print('; '.join(problems) or 'OK')
PY
)
check "$_TOP_STRIP_VIOLATION" "tab strip clears the island: declared base + a live status/cutout inset, non-consuming"
# The hollow twin: the inset being read is the whole point, so verify the CODE shape did not
# regress to a bare margin literal.
if grep -qE 'topMargin *=\s*[0-9]+' "$SRC/launcher/SectionTabsFragment.kt" "$PAGETABS_KT"; then
  bad "T12: a BARE literal topMargin on the strip - its clearance is a hardcoded dp again"
else
  ok "T12: no bare literal topMargin in the strip - its clearance comes from the inset"
fi
# #573/#868: the geometry is PageTabs' alone - a second listener in the section strip would be
# the two-declarations drift #477 closed.
if awk '{ l=$0; sub(/^[[:space:]]+/,"",l); if (l ~ /^\/\// || l ~ /^\*/ || l ~ /^\/\*/) next; print }' "$SRC/launcher/SectionTabsFragment.kt" | grep -q 'setOnApplyWindowInsetsListener'; then
  bad "T12: SectionTabsFragment installs its own insets listener beside PageTabs'"
else
  ok "T12: the section strip takes its clearance from PageTabs, not a listener of its own"
fi

echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
