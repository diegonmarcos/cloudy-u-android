#!/usr/bin/env bash
# #2036 a ringing alarm must show a notification card (heads-up + shade, Stop / Snooze / +5 / +10) AND the full-screen alert.
# Six source tests over the Android half's wiring, each with mutations on a scratch copy that must turn it red. The rules
# behind them (channel move, buttons, fixed snoozes, snoozed card, what the phone shows per grant) are JVM-tested in
# AlarmAlertTest with their own planted mutants (test-clock-1970.yml jvm job), and run on Android in Cloud Tasks'
# ClockAlarm2036Test (Robolectric, every Ship Cloud Tasks).
#   t1_channel_migration   the ring is posted on a NEW channel id created high and public; the old id is deleted
#   t2_ring_card           the card: fixed snoozes after the alarm's own, counts how long it rings, a tap opens the ring
#                          screen, a swiped card comes back, the buttons past the template's three have their own row
#   t3_snoozed_card        "Snoozed until" card with Dismiss / Ring now, posted from every Clock write, cancelled after
#   t4_full_screen_default full screen for every alarm unless that alarm switched it off; a new ring is a NEW post (an
#                          update neither pops up nor goes full screen); the ring screen opens directly with the app in front
#   t5_permission_path     the phone's real state (notifications, channel importance, full-screen access) drives banners; #2056 they link to Configs > Perms, nothing asks here
#                          that stay; a saved alarm asks; the card is posted whatever the grants are
#   t6_proofs_wired        strings in values and values-es, the Robolectric suite, the emulator walk's new scenes
# Usage: clock-2036.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(cd "$here/../../../.." && pwd)" JUNIT_OUT="${JUNIT_OUT:-}"
exec python3 -I - <<'PY'
import os, re, sys
from xml.sax.saxutils import quoteattr

ROOT, JUNIT = os.environ["ROOT"], os.environ.get("JUNIT_OUT", "")
LIB = "ab_cloud-libs-shared/libs/clock-tools/"
K = LIB + "src/main/java/com/diegonmarcos/clocktools/"
C = LIB + "core/src/commonMain/kotlin/com/diegonmarcos/clocktools/"
FILES = {
    "service": K + "ClockService.kt", "engine": K + "ClockEngine.kt", "alerts": K + "ClockAlerts.kt", "ring": K + "RingActivity.kt",
    "screens": K + "ui/ClockScreens.kt", "manifest": LIB + "src/main/AndroidManifest.xml",
    "alert": C + "AlarmAlert.kt", "model": C + "ClockModel.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "layout": LIB + "src/main/res/layout/clock_ring_card.xml",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockAlarm2036Test.kt",
    "walk": LIB + "test/clock-1986-walk.sh", "jvm": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/AlarmAlertTest.kt",
}

def load(root):
    out = {}
    for k, p in FILES.items():
        with open(os.path.join(root, p), encoding="utf-8") as h: out[k] = h.read()
    return out

def code(t): return re.sub(r"//[^\n]*|/\*.*?\*/", "", t, flags=re.S)

def body(src, fun):
    """The text of member or top-level function [fun]: from its `fun` to the next declaration at the same or a lower indent."""
    mm = re.search(r"\n( *)(?:@Composable\n *)?(?:private |internal )?fun (?:\w+\.)?" + re.escape(fun) + r"\(", src)
    if not mm: return ""
    ind = len(mm.group(1)); i = mm.start() + 1
    j = mm.end()
    m = re.search(r"\n {0,%d}(?:@\w+[^\n]*\n *)?(?:private |internal |const |override )*(?:fun|object|class|val|var) " % ind, src[j:])
    return src[i: j + m.start()] if m else src[i:]

def need(where, text, tokens, what): return ["%s lacks %s: %s" % (where, what, t) for t in tokens if t not in text]

def t1_channel(f):
    a, s = code(f["alert"]), code(f["service"])
    bad = need("AlarmAlert", a, ['const val CHANNEL = "clock_alarm_v2"', 'OLD_CHANNELS: List<String> = listOf("clock_ring")',
                                 "fun stale(existing: Collection<String>): List<String> = OLD_CHANNELS.filter { it in existing }"], "the channel move")
    if "const val CH_RING = AlarmAlert.CHANNEL" not in s: bad.append("the service does not post the ring on the new channel id")
    ch = body(s, "channels")
    if not re.search(r"NotificationChannel\(CH_RING,[^\n]*NotificationManager\.IMPORTANCE_HIGH\)", ch): bad.append("the new ring channel is not created high")
    bad += need("ClockNotifications.channels", ch, ["lockscreenVisibility = Notification.VISIBILITY_PUBLIC",
                "AlarmAlert.stale(nm.notificationChannels.map { it.id }).forEach { nm.deleteNotificationChannel(it) }"], "a channel part")
    if '"clock_ring"' in s: bad.append("the service still names the old channel id")
    return bad

def t2_card(f):
    s, e, a = code(f["service"]), code(f["engine"]), code(f["alert"])
    ong = body(s, "ongoing")
    bad = need("ClockNotifications.ongoing", ong, [
        "actions = AlarmAlert.actions(c, top.key, snoozable, alarm?.snoozeMinutes ?: 0)", ".setUsesChronometer(true)", ".setContentIntent(ringScreen(ctx))",
        ".setDeleteIntent(control(ctx, AlarmAlert.OP_RESHOW, top.key))", "putString(AlarmAlert.MARK, top.key)", "CH_RING",
        "ctx.getString(R.string.clock_snooze_plus,", "if (i >= AlarmAlert.TEMPLATE_BUTTONS) more += label to control(ctx, a.op, a.key)",
        "setCustomBigContentView(moreRow(ctx, rows, more))", "NotifyCardModel.style(b, rows, collapsedRow = text)"], "a card part")  # #2088 the text is the Notify card model's
    bad += need("ClockNotifications.ringText", body(s, "ringRows"), ["R.string.clock_ringing_since", "snoozesLeftText(ctx, alarm)"], "a text part")
    bad += need("AlarmAlert.actions", body(a, "actions"), ["EXTRA_SNOOZES.filter { it != ownMinutes }", "card.actions.take(at + 1) + extra + card.actions.drop(at + 1)",
                                                           "if (!card.alarm || !snoozable || at < 0) return card.actions"], "a button rule")
    if "val EXTRA_SNOOZES: List<Int> = listOf(5, 10)" not in a: bad.append("the fixed snoozes are not 5 and 10 minutes")
    ctl = body(e, "control")
    bad += need("ClockEngine.control", ctl, ["val fixed = AlarmAlert.snoozeMinutes(op)", "if (fixed != null) { snoozeFor(ctx, key, fixed); return }",
                                             "AlarmAlert.OP_RESHOW -> ClockService.sync(ctx, load(ctx))"], "an op")
    if "AlarmAlert.snoozeFor(it, key, now(), minutes)" not in e: bad.append("ClockEngine.snoozeFor does not use the rule")
    for i in ("clock_card_text", "clock_card_more_1", "clock_card_more_2"):
        if '@+id/%s"' % i not in f["layout"]: bad.append("the card's own row lacks %s" % i)
    return bad

def t3_snoozed(f):
    s, e = code(f["service"]), code(f["engine"])
    cards = body(s, "alarmCards")
    bad = need("ClockNotifications.alarmCards", cards, ["AlarmAlert.snoozed(d, now)", "base(ctx, CH_SNOOZED, \"alarms\")", "R.string.clock_snoozed_card",
               "AlarmAlert.snoozedActions(key).forEach", "R.string.clock_ring_now", "nm.notify(SNOOZED_TAG, a.id.toInt(), b.build())",
               "nm.activeNotifications.filter { it.tag == SNOOZED_TAG && it.id !in ids }.forEach { nm.cancel(SNOOZED_TAG, it.id) }", ".setOngoing(true)"], "a snoozed-card part")
    if "ClockNotifications.alarmCards(ctx, d, now())" not in body(e, "settle"): bad.append("the snoozed cards do not follow every Clock write")
    bad += need("ClockEngine.control", body(e, "control"), ["AlarmAlert.OP_UNSNOOZE -> unsnooze(ctx, key)", "AlarmAlert.OP_RING_NOW -> ringNow(ctx, key)"], "a snoozed-card op")
    bad += need("ClockEngine", e, ["AlarmAlert.unsnooze(it, key)", "AlarmAlert.ringNow(it, key, now())"], "a snoozed-card rule")
    return bad

def t4_full_screen(f):
    s, e, m, al, scr = code(f["service"]), code(f["engine"]), code(f["model"]), code(f["alerts"]), code(f["screens"])
    bad = []
    if "val fullScreen: Boolean = true," not in m: bad.append("full screen is not every alarm's default")
    bad += need("ClockCodec", m, ['.put("full_screen", a.fullScreen)', 'a.optBoolean("full_screen", true)'], "the stored switch")
    ong = body(s, "ongoing")
    bad += need("ClockNotifications.ongoing", ong, ["c.copy(fullScreen = c.fullScreen && alarm?.fullScreen != false",
                                                    "if (card.fullScreen) b.setFullScreenIntent(ringScreen(ctx), true)"], "the full-screen intent")
    ref = body(s, "refresh")
    i, j = ref.find("ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)"), ref.find("ServiceCompat.startForeground(")
    if "if (foregrounded && ringNow != null && ringNow != shownRing) ServiceCompat.stopForeground(" not in ref or not (0 <= i < j):
        bad.append("a ring that starts while the service already shows something is only an update (no pop-up, no full screen)")
    if not re.search(r'android:name="com\.diegonmarcos\.clocktools\.RingActivity"[^>]*android:showWhenLocked="true"[^>]*android:turnScreenOn="true"', f["manifest"], re.S):
        bad.append("the ring screen does not show over the lock screen and turn the screen on")
    if "android.permission.USE_FULL_SCREEN_INTENT" not in f["manifest"]: bad.append("the manifest lacks USE_FULL_SCREEN_INTENT")
    if "if (f.effect == ClockLogic.Effect.RING) ClockAlerts.showRing(ctx, f.data, key)" not in body(e, "fire"): bad.append("a ring with the app in front does not open the ring screen")
    bad += need("ClockAlerts.showRing", body(al, "showRing"), ['if (!key.startsWith("alarm:") || !inFront()) return', "if (alarm?.fullScreen == false) return",
                                                                "RingActivity::class.java"], "a part")
    ed = body(scr, "AlarmEditor")
    bad += need("AlarmEditor", ed, ["var fullScreen by remember { mutableStateOf(initial.fullScreen) }", "ClockTags.ROW_FULL_SCREEN", "fullScreen = fullScreen,",
                                    "R.string.clock_full_screen_row"], "the per-alarm switch")
    ring = code(f["ring"])
    bad += need("RingScreen", ring, ["ClockNotifications.snoozesLeftText(ctx, alarm)", "ClockEngine.snoozeFor(ctx, r.key, m)", "RING_SNOOZES_TAG"], "a ring-screen part")
    return bad

def t5_permission(f):
    al, scr, a = code(f["alerts"]), code(f["screens"]), code(f["alert"])
    st = body(al, "state")
    bad = need("ClockAlerts.state", st, ["NotificationManagerCompat.from(ctx).areNotificationsEnabled()", "getNotificationChannel(ClockNotifications.CH_RING)?.importance",
                                         "val fullScreen = canFullScreen(ctx)", "AlarmAlert.State(on, importance, fullScreen)"], "a live read")
    bad += need("ClockAlerts.canFullScreen", al, ["Build.VERSION.SDK_INT < 34 || runCatching { ctx.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true }.getOrDefault(true)"], "the full-screen read")
    pb = body(scr, "PermissionBanners")
    # #2056 every grant is asked and given in Configs > Perms only: the banners keep the real state and link there (the channel's
    # importance, not a grant, keeps its own page); the page and the editor never ask (the #2036 ask after a save is gone)
    bad += need("PermissionBanners", pb, ["val resumes = rememberPermsResumes()", "remember(resumes) { AlarmAlert.plan(ClockAlerts.state(ctx)) }",
        "AlarmAlert.Banner.NOTIFICATIONS_OFF -> Banner(stringResource(R.string.clock_notifications_off), ClockTags.BANNER_NOTIFICATIONS) { perms() }",
        "AlarmAlert.Banner.CHANNEL_OFF -> Banner(stringResource(R.string.clock_channel_off), ClockTags.BANNER_CHANNEL",
        "AlarmAlert.Banner.CHANNEL_QUIET -> Banner(stringResource(R.string.clock_channel_quiet), ClockTags.BANNER_CHANNEL",
        "AlarmAlert.Banner.FULL_SCREEN_OFF -> Banner(stringResource(R.string.clock_full_screen_off), ClockTags.BANNER_FULL_SCREEN) { perms() }",
        'PermsLink.open(ctx, "clock", ClockAlerts.RING_PERMS)', "ClockTags.ALERT_STATUS", "R.string.clock_alert_nothing", "R.string.clock_alert_heads_up"], "a banner part")
    asc = body(scr, "AlarmsScreen")
    bad += need("AlarmsScreen", asc, ["PermissionBanners()"], "the grants' state")
    for fn in ("AlarmsScreen", "AlarmEditor", "PermissionBanners", "Banner"):
        bad += ["%s asks for a grant itself (only Configs > Perms may): %s" % (fn, t) for t in
                ("rememberPermsAsk", "rememberRawPermAsk", "askNotifications(", "fullScreenSettings(", "firstFullScreenAsk(") if t in body(scr, fn)]
    pl = body(a, "plan")
    bad += need("AlarmAlert.plan", pl, ["Plan(post = true, fullScreen = alarmFullScreen", "!s.notifications -> add(Banner.NOTIFICATIONS_OFF)",
                                        "if (!s.fullScreenAllowed) add(Banner.FULL_SCREEN_OFF)", "s.channelImportance < IMPORTANCE_HIGH -> add(Banner.CHANNEL_QUIET)"], "a rule")
    return bad

NEW_STRINGS = ["clock_channel_ring_doc", "clock_channel_snoozed", "clock_ringing_since", "clock_snooze_plus", "clock_snoozes_none", "clock_snoozes_unlimited",
               "clock_snoozed_card", "clock_ring_now", "clock_full_screen_row", "clock_full_screen_row_on", "clock_full_screen_row_off", "clock_notifications_off",
               "clock_channel_off", "clock_channel_quiet", "clock_full_screen_ask_title", "clock_full_screen_ask_text", "clock_not_now", "clock_alert_status",
               "clock_alert_full_screen", "clock_alert_heads_up", "clock_alert_shade", "clock_alert_nothing"]

def t6_proofs(f):
    bad = []
    for lang in ("strings", "strings_es"):
        bad += ["%s lacks %s" % (FILES[lang], n) for n in NEW_STRINGS if '<string name="%s">' % n not in f[lang]]
        if '<plurals name="clock_snoozes_left">' not in f[lang]: bad.append("%s lacks the snoozes-left plural" % FILES[lang])
    es = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings_es"])); en = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings"]))
    same = [n for n in NEW_STRINGS if n != "clock_snooze_plus" and es.get(n) == en.get(n)]
    if same: bad.append("not translated in values-es: %s" % ", ".join(same))
    bad += need("ClockAlarm2036Test", f["robo"], ["@RunWith(RobolectricTestRunner::class)", 'listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss")',
        "assertNotNull(\"the full-screen intent\", n.fullScreenIntent)", "assertEquals(AlarmAlert.CHANNEL, n.channelId)", 'assertNull("the old channel is retired"',
        'listOf("Dismiss", "Ring now")', "setNotificationsEnabled(false)", "ClockAlerts.canFullScreen = { false }", "ClockTags.BANNER_NOTIFICATIONS).assertExists()",
        "ClockTags.BANNER_FULL_SCREEN).assertExists()", 'assertTrue("the card is gone"', "lastForegroundNotification"], "a Robolectric check")
    bad += need("AlarmAlertTest", f["jvm"], ["AlarmAlert.plan(", "AlarmAlert.snoozeFor(", "AlarmAlert.unsnooze(", "AlarmAlert.ringNow(", "AlarmAlert.stale("], "a JVM check")
    bad += need("the emulator walk", f["walk"], ["shot tasks-17b-snoozed-card", "shot tasks-20-alarms-banners-grants-refused", "USE_FULL_SCREEN_INTENT deny",
                                                 "pm revoke $PKG android.permission.POST_NOTIFICATIONS"], "a scene")
    return bad

TESTS = [("t1_channel_migration", t1_channel), ("t2_ring_card", t2_card), ("t3_snoozed_card", t3_snoozed), ("t4_full_screen_default", t4_full_screen),
         ("t5_permission_path", t5_permission), ("t6_proofs_wired", t6_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-ring-on-the-old-channel", "t1_channel_migration", "alert", 'const val CHANNEL = "clock_alarm_v2"', 'const val CHANNEL = "clock_ring"'),
    ("m2-old-channel-kept", "t1_channel_migration", "service", "        runCatching { AlarmAlert.stale(nm.notificationChannels.map { it.id }).forEach { nm.deleteNotificationChannel(it) } }\n", ""),
    ("m3-ring-channel-low", "t1_channel_migration", "service", "NotificationManager.IMPORTANCE_HIGH).apply {", "NotificationManager.IMPORTANCE_LOW).apply {"),
    ("m4-ring-private-on-lock-screen", "t1_channel_migration", "service", "            lockscreenVisibility = Notification.VISIBILITY_PUBLIC\n", ""),
    ("m5-no-fixed-snoozes", "t2_ring_card", "service", "actions = AlarmAlert.actions(c, top.key, snoozable, alarm?.snoozeMinutes ?: 0)", "actions = c.actions"),
    ("m6-fixed-snooze-op-ignored", "t2_ring_card", "engine", "        if (fixed != null) { snoozeFor(ctx, key, fixed); return }\n", ""),
    ("m7-swiped-card-stays-gone", "t2_ring_card", "service", "                .setDeleteIntent(control(ctx, AlarmAlert.OP_RESHOW, top.key))\n", ""),
    ("m8-tap-opens-the-app-not-the-ring", "t2_ring_card", "service", "                .setContentIntent(ringScreen(ctx))\n", ""),
    ("m9-extra-buttons-dropped", "t2_ring_card", "service", "b.setStyle(NotificationCompat.DecoratedCustomViewStyle()).setCustomBigContentView(moreRow(ctx, rows, more))", "Unit"),
    ("m10-no-snoozed-card", "t3_snoozed_card", "engine", "        runCatching { ClockNotifications.alarmCards(ctx, d, now()) }\n", ""),
    ("m11-snoozed-card-never-cancelled", "t3_snoozed_card", "service", "        runCatching { nm.activeNotifications.filter { it.tag == SNOOZED_TAG && it.id !in ids }.forEach { nm.cancel(SNOOZED_TAG, it.id) } }\n", ""),
    ("m12-ring-now-does-nothing", "t3_snoozed_card", "engine", "            AlarmAlert.OP_RING_NOW -> ringNow(ctx, key)\n", ""),
    ("m13-full-screen-off-by-default", "t4_full_screen_default", "model", "val fullScreen: Boolean = true,", "val fullScreen: Boolean = false,"),
    ("m14-no-full-screen-intent", "t4_full_screen_default", "service", "if (card.fullScreen) b.setFullScreenIntent(ringScreen(ctx), true)", "Unit"),
    ("m15-new-ring-only-updates", "t4_full_screen_default", "service", "        if (foregrounded && ringNow != null && ringNow != shownRing) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)\n", ""),
    ("m16-app-in-front-no-ring-screen", "t4_full_screen_default", "engine", "        if (f.effect == ClockLogic.Effect.RING) ClockAlerts.showRing(ctx, f.data, key)\n", ""),
    ("m17-switch-not-saved", "t4_full_screen_default", "screens", "calendar = calendar, fullScreen = fullScreen,", "calendar = calendar,"),
    ("m18-notifications-assumed-on", "t5_permission_path", "alerts", "runCatching { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }.getOrDefault(true)", "true"),
    ("m25-full-screen-assumed-allowed", "t5_permission_path", "alerts", "        val fullScreen = canFullScreen(ctx)\n", "        val fullScreen = true\n"),
    ("m19-no-notifications-banner", "t5_permission_path", "screens", "AlarmAlert.Banner.NOTIFICATIONS_OFF -> Banner(stringResource(R.string.clock_notifications_off), ClockTags.BANNER_NOTIFICATIONS)", "AlarmAlert.Banner.NOTIFICATIONS_OFF -> run"),
    ("m20-banner-state-remembered-forever", "t5_permission_path", "screens", "remember(resumes) { AlarmAlert.plan(ClockAlerts.state(ctx)) }", "remember { AlarmAlert.plan(ClockAlerts.state(ctx)) }"),
    ("m21-page-asks-itself", "t5_permission_path", "screens", 'val askDnd = { PermsLink.open(ctx, "clock", listOf(ClockDnd.PERM)) }', "val askDnd = rememberPermsAsk { }"),
    ("m22-card-not-posted-when-refused", "t5_permission_path", "alert", "Plan(post = true, fullScreen = alarmFullScreen", "Plan(post = s.notifications, fullScreen = alarmFullScreen"),
    ("m23-spanish-string-missing", "t6_proofs_wired", "strings_es", '    <string name="clock_ring_now">Sonar ahora</string>\n', ""),
    ("m24-walk-skips-refused-grants", "t6_proofs_wired", "walk", "shot tasks-20-alarms-banners-grants-refused", "true"),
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
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2036" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
