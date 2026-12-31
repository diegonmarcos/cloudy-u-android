#!/usr/bin/env bash
# #2054 Cloud Tasks Clock: the subpage bar moves to the top (the fleet's NavBarTopSecondRow, declared in Cloud Tasks'
# build.json like every app's subpages, World clock, Alarms, then the island's order), alarm modes (Sound, Vibration, Hybrid),
# the sound always fades in (3b), alarm titles everywhere (5) and Do Not Disturb entries (6). Seven source tests over the
# Android wiring, each with mutations on a scratch copy that must turn it red. The rules are JVM-tested with planted mutants
# (AlarmModeTest, DndEntryTest: test-clock-1970.yml jvm job); the behaviour runs on Android in Cloud Tasks'
# ClockModes2054Test (Robolectric, every Ship Cloud Tasks).
#   t1_ring_modes        the service runs the alarm's RingRun: vibration and sound when its mode says, stopped on every end
#   t2_fade_in_no_stream the fade-in is the player's gain (set before the first sample), never a stream's volume: the only
#                        stream write is the Volume Down undo, so a ramp step can never read as a Volume Down
#   t3_mode_everywhere   the editor picks mode, maximum and DND action and saves them; the row, the card, the ring screen and
#                        the report show the mode; the report records when the sound started
#   t4_titles            the title is edited, stored, and shown on the row, the card, the ring screen and the report
#   t5_dnd_entries       a DND entry fires through ClockDnd (access checked, alarms let through, filter set, a note posted);
#                        the Alarms page shows the real access and asks for it through libs:perms; the grant is declared
#   t6_top_bar           Cloud Tasks declares the Clock pages in ClockSubpages.BAR order and draws them with
#                        NavBarTopSecondRow; FullClock draws the page picked with no island; old ids still land
#   t7_proofs_wired      strings in values and values-es, the Robolectric suite, the JVM suites, the emulator walk's scenes
# Usage: clock-2054.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(cd "$here/../../../.." && pwd)" JUNIT_OUT="${JUNIT_OUT:-}"
exec python3 -I - <<'PY'
import json, os, re, sys
from xml.sax.saxutils import quoteattr

ROOT, JUNIT = os.environ["ROOT"], os.environ.get("JUNIT_OUT", "")
LIB = "ab_cloud-libs-shared/libs/clock-tools/"
K = LIB + "src/main/java/com/diegonmarcos/clocktools/"
C = LIB + "core/src/commonMain/kotlin/com/diegonmarcos/clocktools/"
T = "ac_cloud-tasks/app/src/main/java/com/diegonmarcos/cloudagenda/"
SHARED = "ac_cloud-tasks/app/src/commonMain/kotlin/com/diegonmarcos/cloudagenda/"
FILES = {
    "service": K + "ClockService.kt", "engine": K + "ClockEngine.kt", "ring": K + "RingActivity.kt", "dnd": K + "ClockDnd.kt",
    "reports": K + "ClockRingReports.kt", "screens": K + "ui/ClockScreens.kt", "world": K + "ui/WorldClock.kt",
    "manifest": LIB + "src/main/AndroidManifest.xml", "model": C + "ClockModel.kt", "subpages": C + "ClockSubpages.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "tasks_json": "ac_cloud-tasks/build.json", "calc_json": "ac_cloud-calc/build.json", "tasks_app": SHARED + "ui/TasksApp.kt", "tasks_nav": SHARED + "ui/Nav.kt", "tasks_seam": T + "ui/PlatformAndroid.kt",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockModes2054Test.kt",
    "jvm_modes": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/AlarmModeTest.kt",
    "jvm_dnd": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/DndEntryTest.kt",
    "walk": LIB + "test/clock-2054-walk.sh",
}

def load(root):
    out = {}
    for k, p in FILES.items():
        with open(os.path.join(root, p), encoding="utf-8") as h: out[k] = h.read()
    return out

def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)

MODS = r"(?:(?:private|internal|override|public|open) )*"

def body(src, fun):
    """The text of member or top-level function [fun]: from its `fun` to the next declaration at the same or a lower indent."""
    mm = re.search(r"\n( *)(?:@Composable\n *)?" + MODS + r"fun (?:\w+\.)?" + re.escape(fun) + r"\(", src)
    if not mm: return ""
    ind = len(mm.group(1)); i = mm.start() + 1
    j = mm.end()
    m = re.search(r"\n {0,%d}(?:@\w+[^\n]*\n *)?(?:private |internal |const |override |companion )*(?:fun|object|class|val|var) " % ind, src[j:])
    return src[i: j + m.start()] if m else src[i:]

def need(where, text, tokens, what): return ["%s lacks %s: %s" % (where, what, t) for t in tokens if t not in text]

def t1_modes(f):
    s = code(f["service"])
    bad = need("ClockService.ring", body(s, "ring"), ["run = RingRun(alarm, top.since.takeIf { it > 0 } ?: ClockEngine.now())", "tick()"], "the alarm's run")
    tk = body(s, "tick")
    bad += need("ClockService.tick", tk, ["val o = r.tick(now)", "if (o.vibrate && !vibrating) vibrate(vibrationId)", "if (o.sound) {", "if (!soundTried) {",
        "player = play(ringSound, o.level) ?: play(\"\", o.level)", "r.next(now)?.let { at -> main.postDelayed(tickRun, (at - now).coerceAtLeast(1)) }"], "a step")
    if "play(" in body(s, "ring").split("if (alarm == null)")[0]: bad.append("an alarm's sound is started before its mode is read")
    q = body(s, "quiet")
    bad += need("ClockService.quiet", q, ["main.removeCallbacks(tickRun)", "run?.stop(ClockEngine.now())", "run = null", "soundTried = false"], "the end of the run")
    return bad

def t2_fade(f):
    s = code(f["service"])
    bad = need("ClockService.play", body(s, "play"), ["setVolume(gain, gain)\n            start()"], "the gain before the first sample")
    bad += need("ClockService.tick", body(s, "tick"), ["p.setVolume(o.level, o.level)"], "the ramp on the player's gain")
    writes = re.findall(r"\b(setStreamVolume|adjustStreamVolume|adjustVolume|adjustSuggestedStreamVolume|setStreamMute)\(", s)
    if len(writes) != 1: bad.append("ClockService writes a stream volume %d times (only the Volume Down undo may)" % len(writes))
    if "setStreamVolume(" not in body(s, "volumeChanged"): bad.append("the one stream write is not the Volume Down undo")
    for fn in ("tick", "ring", "play"):
        if re.search(r"StreamVolume|adjustVolume", body(s, fn)): bad.append("%s moves a stream: a ramp step would read as a key press" % fn)
    return bad

def t3_mode(f):
    scr, s, ring, rp, m = code(f["screens"]), code(f["service"]), code(f["ring"]), code(f["reports"]), code(f["model"])
    ed = body(scr, "AlarmEditor")
    # #2056 the mode is three switch rows (exactly one on) instead of a picker row; a DND entry has its own editor (DndEditor)
    bad = need("AlarmEditor", ed, ["ClockTags.modeRow(m.id)", "ClockTags.ROW_VOLUME", "AlarmMode.entries.forEach", "AlarmMode.toggled(mode, m, on)",
        "mode = mode, volume = RingPlan.volumeOf(volume),", '"volume" -> ChoiceDialog('], "a part")
    bad += need("DndEditor", body(scr, "DndEditor"), ["dnd = DndAction.ON", "ClockTags.DND_SAVE"], "a part")
    bad += need("AlarmsScreen row", body(scr, "AlarmsScreen"), ["DndAction.NONE -> ClockNotifications.modeText(ctx, a)", "ClockTags.alarmDetail(a.id)"], "the mode on the row")
    bad += need("ClockNotifications.ringText", body(s, "ringRows"), ["parts += modeText(ctx, alarm, since)"], "the mode on the card")
    bad += need("RingScreen", body(ring, "RingScreen"), ["ClockNotifications.modeText(ctx, alarm, r.since)", "RING_MODE_TAG"], "the mode on the ring screen")
    bad += need("RingReportCard", body(scr, "RingReportCard"), ["R.string.clock_ring_report_mode, modeName(r.mode)", "r.soundAt", "r.volumeMax"], "the mode in the report")
    bad += need("ClockRingReports.begin", body(rp, "begin"), ["mode = alarm?.mode?.id.orEmpty(), volumeMax = alarm?.volume ?: 0"], "the mode recorded")
    bad += need("ClockService.tick", body(s, "tick"), ["ClockRingReports.soundStarted(this, key, r.since, r.soundAt)"], "the sound's start recorded")
    bad += need("ClockCodec", m, ['.put("mode", a.mode.id).put("volume", a.volume).put("dnd", a.dnd.id)'], "the stored mode (backup / export)")
    return bad

def t4_titles(f):
    scr, s, ring, rp, m = code(f["screens"]), code(f["service"]), code(f["ring"]), code(f["reports"]), code(f["model"])
    bad = need("AlarmEditor", body(scr, "AlarmEditor"), ["BasicTextField(label, { label = it }", "label = label.trim()"], "the title field")
    # #2056 the title is its own line on the row, and "Alarm 07:30" for an alarm stored without one (AlarmTitle)
    bad += need("AlarmsScreen row", body(scr, "AlarmsScreen"), ["AlarmTitle.of(a, stringResource(", "ClockTags.alarmTitle(a.id)"], "the title on the row")
    bad += need("ClockNotifications.ongoing", body(s, "ongoing"), [".setContentTitle(alarm?.let { AlarmTitle.of(it, ctx.getString(R.string.clock_alarm)) }"], "the title on the card")
    bad += need("RingScreen", body(ring, "RingScreen"), ["r.label.ifBlank {", "testTag(RING_TITLE_TAG)"], "the title on the ring screen")
    bad += need("ClockRingReports.begin", body(rp, "begin"), ["label = alarm?.let { AlarmTitle.of(it, ctx.getString(R.string.clock_alarm)) } ?: ring.label"], "the title in the report")
    bad += need("RingReportCard", body(scr, "RingReportCard"), ["R.string.clock_ring_report_when, r.label.ifBlank {"], "the title on the report card")
    bad += need("ClockCodec", m, ['.put("label", a.label)', 'a.optString("label")'], "the stored title")
    return bad

def t5_dnd(f):
    e, d, scr, s, man = code(f["engine"]), code(f["dnd"]), code(f["screens"]), code(f["service"]), f["manifest"]
    bad = need("ClockEngine.fire", body(e, "fire"), ["ClockLogic.Effect.DND_ON, ClockLogic.Effect.DND_OFF -> ClockDnd.fire("], "the DND entry")
    fi = body(d, "fire")
    bad += need("ClockDnd.fire", fi, ["DndRule.outcome(action, granted(ctx))", "if (outcome == DndRule.Outcome.APPLIED)",
        "DndRule.categoriesAfter(action, p.priorityCategories)", "DndRule.filterFor(action)?.let { nm.setInterruptionFilter(it) }",
        "ClockNotifications.dndNote(ctx, id, action, label, outcome)"], "a step")
    bad += need("ClockNotifications.dndNote", body(s, "dndNote"), ["R.string.clock_dnd_no_access", "notify(DND_TAG, id.toInt(), n)"], "the note")
    a = body(scr, "AlarmsScreen")
    bad += need("AlarmsScreen", a, ["DndAccessCard(dndGranted, dndFilter)", "ClockDnd.granted(ctx)", "rememberPermsResumes()",
        'PermsLink.open(ctx, "clock", listOf(ClockDnd.PERM))', "ClockTags.ADD_DND", "R.string.clock_dnd_needs_access"], "the access")
    if "ACCESS_NOTIFICATION_POLICY" not in man: bad.append("the manifest does not ask for ACCESS_NOTIFICATION_POLICY")
    for k in ("tasks_json", "calc_json"):
        if "dnd_access" not in json.loads(f[k]).get("perms", {}).get("needs", []): bad.append("%s does not declare dnd_access" % FILES[k])
    if "NOTIFICATION_POLICY_ACCESS_SETTINGS" in d + scr: bad.append("the clock opens the access screen itself (libs:perms is the one place that asks)")
    return bad

def t6_bar(f):
    bad = []
    tasks = json.loads(f["tasks_json"])["ui"]
    sec = next((s for s in tasks["sections"] if s["id"] == "clock"), {})
    m = re.search(r'BAR: List<String> = listOf\("world", "alarms"\) \+ ClockLook\.islandOrder\(IDS\)\.filter \{ it != "world" && it != "alarms" \}', code(f["subpages"]))
    if not m: bad.append("ClockSubpages.BAR is not World clock, Alarms, then the island's order")
    want = ["world", "alarms", "stopwatch", "timers", "interval", "bedtime", "pomodoro"]
    if [p["id"] for p in sec.get("pages", [])] != want: bad.append("Cloud Tasks' Clock pages are %s, not %s" % ([p["id"] for p in sec.get("pages", [])], want))
    if any(not p.get("icon") or not p.get("label") for p in sec.get("pages", [])): bad.append("a Clock page has no label or icon")
    app = code(f["tasks_app"])
    if "Ids.CLOCK -> platformFullClock(when (page)" not in app or "clocktools.ui.FullClock(modifier, page = page)" not in code(f["tasks_seam"]): bad.append("Cloud Tasks does not hand FullClock the page its top bar picked")
    if "NavBarTopSecondRow(" not in app or "if (pages.size > 1)" not in app: bad.append("the shell does not draw the section's pages as the top subpage bar")
    if "go(Ids.CLOCK, platformClockSubpage(link))" not in app or "ClockSubpages.resolve(id)" not in code(f["tasks_seam"]): bad.append("a Clock link no longer lands on its page")
    full = body(code(f["world"]), "FullClock")
    if "if (page == null) androidx.compose.foundation.layout.BoxWithConstraints(" not in full: bad.append("FullClock still draws its island under the top bar")
    if "ClockSubpages.resolve(p)" not in full: bad.append("FullClock does not resolve an old page id")
    al = tasks.get("route_aliases", {})
    for old in ("tasks/clock", "clock/clock", "clock/worldclock"):
        if al.get(old) != ["clock", "world"]: bad.append("route %s no longer lands on the World clock" % old)
    nav = code(f["tasks_nav"])
    for old in ('"tasks/clock" to (CLOCK to PAGE_CLOCK_WORLD)', '"clock/clock" to (CLOCK to PAGE_CLOCK_WORLD)'):
        if old not in nav: bad.append("Ids.ALIASES lost " + old)
    return bad

STRINGS = ["clock_mode_row", "clock_mode_sound", "clock_mode_vibration", "clock_mode_hybrid", "clock_mode_hybrid_at", "clock_mode_sound_doc",
           "clock_mode_vibration_doc", "clock_mode_hybrid_doc", "clock_volume_row", "clock_volume_value", "clock_dnd_row", "clock_dnd_none",
           "clock_dnd_on", "clock_dnd_off", "clock_dnd_on_short", "clock_dnd_off_short", "clock_dnd_turned_on", "clock_dnd_turned_off",
           "clock_dnd_no_access", "clock_dnd_entry", "clock_add_dnd", "clock_dnd_access", "clock_dnd_access_granted", "clock_dnd_access_missing",
           "clock_dnd_state_on", "clock_dnd_state_off", "clock_dnd_needs_access", "clock_ring_report_mode", "clock_report_no_sound", "clock_alarm_title"]

def t7_proofs(f):
    bad = []
    for k in ("strings", "strings_es"):
        for n in STRINGS:
            if 'name="%s"' % n not in f[k]: bad.append("%s lacks %s" % (FILES[k], n))
    robo = f["robo"]
    for t in ("Hybrid vibrates first and its sound joins at exactly 60 s", "a Hybrid ring stopped before 60 s never plays a sound",
              "a Hybrid ring snoozed before 60 s never plays a sound", "Vibration only vibrates, never a sound",
              "the ramp is never taken for a Volume Down", "Volume Down mid-ramp stops the sound at once", "a ringing alarm still rings",
              "without the access an entry changes nothing and says why", "the card and the ring screen show the title and the mode"):
        if t not in robo: bad.append("ClockModes2054Test lacks: " + t)
    for t in ("ends exactly at the alarm's maximum", "never plays a sound", "loads as Sound", "every old Clock id still resolves"):
        if t not in f["jvm_modes"]: bad.append("AlarmModeTest lacks: " + t)
    if "a ringing alarm still rings while Do Not Disturb is on" not in f["jvm_dnd"]: bad.append("DndEntryTest does not prove alarms ring under DND")
    w = f["walk"]
    for scene in ("2054-top-bar", "2054-mode-picker", "2054-hybrid-before-60s", "2054-hybrid-after-60s", "2054-titled-alarms", "2054-dnd-on"):
        if not re.search(r"\bshot %s\b" % re.escape(scene) + r"(?![\w-])", w): bad.append("the walk has no scene " + scene)
    return bad

TESTS = [("t1_ring_modes", t1_modes), ("t2_fade_in_no_stream", t2_fade), ("t3_mode_everywhere", t3_mode), ("t4_titles", t4_titles),
         ("t5_dnd_entries", t5_dnd), ("t6_top_bar", t6_bar), ("t7_proofs_wired", t7_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-no-run", "t1_ring_modes", "service", "        tick()\n    }\n", "    }\n"),
    ("m2-sound-ignores-mode", "t1_ring_modes", "service", "            if (!soundTried) {", "            if (false) {"),
    ("m3-run-outlives-stop", "t1_ring_modes", "service", "        run?.stop(ClockEngine.now())\n", ""),
    ("m4-tick-survives-stop", "t1_ring_modes", "service", "        main.removeCallbacks(tickRun)\n        run?.stop", "        run?.stop"),
    ("m5-starts-full", "t2_fade_in_no_stream", "service", "            setVolume(gain, gain)\n", ""),
    ("m6-ramp-on-the-stream", "t2_fade_in_no_stream", "service", "player?.let { p -> runCatching { p.setVolume(o.level, o.level) } }",
     "runCatching { getSystemService(AudioManager::class.java)?.setStreamVolume(AudioManager.STREAM_ALARM, (o.level * 7).toInt(), 0) }"),
    ("m7-no-ramp", "t2_fade_in_no_stream", "service", "player?.let { p -> runCatching { p.setVolume(o.level, o.level) } }", "Unit"),
    ("m8-editor-no-mode", "t3_mode_everywhere", "screens", "mode = mode, volume = RingPlan.volumeOf(volume),", "volume = RingPlan.volumeOf(volume),"),
    ("m9-card-no-mode", "t3_mode_everywhere", "service", "            parts += modeText(ctx, alarm, since)\n", ""),
    ("m10-report-no-mode", "t3_mode_everywhere", "reports", "mode = alarm?.mode?.id.orEmpty(), ", ""),
    ("m11-sound-start-unrecorded", "t3_mode_everywhere", "service", "ClockRingReports.soundStarted(this, key, r.since, r.soundAt)", "Unit"),
    ("m12-ring-screen-no-title", "t4_titles", "ring", ".testTag(RING_TITLE_TAG)", ""),
    ("m13-card-untitled", "t4_titles", "service", ".setContentTitle(alarm?.let { AlarmTitle.of(it, ctx.getString(R.string.clock_alarm)) }", ".setContentTitle(alarm?.let { it.label }"),
    ("m14-title-not-stored", "t4_titles", "model", '.put("label", a.label)', '.put("label", "")'),
    ("m15-dnd-not-fired", "t5_dnd_entries", "engine", "ClockLogic.Effect.DND_ON, ClockLogic.Effect.DND_OFF -> ClockDnd.fire(", "ClockLogic.Effect.DND_ON, ClockLogic.Effect.DND_OFF -> listOf("),
    ("m16-acts-without-access", "t5_dnd_entries", "dnd", "if (outcome == DndRule.Outcome.APPLIED)", "if (true)"),
    ("m17-alarms-blocked", "t5_dnd_entries", "dnd", "DndRule.categoriesAfter(action, p.priorityCategories)", "p.priorityCategories"),
    ("m18-no-note", "t5_dnd_entries", "dnd", "        ClockNotifications.dndNote(ctx, id, action, label, outcome)\n", ""),
    ("m19-access-hidden", "t5_dnd_entries", "screens", "        DndAccessCard(dndGranted, dndFilter) { askDnd() }\n", ""),
    ("m20-grant-undeclared", "t5_dnd_entries", "tasks_json", '"calendar_write",\n      "dnd_access"', '"calendar_write"'),
    ("m21-bar-not-declared", "t6_top_bar", "tasks_json", '"id": "alarms",\n            "label": "Alarms"', '"id": "alarmsx",\n            "label": "Alarms"'),
    ("m22-island-kept", "t6_top_bar", "world", "if (page == null) androidx.compose.foundation.layout.BoxWithConstraints(", "if (true) androidx.compose.foundation.layout.BoxWithConstraints("),
    ("m23-old-route-dead", "t6_top_bar", "tasks_json", '"tasks/clock": ["clock", "world"]', '"tasks/clock": ["clock", "clock"]'),
    ("m24-page-not-handed", "t6_top_bar", "tasks_app", "platformFullClock(when (page) {", "platformFullClock(initialTab(page) {"),
    ("m24b-seam-drops-the-page", "t6_top_bar", "tasks_seam", "FullClock(modifier, page = page)", "FullClock(modifier)"),
    ("m25-spanish-missing", "t7_proofs_wired", "strings_es", '    <string name="clock_mode_hybrid_doc">', '    <string name="x_clock_mode_hybrid_doc">'),
    ("m26-walk-no-hybrid-after", "t7_proofs_wired", "walk", "shot 2054-hybrid-after-60s", "shot 2054-hybrid-late"),
]

def run(f): return {n: fn(f) for n, fn in TESTS}

base = load(ROOT); results = run(base); fails = 0; cases = []
for n, r in results.items():
    print(("ok   " if not r else "FAIL ") + n + ("" if not r else ": " + "; ".join(r)))
    fails += bool(r); cases.append(("tests", n, "; ".join(r) or None))
for name, target, key, old, new in MUTATIONS:
    f = dict(base)
    if old not in f[key]:
        msg = "mutation text not found in %s (tester out of date)" % FILES[key]; print("FAIL " + name + ": " + msg); fails += 1
        cases.append(("mutations", name, msg)); continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    msg = None if target in red else "mutation did not turn %s red (red: %s)" % (target, red)
    print(("ok   " if not msg else "FAIL ") + name + " turns " + target + " red" + ("" if not msg else " -- " + msg))
    fails += bool(msg); cases.append(("mutations", name, msg))
if JUNIT:
    with open(JUNIT, "w", encoding="utf-8") as h:
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2054" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
