#!/bin/sh
# #2099 Camera part: the mode nav is ALWAYS visible and complete. What this certifies, statically:
#   V1 FIELD PARITY: build.json::ui keeps every declared item, page, label, icon, action and the default
#      (the table below is the declaration as it stood before #2099; nothing may be removed or renamed).
#   V2 ModeNav draws EVERY declared section on the island (never filtered by the modes offered at run time),
#      greys the ones that cannot run (alpha + disabled semantics + a spoken reason) and explains a tap on them.
#   V3 the strip lists every declared page of the family, not only the usable ones.
#   V4 the root cause stays fixed: the compact island is Pinned. Under the fleet's default Hide policy
#      (#2045) `collapsed` slides BottomNavIslandView out of sight; ModeNav sets collapsed = true.
#   V5 the island's items are filled in the constructor (before any setModes), and the reason strings exist.
#   V6 the JVM test that renders the island under Robolectric is present and asserts all 5 items.
# Every check is then run against planted defects of the real sources; a defect that leaves
# every check green fails this tester.
set -eu
APP_DIR="$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)"
export APP_DIR

python3 - <<'PY'
import json, os, re, sys

APP = os.environ["APP_DIR"]
WANT = json.loads(r'''{
 "bottom_nav": ["qr_scan", "objects", "photo", "video", "scanner"],
 "default_section": "photo",
 "sections": [
  {"id": "qr_scan", "label": "QR scan", "icon": "qr_scan", "pages": []},
  {"id": "objects", "label": "Objects", "icon": "objects", "pages": []},
  {"id": "photo", "label": "Camera", "icon": "photo", "pages": [
    {"id": "auto", "label": "Auto"}, {"id": "face_retouch", "label": "Face retouch"},
    {"id": "portrait", "label": "Portrait"}, {"id": "night", "label": "Night"},
    {"id": "hdr", "label": "HDR"}, {"id": "camera", "label": "Camera"}]},
  {"id": "video", "label": "Video", "icon": "video", "pages": []},
  {"id": "vr", "label": "VR", "icon": "vr", "pages": []},
  {"id": "scanner", "label": "Scanner", "icon": "scanner", "pages": []}
 ]
}''')
MODENAV = "app/src/main/java/cld/camera/ui/ModeNav.kt"
TEST = "app/src/test/java/cld/camera/ModeNavVisibleTest.kt"
FILES = ["build.json", MODENAV, "app/src/main/res/values/strings.xml", TEST, "app/build.gradle.kts"]


def code(text):
    """Kotlin/XML with comments blanked (string literals kept), so prose cannot satisfy a check."""
    out, i, n = [], 0, len(text)
    while i < n:
        if text.startswith('"""', i):
            j = text.find('"""', i + 3); j = n if j < 0 else j + 3
            out.append(text[i:j]); i = j; continue
        c = text[i]
        if c == '"':
            j = i + 1
            while j < n and text[j] not in '"\n':
                j += 2 if text[j] == "\\" else 1
            out.append(text[i:j + 1]); i = j + 1; continue
        if text.startswith("//", i):
            j = text.find("\n", i); i = n if j < 0 else j; continue
        if text.startswith("/*", i):
            j = text.find("*/", i + 2); i = n if j < 0 else j + 2; continue
        if text.startswith("<!--", i):
            j = text.find("-->", i + 4); i = n if j < 0 else j + 3; continue
        out.append(c); i += 1
    return "".join(out)


def load():
    return {rel: open(os.path.join(APP, rel), encoding="utf-8").read() for rel in FILES}


def checks(f):
    bad = []
    def need(label, ok):
        if not ok:
            bad.append(label)
    try:
        ui = json.loads(f["build.json"])["ui"]
    except (ValueError, KeyError, TypeError):
        return ["build.json is unreadable"]
    # V1 field parity
    need("V1 ui.bottom_nav is %s" % WANT["bottom_nav"], ui.get("bottom_nav") == WANT["bottom_nav"])
    need("V1 ui.default_section is %s" % WANT["default_section"], ui.get("default_section") == WANT["default_section"])
    have = {s.get("id"): s for s in ui.get("sections") or []}
    need("V1 ui.sections ids are %s" % [s["id"] for s in WANT["sections"]], [s.get("id") for s in ui.get("sections") or []] == [s["id"] for s in WANT["sections"]])
    for w in WANT["sections"]:
        s = have.get(w["id"], {})
        for k in ("label", "icon"):
            need("V1 section %s keeps its %s %r" % (w["id"], k, w[k]), s.get(k) == w[k])
        got = [(p.get("id"), p.get("label")) for p in s.get("pages") or []]
        need("V1 section %s keeps its pages %s" % (w["id"], [p["id"] for p in w["pages"]]), got == [(p["id"], p["label"]) for p in w["pages"]])
    nav = code(f[MODENAV])
    # V2 every declared section is drawn, greyed when it cannot run
    need("V2 the island items come from every declared bar section (no filter on the offered modes)",
         re.search(r"island\.items\s*=\s*bar\.map\b", nav) is not None)
    need("V2 the island items are not filtered by the modes that can run",
         re.search(r"island\.items\s*=[^\n]*\.filter\b", nav) is None and "island.items = decl.bottomSections()\n" not in nav)
    need("V2 a section none of whose modes can run is greyed, not dropped", "disabledItems" in nav and "modesOf(s).none { it in available }" in nav)
    need("V2 the greyed item is dimmed", "Modifier.alpha(DISABLED_ALPHA)" in nav)
    need("V2 the greyed item is disabled for accessibility with its reason", "disabled()" in nav and "stateDescription = why" in nav)
    need("V2 a tap on a greyed item explains why (a toast with the reason)", "Toast.makeText(view.context, reasonOf(mode)" in nav and "if (id in disabledItems)" in nav)
    need("V2 a greyed strip page is dimmed and carries its reason (the lib toasts it on a tap)", "enabled = !off" in nav and "unavailableReason = if (off)" in nav)
    need("V2 a tap that reaches the strip picks the page's mode", "strip.onSelect = { page -> modeOf(page.id)?.let { pick(it) } }" in nav)
    need("V2 a greyed mode is still never picked", "mode in available) onPick(mode)" in nav)
    need("V2 the Scanner launcher is never greyed", "!isLauncher(s) && modesOf(s).none" in nav)
    need("V2 nothing is greyed before the camera has reported", "if (!known) emptySet()" in nav)
    # V3 the strip shows every declared page
    need("V3 the strip lists every declared page, not only the usable ones",
         re.search(r"\?\.pages\.orEmpty\(\)\s*\n\s*strip\.pages = pages\.map", nav) is not None)
    need("V3 the strip is shown for any declared family of 2+ pages", "strip.visibility = if (pages.size >= 2) View.VISIBLE else View.GONE" in nav)
    # V4 the root cause
    need("V4 the compact island is Pinned (collapsed + Hide slides the island away since #2045)",
         "island.collapsed = true" in nav and "island.scrollPolicy = ChromeScrollPolicy.Pinned" in nav)
    need("V4 ModeNav imports ChromeScrollPolicy", "import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy" in nav)
    # V5 shown from the first frame
    init = nav[nav.find("    init {"):] if "    init {" in nav else ""
    need("V5 the constructor renders the declared items before any setModes", re.search(r"\n\s*render\(\)\s*\n\s*\}", init) is not None)
    strings = f["app/src/main/res/values/strings.xml"]
    for name in ("mode_unavailable_extension", "mode_unavailable_secure"):
        need("V5 string %s exists" % name, 'name="%s"' % name in strings)
    # V6 the Robolectric test
    t = code(f[TEST])
    need("V6 the Robolectric test renders the real ModeNav", "RobolectricTestRunner" in t and "ModeNav(" in t and "offer(emptySet()" in t)
    need("V6 it asserts all five declared items for none, one and every offered mode",
         "offer(setOf(CameraMode.CAMERA)" in t and "offer(CameraMode.entries.toSet()" in t and "DECLARED_ITEMS" in t)
    need("V6 it asserts the island is not slid away (Pinned) and every item is drawn", "ChromeScrollPolicy.Pinned" in t and "BottomNavTags.item" in t)
    gradle = code(f["app/build.gradle.kts"])
    need("V6 the app's unit tests carry Robolectric + the compose test rule + Android resources",
         "org.robolectric:robolectric" in gradle and "ui-test-junit4" in gradle and "isIncludeAndroidResources = true" in gradle)
    return bad


def mutate(f, rel, fn):
    g = dict(f)
    before = g[rel]
    g[rel] = fn(before)
    assert g[rel] != before, "mutation was a no-op on %s" % rel
    return g


def edit_json(fn):
    def go(t):
        d = json.loads(t); fn(d["ui"], d); return json.dumps(d)
    return go


real = load()
fails = checks(real)
for x in fails:
    print("FAIL     " + x)
if fails:
    sys.exit(1)
print("PASS     %d files, the camera nav is declared in full and always drawn" % len(real))

def sub(a, b):
    return lambda t: t.replace(a, b, 1)

MUTATIONS = [
    ("a bottom_nav id is dropped", "build.json", edit_json(lambda ui, d: ui["bottom_nav"].remove("video"))),
    ("a section label changes", "build.json", edit_json(lambda ui, d: [x.__setitem__("label", "Cam") for x in ui["sections"] if x["id"] == "video"])),
    ("a section icon changes", "build.json", edit_json(lambda ui, d: [x.__setitem__("icon", "photo") for x in ui["sections"] if x["id"] == "objects"])),
    ("a photo page is dropped", "build.json", edit_json(lambda ui, d: [x.__setitem__("pages", x["pages"][:-1]) for x in ui["sections"] if x["id"] == "photo"])),
    ("a photo page is renamed", "build.json", edit_json(lambda ui, d: [x["pages"][1].__setitem__("label", "Retouch") for x in ui["sections"] if x["id"] == "photo"])),
    ("the VR section is dropped", "build.json", edit_json(lambda ui, d: ui.__setitem__("sections", [x for x in ui["sections"] if x["id"] != "vr"]))),
    ("the default section moves", "build.json", edit_json(lambda ui, d: ui.__setitem__("default_section", "video"))),
    ("the island is filtered by the offered modes again", MODENAV, sub("island.items = bar.map { s ->", "island.items = bar.filter { s -> modesOf(s).any { it in available } }.map { s ->")),
    ("a section with no runnable mode is no longer greyed", MODENAV, sub("modesOf(s).none { it in available }", "false")),
    ("the greyed item is not dimmed", MODENAV, sub("Modifier.alpha(DISABLED_ALPHA).semantics", "Modifier.semantics")),
    ("the greyed item loses its spoken reason", MODENAV, sub("stateDescription = why", "")),
    ("the greyed item is not disabled for accessibility", MODENAV, sub("disabled(); ", "")),
    ("a tap on a greyed item says nothing", MODENAV, sub("Toast.makeText(view.context, reasonOf(mode)", "Toast.makeText(view.context, \"\"")),
    ("a greyed strip page is not marked unavailable", MODENAV, sub("enabled = !off", "enabled = true")),
    ("a greyed strip page loses its reason", MODENAV, sub("unavailableReason = if (off)", "unavailableReason = if (false)")),
    ("the Scanner launcher is greyed", MODENAV, sub("!isLauncher(s) && modesOf(s).none", "modesOf(s).none")),
    ("everything is greyed before the camera reports", MODENAV, lambda t: t.replace("if (!known) emptySet()", "if (false) emptySet()")),
    ("the strip drops the pages that cannot run", MODENAV, sub("strip.pages = pages.map", "strip.pages = pages.filter { p -> modeOf(p.id)?.let { it in available } == true }.map")),
    ("the strip needs usable pages again", MODENAV, sub("?.pages.orEmpty()\n        strip.pages", "?.pages.orEmpty().filter { p -> modeOf(p.id)?.let { it in available } == true }\n        strip.pages")),
    ("the compact island is not pinned any more (the 2026-12 defect)", MODENAV, sub("island.scrollPolicy = ChromeScrollPolicy.Pinned", "")),
    ("the compact island runs under the Hide policy", MODENAV, sub("island.scrollPolicy = ChromeScrollPolicy.Pinned", "island.scrollPolicy = ChromeScrollPolicy.Hide")),
    ("the constructor stops rendering the declared items", MODENAV, sub("        render()\n    }\n\n    private fun pick", "    }\n\n    private fun pick")),
    ("the reason string is gone", "app/src/main/res/values/strings.xml", sub('name="mode_unavailable_secure"', 'name="mode_unavailable_x"')),
    ("the Robolectric test stops covering one offered mode", TEST, sub("offer(setOf(CameraMode.CAMERA)", "offer(setOf(CameraMode.VIDEO)")),
    ("the Robolectric test stops checking the declared items", TEST, lambda t: t.replace("DECLARED_ITEMS", "ITEMS_X")),
    ("the app drops Robolectric", "app/build.gradle.kts", sub("org.robolectric:robolectric", "org.robolectric:gone")),
]

survivors = []
for name, rel, fn in MUTATIONS:
    try:
        g = mutate(real, rel, fn)
    except AssertionError as e:
        print("FAIL     %s (%s)" % (name, e)); survivors.append(name); continue
    if not checks(g):
        survivors.append(name)
        print("FAIL     mutation survived: " + name)
    else:
        print("PASS     mutation caught: " + name)
if survivors:
    sys.exit(1)
PY
