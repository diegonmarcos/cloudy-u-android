#!/usr/bin/env bash
# #2034 World clock: a 2D day/night map with the chosen cities pinned (tap a city to add it, tap a pin to remove it) and a
# 3D globe with day/night lights, both under the list. Six source tests over the Android half's wiring, each with
# mutations on a scratch copy that must turn it red. The rules (sub-solar point, twilight, hit testing, toggle, globe
# projection and renderer) are JVM-tested in EarthSunTest with planted mutants (test-clock-1970.yml jvm job), and run on
# Android in Cloud Tasks' ClockWorld2034Test (Robolectric, every Ship Cloud Tasks).
#   t1_under_the_list    one item after Add city draws the map and the globe and writes the same zone list (setZones);
#                        the rest of WorldClockScreen is pinned by clock-1986.sh t3
#   t2_day_night_map     day texture, night lights through EarthSun.nightMask (DstIn), recomputed each minute, the
#                        sub-solar point, a pin per chosen city with its name and local time
#   t3_tap_to_pin        a tap goes through EarthSun.pick (pins first, then the nearest catalogue city) and EarthSun.toggle,
#                        with a brief confirmation; the catalogue is the host's places or the bundled zone table
#   t4_globe             AGSL shader on API 33+ behind @RequiresApi with the CPU renderer as fallback, drag / fling, the
#                        atmosphere rim, pins projected on the visible side, optional auto-rotate the way the Earth turns
#   t5_offline_assets    textures and zone table bundled with their licence, strings in values and values-es, the
#                        Robolectric suite, the JVM suite
#   t6_row_sun           every row's day bar uses the point the map pins (the host's place, else the bundled zone table):
#                        real sunrise / sunset; the 06-18 h estimate only for a zone neither knows
# Usage: clock-2034.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(cd "$here/../../../.." && pwd)" JUNIT_OUT="${JUNIT_OUT:-}"
exec python3 -I - <<'PY'
import os, re, sys
from xml.sax.saxutils import quoteattr

ROOT, JUNIT = os.environ["ROOT"], os.environ.get("JUNIT_OUT", "")
LIB = "ab_cloud-libs-shared/libs/clock-tools/"
K = LIB + "src/main/java/com/diegonmarcos/clocktools/"
M = LIB + "src/commonMain/kotlin/com/diegonmarcos/clocktools/"   # #2490 the page both targets draw
C = LIB + "core/src/commonMain/kotlin/com/diegonmarcos/clocktools/"
A = LIB + "src/main/assets/clocktools/"
FILES = {
    "world": (M + "ui/WorldPage.kt", K + "ui/WorldClock.kt"), "earth": (M + "ui/WorldEarthView.kt", K + "ui/WorldEarth.kt"), "sun": C + "EarthSun.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "licence": A + "LICENSE-earth.txt", "zones": A + "zone-coords.tsv",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockWorld2034Test.kt",
    "jvm": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/EarthSunTest.kt",
    "table": C + "WorldTable.kt", "wtest": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/WorldClockTest.kt",
}
BINARIES = [A + "earth-day.jpg", A + "earth-night.jpg"]

def load(root):
    out = {}
    for k, p in FILES.items():
        out[k] = "\n".join(open(os.path.join(root, q), encoding="utf-8").read() for q in (p if isinstance(p, tuple) else (p,)))
    out["binaries"] = "\n".join(p for p in BINARIES if os.path.isfile(os.path.join(root, p)) and os.path.getsize(os.path.join(root, p)) > 50_000)
    return out

def code(t): return re.sub(r"//[^\n]*|/\*.*?\*/", "", t, flags=re.S)

def body(src, fun):
    mm = re.search(r"\n( *)(?:@Composable\n *)?(?:@RequiresApi\(\d+\)\n *)?(?:private |internal )?(?:fun|class) (?:\w+\.)?" + re.escape(fun) + r"\(", src)
    if not mm: return ""
    ind = len(mm.group(1)); i = mm.start() + 1
    j = mm.end()
    m = re.search(r"\n {0,%d}(?:@\w+[^\n]*\n *)?(?:private |internal |const |override )*(?:fun|object|class|val|var) " % ind, src[j:])
    return src[i: j + m.start()] if m else src[i:]

def need(where, text, tokens, what): return ["%s lacks %s: %s" % (where, what, t) for t in tokens if t not in text]

ITEM = 'item(key = "earth") { WorldEarth(zones, home, ref, cat, text, host.earth, onZones = { setZones(it) }) }'

def t1_under(f):
    w = code(f["world"]); ws = body(w, "WorldClockPage")
    bad = []
    if ITEM not in ws: bad.append("WorldClockScreen does not draw the map and globe item")
    else:
        if ws.find(ITEM) < ws.find("ClockTags.ADD_CITY"): bad.append("the map is not under the list (it comes before Add city)")
    if "fun setZones(z: List<String>) { host.setZones(z) }" not in ws: bad.append("the list's one zone writer is gone")
    if "override fun setZones(zones: List<String>) { ClockEngine.setZones(ctx, zones) }" not in w: bad.append("the phone no longer writes the list through ClockEngine")
    e = code(f["earth"])
    bad += need("WorldEarth", body(e, "WorldEarth"), ["val chosen = remember(home, zones) { (listOf(home) + zones).distinct() }",
        "val next = EarthSun.toggle(zones, p)", "if (next != zones) onZones(next)", "EarthGlobe(source, text, day, night, sun, ref, pins,", "DayNightMap(source, day, night, sun, ref, pins, catalogue.size,"], "a part")
    return bad

def t2_map(f):
    e = code(f["earth"]); m = body(e, "DayNightMap"); we = body(e, "WorldEarth")
    bad = need("DayNightMap", m, ["EarthSun.nightMask(w, h, sun)", "blendMode = BlendMode.DstIn", "c.saveLayer(", "EarthSun.toMap(sun.lat, sun.lon",
        "pin(measurer, Offset(x.toFloat(), y.toFloat()), pinLabel(c, ref), style)", "EarthTags.MAP", "aspectRatio(2f)"], "a map part")
    bad += need("WorldEarth", we, ["val sun = remember(minute) { EarthSun.subsolar(minute * ClockLogic.MINUTE_MS) }",
        "val pins = remember(chosen, cat, zoneTable) { chosen.mapNotNull { earthPin(it, cat, zoneTable) } }"], "the live sun / pins")
    bad += need("pinLabel", body(e, "pinLabel"), ["c.name + \" \" + WorldTable.hhmm(t.hour * 60 + t.minute)"], "the local time")
    return bad

def t3_tap(f):
    e = code(f["earth"]); we = body(e, "WorldEarth"); m = body(e, "DayNightMap")
    bad = need("WorldEarth", we, ["EarthSun.pick(removable, catalogue, chosen, x, y, w, h, radius)", "val removable = remember(pins, zones) { pins.filter { it.zone in zones } }",
        'is EarthSun.Pick.Add -> added.replace("%1\\$s", p.city.name)', 'is EarthSun.Pick.Remove -> removed.replace("%1\\$s", p.city.name)', "EarthTags.PICKED"], "a tap part")
    bad += need("DayNightMap", m, ["detectTapGestures { o -> tap(o.x.toDouble(), o.y.toDouble(), size.width.toDouble(), size.height.toDouble(), radius) }"], "the tap")
    bad += need("earthCatalogue", body(e, "earthCatalogue"), ["if (places.isNotEmpty()) places.map { EarthSun.City(it.zone, it.name, it.lat, it.lon) }",
        "else zoneTable.map { (z, p) -> EarthSun.City(z, ClockLogic.city(z), p.lat, p.lon) }"], "a source")
    s = code(f["sun"])
    bad += need("EarthSun.pick", body(s, "pick"), ["val pin = nearest(pinned, x, y, w, h, radius)",
        "if (pin != null && (near == null || pin.second <= near.second)) return Pick.Remove(pin.first)",
        "return if (c.zone in chosen) Pick.Already(c) else Pick.Add(c)"], "a rule")
    return bad

def t4_globe(f):
    e = code(f["earth"]); g = body(e, "EarthGlobe"); sh = body(e, "GlobeShader")
    bad = need("AndroidEarth", e, ["Build.VERSION.SDK_INT < 33) return null", "return runCatching { GlobeShader(day.asAndroidBitmap(), night.asAndroidBitmap()) }.getOrNull()",
                              ], "the GPU path")
    bad += need("EarthGlobe", g, [
        "EarthSun.renderGlobe(n, cpuDay, 512, 256, cpuNight, 512, 256,", "detectDragGestures(", "yaw.animateDecay(", "Brush.radialGradient(",
        "EarthSun.project(p.lat, p.lon, yaw.value.toDouble(), pitch.value.toDouble())", "if (v[2] > 0.05)", "EarthTags.SPIN", "EarthTags.GLOBE",
        "if (gpu != null) {", "source.globe(day, night)", "yaw.snapTo(yaw.value - (t - last) / 1e9f * 6f)"], "a globe part")
    bad += need("GlobeShader", sh, ["RuntimeShader(GLOBE_AGSL)", 'setInputShader("day"', 'setInputShader("night"', 'setFloatUniform("sun"'], "a shader part")
    if "@RequiresApi(33)\nprivate class GlobeShader" not in e: bad.append("the shader class is not marked @RequiresApi(33)")
    agsl = f["earth"][f["earth"].find("GLOBE_AGSL"):]
    bad += need("GLOBE_AGSL", agsl, ["float s = dot(n, sun);", "half4 nc = night.eval(", "half4 dc = day.eval(", "float rim = pow(1.0 - z, 3.0);"], "a shader line")
    return bad

NEW_STRINGS = ["clock_earth_map_title", "clock_earth_map_hint", "clock_earth_added", "clock_earth_removed", "clock_earth_already",
               "clock_earth_globe_title", "clock_earth_globe_hint", "clock_earth_auto_rotate"]

def t5_assets(f):
    bad = []
    for b in BINARIES:
        if b not in f["binaries"]: bad.append("%s is missing or too small" % b)
    lic = f["licence"]
    bad += need("LICENSE-earth.txt", lic, ["earth-day.jpg", "earth-night.jpg", "zone-coords.tsv", "All of it is public domain."], "a record")
    rows = [l for l in f["zones"].splitlines() if l and not l.startswith("#")]
    if len(rows) < 300: bad.append("the zone table has %d rows" % len(rows))
    if "Asia/Tokyo\t35.65\t139.74" not in f["zones"]: bad.append("the zone table lacks Tokyo's coordinates")
    for lang in ("strings", "strings_es"):
        bad += ["%s lacks %s" % (FILES[lang], n) for n in NEW_STRINGS if '<string name="%s">' % n not in f[lang]]
    es = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings_es"])); en = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings"]))
    same = [n for n in NEW_STRINGS if es.get(n) == en.get(n)]
    if same: bad.append("not translated in values-es: %s" % ", ".join(same))
    bad += need("ClockWorld2034Test", f["robo"], ["@RunWith(RobolectricTestRunner::class)", "EarthTags.MAP", "performTouchInput", "ClockEngine.load(app).zones",
        "EarthGlobeGpu.enabled = { false }", "ClockTags.row(\"Asia/Tokyo\")"], "a Robolectric check")
    bad += need("EarthSunTest", f["jvm"], ["EarthSun.subsolar(", "EarthSun.pick(", "EarthSun.toggle(", "EarthSun.renderGlobe(", "EarthSun.nightMask("], "a JVM check")
    if 'contentDescription = "World map' not in f["earth"]: bad.append("the map has no description")
    return bad

ROWS = "WorldTable.rows(home, zones, ref, coords = { z -> WorldTable.coords(z, { cat?.at(it)?.let { p -> WorldTable.LatLon(p.lat, p.lon) } }, zoneTable) })"

def t6_row_sun(f):
    # follow-up: a row's day bar uses the point the map pins (host place, else the bundled zone table), the 06-18 h
    # estimate only when neither has the zone
    ws = body(code(f["world"]), "WorldClockPage")
    bad = need("WorldClockScreen", ws, [ROWS, 'val zoneTable = rememberLoaded("clock-zone-coords") { host.earth.zones().takeIf { it.isNotEmpty() } } ?: emptyMap()',
        "val rows = remember(home, zones, ref / ClockLogic.MINUTE_MS, cat, zoneTable) {"], "the row's coordinates")
    bad += need("WorldTable.coords", f["table"], ["fun coords(zone: String, host: (String) -> LatLon?, table: Map<String, LatLon>): LatLon? = host(zone) ?: table[zone]"], "the rule")
    bad += need("ClockWorld2034Test", f["robo"], ['onAllNodesWithText("Daylight estimated", substring = true).assertCountEquals(0)', 'onNodeWithText("Sunrise 06:3", substring = true)'], "a row check")
    bad += need("WorldClockTest", f["wtest"], ["WorldTable.coords(z, { null }, table)", "assertEquals(WorldTable.Sky.ESTIMATED, rows[2].bar.sky)"], "a JVM check")
    return bad

# #2490 the page before the move (ui/WorldClock.kt and ui/WorldEarth.kt): every word, test tag and control it had
OLD_STRINGS = ["reference", "live", "now", "tomorrow", "yesterday", "default_city", "add_city", "change_default", "search_city", "ok", "cancel",
               "pick_time", "polar_day", "polar_night", "sun_estimated", "sun", "earth_map_title", "earth_map_hint", "earth_added", "earth_removed",
               "earth_already", "earth_globe_title", "earth_globe_hint", "earth_auto_rotate"]
OLD_PAGE_TAGS = ["ClockTags.WORLD", "ClockTags.WORLD_DIAL", "ClockTags.REF_DATE", "ClockTags.REF_TIME", "ClockTags.REF_NOW", "ClockTags.row(",
                 "ClockTags.EDIT_DEFAULT", "ClockTags.setDefault(", "ClockTags.bar(", "ClockTags.ADD_CITY", "CITY_LIST_TAG", "EarthTags.SECTION",
                 "EarthTags.MAP", "EarthTags.PICKED", "EarthTags.GLOBE", "EarthTags.SPIN"]
OLD_CONTROLS = ["AnalogDial(", "DatePickerDialog(", "DatePicker(state)", "TimeInput(state)", "ZonePicker(", "DayBar(", "OutlinedTextField(", "FilterChip(",
                'Text("☆")', 'Text("✎")', 'Text("↑")', 'Text("↓")', 'Text("✕")', "☀ day", "☾ night", "host.map?.let", "detectTapGestures", "detectDragGestures"]

def t7_parity(f):
    page = code(f["world"]) + code(f["earth"]); words = page[page.find("class WorldText("):]
    bad = ["the phone no longer hands over R.string.clock_%s" % n for n in OLD_STRINGS if "R.string.clock_%s)" % n not in page]
    bad += ["the browser's words lack clock_%s" % n for n in OLD_STRINGS if 's("clock_%s")' % n not in words]
    bad += need("the page", page, OLD_PAGE_TAGS, "a test tag") + need("the page", page, OLD_CONTROLS, "a control")
    return bad

TESTS = [("t7_parity", t7_parity), ("t1_under_the_list", t1_under), ("t2_day_night_map", t2_map), ("t3_tap_to_pin", t3_tap), ("t4_globe", t4_globe), ("t5_offline_assets", t5_assets),
         ("t6_row_sun", t6_row_sun)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-no-earth-item", "t1_under_the_list", "world", ITEM, "item { }"),
    ("m21-no-date-input", "t7_parity", "world", "TimeInput(state)", "Unit"),
    ("m2-map-writes-nothing", "t1_under_the_list", "earth", "if (next != zones) onZones(next)", "Unit"),
    ("m3-home-not-chosen", "t1_under_the_list", "earth", "val chosen = remember(home, zones) { (listOf(home) + zones).distinct() }", "val chosen = remember(home, zones) { zones }"),
    ("m4-no-night-mask", "t2_day_night_map", "earth", "blendMode = BlendMode.DstIn", "blendMode = BlendMode.SrcOver"),
    ("m5-sun-frozen", "t2_day_night_map", "earth", "val sun = remember(minute) { EarthSun.subsolar(minute * ClockLogic.MINUTE_MS) }", "val sun = remember { EarthSun.subsolar(0L) }"),
    ("m6-pin-without-time", "t2_day_night_map", "earth", 'return c.name + " " + WorldTable.hhmm(t.hour * 60 + t.minute)', "return c.name"),
    ("m7-tap-ignored", "t3_tap_to_pin", "earth", "detectTapGestures { o -> tap(o.x.toDouble(), o.y.toDouble(), size.width.toDouble(), size.height.toDouble(), radius) }", "detectTapGestures { }"),
    ("m8-pins-never-removed", "t3_tap_to_pin", "sun", "        if (pin != null && (near == null || pin.second <= near.second)) return Pick.Remove(pin.first)\n", ""),
    ("m9-no-confirmation", "t3_tap_to_pin", "earth", 'is EarthSun.Pick.Add -> added.replace("%1\\$s", p.city.name)', "is EarthSun.Pick.Add -> null"),
    ("m10-no-zone-table", "t3_tap_to_pin", "earth", "else zoneTable.map { (z, p) -> EarthSun.City(z, ClockLogic.city(z), p.lat, p.lon) }", "else emptyList()"),
    ("m11-no-cpu-fallback", "t4_globe", "earth", "EarthSun.renderGlobe(n, cpuDay, 512, 256, cpuNight, 512, 256,", "IntArray(n * n).takeIf { false } ?: EarthSun.renderGlobe(0, cpuDay, 512, 256, cpuNight, 512, 256,"),
    ("m12-no-atmosphere", "t4_globe", "earth", "Brush.radialGradient(", "Brush.linearGradient("),
    ("m13-far-side-pins", "t4_globe", "earth", "if (v[2] > 0.05)", "if (true)"),
    ("m14-shader-unguarded", "t4_globe", "earth", "@RequiresApi(33)\nprivate class GlobeShader", "private class GlobeShader"),
    ("m15-no-licence", "t5_offline_assets", "licence", "All of it is public domain.", "All rights reserved."),
    ("m16-spanish-missing", "t5_offline_assets", "strings_es", '    <string name="clock_earth_auto_rotate">Girar solo</string>\n', ""),
    ("m18-spins-backwards", "t4_globe", "earth", "yaw.snapTo(yaw.value - (t - last) / 1e9f * 6f)", "yaw.snapTo(yaw.value + (t - last) / 1e9f * 6f)"),
    ("m17-textures-gone", "t5_offline_assets", "binaries", A + "earth-night.jpg", ""),
    ("m19-rows-host-only", "t6_row_sun", "world", ROWS, "WorldTable.rows(home, zones, ref, coords = { z -> cat?.at(z)?.let { WorldTable.LatLon(it.lat, it.lon) } })"),
    ("m20-rows-ignore-table-update", "t6_row_sun", "world", "val rows = remember(home, zones, ref / ClockLogic.MINUTE_MS, cat, zoneTable) {", "val rows = remember(home, zones, ref / ClockLogic.MINUTE_MS, cat) {"),
]

def run(f): return {n: fn(f) for n, fn in TESTS}

base = load(ROOT); results = run(base); fails = 0; cases = []
for n, r in results.items():
    print(("ok   " if not r else "FAIL ") + n + ("" if not r else ": " + "; ".join(r)))
    fails += bool(r); cases.append(("tests", n, "; ".join(r) or None))
for name, target, key, old, new in MUTATIONS:
    f = dict(base)
    if old not in f[key]:
        msg = "mutation text not found in %s (tester out of date)" % str(FILES.get(key, key)); print("FAIL " + name + ": " + msg); fails += 1
        cases.append(("mutations", name, msg)); continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    msg = None if target in red else "mutation did not turn %s red (red: %s)" % (target, red)
    print(("ok   " if not msg else "FAIL ") + name + " turns " + target + " red" + ("" if not msg else " -- " + msg))
    fails += bool(msg); cases.append(("mutations", name, msg))
if JUNIT:
    with open(JUNIT, "w", encoding="utf-8") as h:
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2034" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
