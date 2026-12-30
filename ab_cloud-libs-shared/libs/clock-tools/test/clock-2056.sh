#!/usr/bin/env bash
# #2056 (libs:clock-tools): seven source tests over the Android wiring, each with mutations on a scratch copy that must turn it
# red. The rules (DND ranges and their migration, titles, the mode rows, the report's first look) are JVM-tested in Clock2056Test
# with planted mutants (test-clock-1970.yml jvm job, range-* / migrate-* / next-range-* / title-* / toggle-* / look-*); the
# behaviour runs on Android in Cloud Tasks' ClockCard2056Test (Robolectric, every Ship Cloud Tasks).
#   t1_card_fallback   the phone's failure (the card handed to startForeground never listed, every grant given): a first look
#                      CHECK_FIRST_MS into the ring; missing and postable -> the card posted again on its own (RING_TAG) and the
#                      ring screen started directly; the card posted again leaves with its ring and with the service
#   t2_one_card        one visible ring card: while the card posted again is up the service's notification is minimal (quiet
#                      running channel, no ring mark, no full-screen intent); "posted" is the ring's mark on any notification
#   t3_report_look     the report keeps the look (first posted, posted again, listed notifications, foreground, screen woke,
#                      Do Not Disturb filter, Turn screen on) and shows it; TURN_SCREEN_ON in the manifest, read as an app-op
#   t4_perms_only      every grant in Configs > Perms: the Alarms page, the editors and the banners never ask (no
#                      rememberPermsAsk / raw ask / system grant page), they show the real state and link to PermsLink; the
#                      ring's ids (full_screen_intent, turn_screen_on) are in Tasks', Calc's and the SuperApp's perms.needs
#   t5_titles_modes    every alarm titled (prefilled "Alarm HH:MM", follows the wheels while default, required to save, on the
#                      row); the mode is three switch rows (AlarmMode.toggled), the sound choice and vibration pattern stay
#   t6_dnd_editor      a DND entry opens its own range editor (start / end wheels, days, title, on/off, its access and a link),
#                      saved as an ON entry with an end; the row reads "DND 22:00 to 07:00"; the end is planned and fired
#   t7_proofs_wired    strings in values and values-es, the Robolectric suite, the JVM suite and its mutants, the walk's scenes
# Usage: clock-2056.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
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
FILES = {
    "service": K + "ClockService.kt", "reports": K + "ClockRingReports.kt", "alerts": K + "ClockAlerts.kt", "engine": K + "ClockEngine.kt",
    "screens": K + "ui/ClockScreens.kt", "ring": K + "RingActivity.kt", "manifest": LIB + "src/main/AndroidManifest.xml",
    "logic": C + "ClockLogic.kt", "range": C + "DndRange.kt", "report": C + "RingReport.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "tasks_json": "ac_cloud-tasks/build.json", "calc_json": "ac_cloud-calc/build.json", "superapp_json": "aa_cloud-superapp/build.json",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockCard2056Test.kt",
    "jvm": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/Clock2056Test.kt",
    "jvm_job": ".github/workflows/test-clock-1970.yml",
    "walk": LIB + "test/clock-2056-walk.sh",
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

def t1_fallback(f):
    s = code(f["service"])
    bad = need("ClockService.reportRing", body(s, "reportRing"), ["main.postDelayed({ runCatching { firstLook(ring) } }, RingReport.CHECK_FIRST_MS)"], "the first look")
    fl = body(s, "firstLook")
    bad += need("ClockService.firstLook", fl, ["if (ClockEngine.load(this).ringing.lastOrNull()?.key != ring.key) return",
        "val shown = ClockRingReports.firstLook(this, ring.key, ring.since, fg)",
        "if (RingReport.repostNeeded(shown, s.notifications, s.channelImportance))", "fallbackRing = ring.key", "refresh()",
        "ClockRingReports.reposted(this, ring.key, ring.since)", "RingReport.startAfterLook(shown, attached, RingActivity.showing)",
        "startActivity(Intent(this, RingActivity::class.java)", "ClockRingReports.tried(this, ring.key)"], "a step")
    rf = body(s, "refresh")
    bad += need("ClockService.refresh", rf, ["if (fallbackRing != null && fallbackRing != ringNow) { ClockNotifications.cancelRingFallback(this); fallbackRing = null }",
        "if (fallback) ClockNotifications.ringFallback(this, card)"], "the card posted again")
    bad += need("ClockService.onDestroy", body(s, "onDestroy"), ["ClockNotifications.cancelRingFallback(this)"], "the card leaving with the service")
    bad += need("ClockNotifications.ringFallback", body(s, "ringFallback"), ["notify(RING_TAG, ONGOING_ID, card)"], "the ordinary notify path")
    bad += need("ClockNotifications.cancelRingFallback", body(s, "cancelRingFallback"), ["cancel(RING_TAG, ONGOING_ID)"], "the cancel")
    return bad

def t2_one(f):
    s = code(f["service"])
    rf = body(s, "refresh")
    bad = need("ClockService.refresh", rf, ["if (fallback) ClockNotifications.ringService(this, d) else card"], "the minimal service notification")
    rs = body(s, "ringService")
    bad += need("ClockNotifications.ringService", rs, ["base(ctx, CH_RUNNING, \"alarms\")", "R.string.clock_ring_service_text"], "a quiet card")
    for t in ["AlarmAlert.MARK", "setFullScreenIntent", "CH_RING", "addAction"]:
        if t in rs: bad.append("the service's notification while the card is posted again carries %s (a second ring card)" % t)
    po = body(code(f["reports"]), "posted")
    bad += need("ClockRingReports.posted", po, ["nm.activeNotifications.any { it.notification.extras.getString(AlarmAlert.MARK) == key }"], "the mark on any card")
    return bad

def t3_report(f):
    rp, sc, al, rep = code(f["reports"]), code(f["screens"]), code(f["alerts"]), code(f["report"])
    bad = need("ClockRingReports.begin", body(rp, "begin"), ["zen = runCatching { ctx.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter }",
        "turnScreenOn = ClockAlerts.canTurnScreenOn(ctx)"], "a field")
    bad += need("ClockRingReports.firstLook", body(rp, "firstLook"), ["firstPosted = shown, listed = listed(ctx), foreground = foreground, screenWoke = woke"], "the look")
    bad += need("ClockRingReports.listed", body(rp, "listed"), ["FLAG_FOREGROUND_SERVICE", "fullScreenIntent != null", "AlarmAlert.MARK", "${sb.id}/${sb.tag ?: \"-\"}/${n.channelId}/$flags"], "a part")
    bad += need("RingReportCard", body(sc, "RingReportCard"), ["RingReport.Step.CARD_REPOSTED -> R.string.clock_step_card_reposted",
        "R.string.clock_ring_report_first_look, yn(r.firstPosted), yn(r.reposted), yn(r.foreground)",
        "R.string.clock_ring_report_screen_on, yn(r.turnScreenOn), yn(r.screenWoke), r.zen", "R.string.clock_ring_report_listed"], "a line")
    bad += need("ClockAlerts.canTurnScreenOn", al, ["Build.VERSION.SDK_INT < 34 || runCatching", "unsafeCheckOpNoThrow(TURN_SCREEN_ON_OP",
        'const val TURN_SCREEN_ON_OP = "android:turn_screen_on"'], "the live read")
    if '<uses-permission android:name="android.permission.TURN_SCREEN_ON" />' not in f["manifest"]: bad.append("the manifest does not declare TURN_SCREEN_ON")
    bad += need("RingReport", rep, ['.put("first_posted", firstPosted).put("reposted", reposted).put("listed", listed)'], "the log line's fields")
    return bad

ASKS = ("rememberPermsAsk", "rememberRawPermAsk", "askNotifications(", "fullScreenSettings(", "firstFullScreenAsk(", "NOTIFICATION_POLICY_ACCESS_SETTINGS",
        "ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT", "RequestPermission")

def t4_perms(f):
    sc, al = code(f["screens"]), code(f["alerts"])
    bad = []
    for fn in ("AlarmsScreen", "AlarmEditor", "DndEditor", "PermissionBanners", "Banner", "DndAccessCard"):
        b = body(sc, fn)
        if not b: bad.append("%s is gone" % fn); continue
        bad += ["%s asks for a grant itself (only Configs > Perms may): %s" % (fn, t) for t in ASKS if t in b]
    bad += need("PermissionBanners", body(sc, "PermissionBanners"), ['val perms = { PermsLink.open(ctx, "clock", ClockAlerts.RING_PERMS) }',
        "val screenOn = remember(resumes) { ClockAlerts.canTurnScreenOn(ctx) }",
        "if (!screenOn) Banner(stringResource(R.string.clock_turn_screen_on_off), ClockTags.BANNER_TURN_SCREEN_ON) { perms() }"], "a status or its link")
    bad += need("Banner", body(sc, "Banner"), ["action: String = stringResource(R.string.clock_open_perms)"], "the link")
    bad += need("AlarmsScreen", body(sc, "AlarmsScreen"), ['val askDnd = { PermsLink.open(ctx, "clock", listOf(ClockDnd.PERM)) }'], "the DND link")
    bad += need("DndAccessCard", body(sc, "DndAccessCard"), ["ClockTags.DND_PERMS_LINK", "R.string.clock_open_perms"], "the DND link")
    bad += need("AlarmEditor", body(sc, "AlarmEditor"), ['if (on && !ClockCalendarProvider.granted(ctx)) PermsLink.open(ctx, "clock", ClockCalendarProvider.PERMS)'], "the calendar link")
    if 'listOf("notifications", "exact_alarm", "full_screen_intent", "turn_screen_on")' not in al: bad.append("ClockAlerts.RING_PERMS lost a ring grant")
    for k in ("tasks_json", "calc_json", "superapp_json"):
        needs = json.loads(f[k]).get("perms", {}).get("needs", [])
        bad += ["%s perms.needs lacks %s" % (FILES[k], i) for i in ("notifications", "exact_alarm", "dnd_access", "full_screen_intent", "turn_screen_on") if i not in needs]
    return bad

def t5_titles(f):
    sc, s, rg = code(f["screens"]), code(f["service"]), code(f["ring"])
    ed = body(sc, "AlarmEditor")
    bad = need("AlarmEditor", ed, ["mutableStateOf(initial.label.ifBlank { AlarmTitle.default(alarmWord, initial.minuteOfDay) })",
        "label = AlarmTitle.follow(label, alarmWord, titleFor, m)", "val titleOk = AlarmTitle.valid(label)", ".clickable(enabled = titleOk)",
        "ClockTags.ALARM_NAME_ERROR", "AlarmMode.entries.forEach", "AlarmMode.toggled(mode, m, on)", "ClockTags.modeRow(m.id)",
        "ClockTags.ROW_SOUND", "ClockTags.ROW_VIBRATION", "R.string.clock_sound_row", "R.string.clock_mode_row_hybrid"], "a part")
    if "ClockTags.ROW_MODE" in ed: bad.append("the Ring mode picker row is back")
    bad += need("modeRowDetail", body(sc, "modeRowDetail"), ["AlarmMode.HYBRID -> R.string.clock_mode_row_hybrid_doc"], "the Hybrid subtitle")
    bad += need("AlarmsScreen row", body(sc, "AlarmsScreen"), ["AlarmTitle.of(a, stringResource(", "ClockTags.alarmTitle(a.id)"], "the title line")
    bad += need("RingScreen", body(rg, "RingScreen"), ["AlarmTitle.of(it, stringResource(R.string.clock_alarm))"], "the title")
    bad += need("ClockNotifications.alarmCards", body(s, "alarmCards"), [".setContentTitle(AlarmTitle.of(a, ctx.getString(R.string.clock_alarm)))"], "the snoozed card's title")
    return bad

def t6_dnd(f):
    sc, lg, e = code(f["screens"]), code(f["logic"]), code(f["engine"])
    de = body(sc, "DndEditor")
    bad = need("DndEditor", de, ["ClockTags.DND_START_HOUR", "ClockTags.DND_START_MINUTE", "ClockTags.DND_END_HOUR", "ClockTags.DND_END_MINUTE",
        "ClockTags.DND_RANGE_SUMMARY", "DndRange.minutes(start, end)", "ClockTags.dndDay(day.name)", "ClockTags.DND_NAME", "ClockTags.DND_ENABLED",
        "ClockTags.DND_EDITOR_PERMS", "ClockTags.DND_SAVE", "minuteOfDay = start, dndEnd = end", "dnd = DndAction.ON", ".clickable(enabled = titleOk)"], "a part")
    for t in ("ClockTags.ROW_SOUND", "ClockTags.ROW_VIBRATION", "ClockTags.ROW_SNOOZE", "modeRow(", "ROW_VOLUME"):
        if t in de: bad.append("the DND editor has an alarm's field: %s" % t)
    a = body(sc, "AlarmsScreen")
    bad += need("AlarmsScreen", a, ["if (a.dnd == DndAction.NONE) editing = a else editingDnd = a",
        "editingDnd = Alarm(0, DndRange.NEW_START, days = ClockLogic.ALL_DAYS, vibrate = false, dnd = DndAction.ON, dndEnd = DndRange.NEW_END)",
        "DndEditor(a, dndGranted, onDone = { editingDnd = null })",
        "if (DndRange.isRange(a)) stringResource(R.string.clock_dnd_range, ClockLogic.timeText(a.minuteOfDay), ClockLogic.timeText(a.dndEnd))"], "a part")
    bad += need("ClockLogic.plan", body(lg, "plan"), ["add(Wakeup(DndRange.key(a.id), a.dndOffAt, clock = false))"], "the range's end")
    bad += need("ClockEngine.fire", body(e, "fire"), ["key.substringAfter(':').toLongOrNull()"], "the entry id of an end")
    return bad

KEYS = ["clock_dnd_short", "clock_dnd_range", "clock_dnd_running_until", "clock_open_perms", "clock_open_channel", "clock_turn_screen_on_off",
        "clock_title_required", "clock_sound_choice_row", "clock_vibration_pattern_row", "clock_mode_row_hybrid", "clock_mode_row_sound_doc",
        "clock_mode_row_vibration_doc", "clock_mode_row_hybrid_doc", "clock_dnd_entry_default", "clock_dnd_editor_title", "clock_dnd_start",
        "clock_dnd_end", "clock_dnd_range_summary", "clock_dnd_name", "clock_dnd_enabled_row", "clock_step_card_reposted",
        "clock_ring_report_first_look", "clock_ring_report_screen_on", "clock_ring_report_listed", "clock_ring_service_text"]

def t7_proofs(f):
    bad = []
    for k in KEYS:
        for w in ("strings", "strings_es"):
            if '<string name="%s">' % k not in f[w]: bad.append("%s lacks %s" % (w, k))
    if '<string name="clock_mode_row_hybrid_doc">1 min vibration, then sound</string>' not in f["strings"]: bad.append("the Hybrid subtitle is not the owner's")
    bad += need("ClockCard2056Test", f["robo"], ["a ring card the system never lists is posted again on its own", "there is one visible ring card",
        "never asking itself", "a new alarm's title is prefilled", "exactly one on", "own range editor", "one range on the page",
        "systemDropsTheServiceCard()", "RingReport.Step.CARD_REPOSTED"], "a case")
    bad += need("Clock2056Test", f["jvm"], ["over midnight", "a one-off range switches off at its start and still ends", "across a DST change",
        "is folded in", "migrated when read", "the card shows its end", "exactly one on", "posted again only when the look missed it"], "a case")
    bad += need("test-clock-1970.yml", f["jvm_job"], ["NextCardTest Clock2056Test", "range-end-unplanned@Clock2056Test", "look-repost-always@Clock2056Test"], "the JVM suite and its mutants")
    bad += need("clock-2056-walk.sh", f["walk"], ["shot 2056-perms", "shot 2056-dnd-range-editor", "shot 2056-titled-rows", "shot 2056-mode-toggles",
        "shot 2056-lock-screen-card", "shot 2056-ring-screen", "dumpsys notification"], "a scene")
    return bad

TESTS = [("t1_card_fallback", t1_fallback), ("t2_one_card", t2_one), ("t3_report_look", t3_report), ("t4_perms_only", t4_perms),
         ("t5_titles_modes", t5_titles), ("t6_dnd_editor", t6_dnd), ("t7_proofs_wired", t7_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-never-looked", "t1_card_fallback", "service", "        main.postDelayed({ runCatching { firstLook(ring) } }, RingReport.CHECK_FIRST_MS)\n", ""),
    ("m2-never-reposted", "t1_card_fallback", "service", "            fallbackRing = ring.key\n", ""),
    ("m3-ring-screen-not-started", "t1_card_fallback", "service", "RingReport.startAfterLook(shown, attached, RingActivity.showing)", "false"),
    ("m4-card-outlives-ring", "t1_card_fallback", "service", "if (fallbackRing != null && fallbackRing != ringNow) { ClockNotifications.cancelRingFallback(this); fallbackRing = null }", "Unit"),
    ("m5-fallback-through-service", "t1_card_fallback", "service", "notify(RING_TAG, ONGOING_ID, card)", "notify(ONGOING_ID, card)"),
    ("m6-two-ring-cards", "t2_one_card", "service", "if (fallback) ClockNotifications.ringService(this, d) else card", "card"),
    ("m7-service-card-marked", "t2_one_card", "service", "            .setOngoing(true).setSilent(true)\n            .build()", "            .setOngoing(true).setSilent(true)\n            .addExtras(android.os.Bundle().apply { putString(AlarmAlert.MARK, \"\") })\n            .build()"),
    ("m8-posted-only-service-id", "t2_one_card", "reports", "nm.activeNotifications.any { it.notification.extras.getString(AlarmAlert.MARK) == key }", "nm.activeNotifications.any { it.id == ClockNotifications.ONGOING_ID && it.tag == null }"),
    ("m9-zen-unrecorded", "t3_report_look", "reports", "zen = runCatching { ctx.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter }.getOrNull() ?: 0,", "zen = 0,"),
    ("m10-look-not-kept", "t3_report_look", "reports", "firstPosted = shown, listed = listed(ctx), foreground = foreground, screenWoke = woke", "screenWoke = woke"),
    ("m11-no-turn-screen-on", "t3_report_look", "manifest", '    <uses-permission android:name="android.permission.TURN_SCREEN_ON" />\n', ""),
    ("m12-card-hides-repost", "t3_report_look", "screens", "                    com.diegonmarcos.clocktools.RingReport.Step.CARD_REPOSTED -> R.string.clock_step_card_reposted\n", ""),
    ("m13-page-asks-again", "t4_perms_only", "screens", 'val askDnd = { PermsLink.open(ctx, "clock", listOf(ClockDnd.PERM)) }', "val askDnd = rememberPermsAsk { }"),
    ("m14-calendar-asked-here", "t4_perms_only", "screens", 'PermsLink.open(ctx, "clock", ClockCalendarProvider.PERMS)', "askRaw(arrayOf())"),
    ("m15-no-screen-on-status", "t4_perms_only", "screens", "    if (!screenOn) Banner(stringResource(R.string.clock_turn_screen_on_off), ClockTags.BANNER_TURN_SCREEN_ON) { perms() }\n", ""),
    ("m16-needs-undeclared", "t4_perms_only", "calc_json", '"full_screen_intent",', ""),
    ("m17-title-not-prefilled", "t5_titles_modes", "screens", "mutableStateOf(initial.label.ifBlank { AlarmTitle.default(alarmWord, initial.minuteOfDay) })", "mutableStateOf(initial.label)"),
    ("m18-blank-title-saved", "t5_titles_modes", "screens", "Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = titleOk) {\n                    ClockEngine.saveAlarm(ctx, initial.copy(\n", "Box(Modifier.weight(1f).fillMaxHeight().clickable {\n                    ClockEngine.saveAlarm(ctx, initial.copy(\n"),
    ("m19-mode-rows-not-exclusive", "t5_titles_modes", "screens", "{ on -> mode = AlarmMode.toggled(mode, m, on) }", "{ on -> if (on) mode = m }"),
    ("m20-row-untitled", "t5_titles_modes", "screens", "maxLines = 1, modifier = Modifier.testTag(ClockTags.alarmTitle(a.id)))", "maxLines = 1)"),
    ("m21-no-hybrid-subtitle", "t5_titles_modes", "screens", "    AlarmMode.HYBRID -> R.string.clock_mode_row_hybrid_doc\n", "    AlarmMode.HYBRID -> R.string.clock_mode_hybrid_doc\n"),
    ("m22-dnd-in-alarm-editor", "t6_dnd_editor", "screens", "if (a.dnd == DndAction.NONE) editing = a else editingDnd = a", "editing = a"),
    ("m23-dnd-no-end", "t6_dnd_editor", "screens", "minuteOfDay = start, dndEnd = end", "minuteOfDay = start"),
    ("m24-row-no-range", "t6_dnd_editor", "screens", "if (DndRange.isRange(a)) stringResource(R.string.clock_dnd_range, ClockLogic.timeText(a.minuteOfDay), ClockLogic.timeText(a.dndEnd))", "if (false) \"\""),
    ("m25-end-unplanned", "t6_dnd_editor", "logic", "add(Wakeup(DndRange.key(a.id), a.dndOffAt, clock = false))", "Unit"),
    ("m26-spanish-missing", "t7_proofs_wired", "strings_es", '<string name="clock_dnd_range">', '<string name="x_clock_dnd_range">'),
    ("m27-robo-no-repro", "t7_proofs_wired", "robo", "a ring card the system never lists is posted again on its own", "a ring card"),
    ("m28-jvm-mutants-unlisted", "t7_proofs_wired", "jvm_job", "range-end-unplanned@Clock2056Test", "range-end-unplanned@NextCardTest"),
    ("m30-lower-ring-looks", "t1_card_fallback", "service", "if (ClockEngine.load(this).ringing.lastOrNull()?.key != ring.key) return", "if (ClockEngine.load(this).ringing.none { it.key == ring.key }) return"),
    ("m29-walk-no-lock-screen", "t7_proofs_wired", "walk", "shot 2056-lock-screen-card", "shot 2056-unlocked-card"),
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
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2056" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
