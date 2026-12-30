#!/usr/bin/env bash
# #2036 reopened 2026-12-05: on a Samsung phone a ringing alarm showed neither its card nor the ring screen (the emulator walk
# held every grant). Six source tests over the Android wiring of the fix, each with mutations on a scratch copy that must turn
# it red. The rules (failed step, what the user saw, the stored list, when the ring screen is started directly, which ring
# Volume Down stops) are JVM-tested in RingReportTest with planted mutants (test-clock-1970.yml jvm job); the behaviour runs on
# Android in Cloud Tasks' ClockRing2036bTest (Robolectric, every Ship Cloud Tasks).
#   t1_ring_report       every new ring writes its report (host app and build, grants, card posted after a check), logged
#   t2_direct_start      the ring screen is started directly when the card cannot open it; the ring screen marks its report
#   t3_volume_session    while ringing the service holds an active media session with a remote volume: down stops the ring
#   t4_volume_fallbacks  a stream lowered while ringing stops it (the step undone); the ring screen takes the key itself
#   t5_engine_and_page   Volume Down stops the newest ring; every end is recorded; the Alarms page shows the report and asks
#                        for notifications when an alarm is on
#   t6_proofs_wired      strings in values and values-es, the Robolectric suite, the JVM suite, the emulator walk's scenes
# Usage: clock-2036b.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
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
    "reports": K + "ClockRingReports.kt", "screens": K + "ui/ClockScreens.kt", "report": C + "RingReport.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockRing2036bTest.kt",
    "jvm": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/RingReportTest.kt",
    "walk": LIB + "test/clock-2036b-walk.sh",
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

def t1_report(f):
    s, rp = code(f["service"]), code(f["reports"])
    bad = need("ClockService.refresh", body(s, "refresh"), ["val newRing = ringNow != null && ringNow != shownRing",
        "if (newRing) d.ringing.lastOrNull()?.let { reportRing(it, card.fullScreenIntent != null) }"], "the report of a new ring")
    bad += need("ClockService.reportRing", body(s, "reportRing"), ["ClockRingReports.begin(this, ring, fullScreenAttached)",
        "main.postDelayed({ runCatching { ClockRingReports.check(this, ring.key, ring.since) } }, ClockRingReports.CHECK_AFTER_MS)"], "a step")
    bad += need("ClockRingReports.begin", body(rp, "begin"), ["host = ctx.packageName", "version = info?.versionName.orEmpty()",
        "PackageInfoCompat.getLongVersionCode(it)", "notificationsEnabled = s.notifications", "channelImportance = s.channelImportance",
        "canFullScreen = s.fullScreenAllowed", "fullScreenAttached = fullScreenAttached", "pm?.isInteractive", "isKeyguardLocked"], "a field")
    bad += need("ClockRingReports.posted", body(rp, "posted"), ["if (!s.notifications || s.channelImportance <= AlarmAlert.IMPORTANCE_NONE) return false",
        # #2056 the ring's mark on any of the app's notifications (the service's card or the one posted again on its own)
        "nm.activeNotifications.any { it.notification.extras.getString(AlarmAlert.MARK) == key }"], "the posted check")
    bad += need("ClockRingReports.check", body(rp, "check"), ["checked = true, posted = shown"], "the check")
    bad += need("ClockRingReports.update", body(rp, "update"), ["RingReport.open(all(ctx), key, since)"], "the ring's own report")
    if "it.key == key && it.stoppedBy.isEmpty() && (since == null || it.at == since)" not in code(f["report"]): bad.append("an older open ring of the same alarm can take the record")
    bad += need("ClockRingReports.write", body(rp, "write"), ["Log.i(TAG, r.toJson().toString())", "RingReport.encode(RingReport.put(all(ctx), r))"], "the log line or the store")
    return bad

def t2_direct(f):
    s, ring, al, rp = code(f["service"]), code(f["ring"]), code(f["alerts"]), code(f["report"])
    bad = need("ClockService.reportRing", body(s, "reportRing"), ['if (ring.key.startsWith("alarm:") && RingReport.startDirectly(r, inFront = false))',
        "startActivity(Intent(this, RingActivity::class.java)", "ClockRingReports.tried(this, ring.key)"], "the direct start")
    bad += need("RingActivity.onCreate", body(ring, "onCreate"), ["showing = true", "ClockRingReports.launched(this, ClockEngine.load(this))"], "the launch mark")
    if "showing = false" not in body(ring, "onDestroy"): bad.append("RingActivity stays 'showing' after it closed")
    if "ClockRingReports.tried(ctx, key)" not in body(al, "showRing"): bad.append("a ring screen opened with the app in front is not marked tried")
    bad += need("RingReport.startDirectly", body(rp, "startDirectly"),
        ["r.fullScreenAttached && (inFront || !r.notificationsEnabled || r.channelImportance < AlarmAlert.IMPORTANCE_HIGH || !r.canFullScreen)"], "the rule")
    return bad

def t3_session(f):
    s = code(f["service"])
    bad = need("ClockService.volumeOn", body(s, "volumeOn"), ["MediaSession(this, \"clocktools-ring\")", "setPlaybackToLocal(ClockEngine.alarmAudio)",
        "PlaybackState.STATE_PLAYING", "isActive = true"], "a session part")
    if "setPlaybackToRemote" in body(s, "volumeOn"): bad.append("a remote session gets no volume keys without a routing session (Android 12+)")
    if "if (direction < 0) main.post { ClockEngine.volumeDown(this) }" not in body(s, "volumeKey"): bad.append("a volume key does not stop the ring on a step down only")
    if "volumeOn()" not in body(s, "ring"): bad.append("a ring does not take the volume keys")
    if "volumeOff()" not in body(s, "quiet"): bad.append("the session outlives the ring")
    bad += need("ClockService.volumeOff", body(s, "volumeOff"), ["s.release()", "session = null", "unregisterReceiver(r)"], "a release")
    return bad

def t4_fallbacks(f):
    s, ring = code(f["service"]), code(f["ring"])
    bad = need("ClockService.volumeOn", body(s, "volumeOn"), ["IntentFilter(VOLUME_CHANGED)", "volumes = snapshot()"], "the stream watch")
    if 'const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"' not in s: bad.append("the volume broadcast is not the system's")
    bad += need("ClockService.volumeChanged", body(s, "volumeChanged"), ["RingReport.isVolumeDown(volumes[s]", "if (down == null) { volumes = now; return }",
        "am.setStreamVolume(down, volumes.getValue(down), 0)", "volumeKey(-1)"], "a part")
    if "screenOn()" not in body(s, "ring"): bad.append("the screen is not turned on while it rings (a key with the screen off reaches only music)")
    if "screenOff()" not in body(s, "quiet"): bad.append("the screen wake lock outlives the ring")
    bad += need("ClockService.screenOn", body(s, "screenOn"), ["PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP",
        "IntentFilter(Intent.ACTION_SCREEN_OFF)", "if (playing != null) screenOn()"], "a part")
    if "AudioManager.STREAM_ALARM" not in s or "AudioManager.STREAM_MUSIC" not in s: bad.append("the watched streams lack alarm or music")
    if "if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && ClockEngine.volumeDown(this)) return true" not in body(ring, "onKeyDown"):
        bad.append("the ring screen does not take Volume Down")
    return bad

def t5_engine_page(f):
    e, scr, rp = code(f["engine"]), code(f["screens"]), code(f["report"])
    bad = need("ClockEngine.volumeDown", body(e, "volumeDown"), ["RingReport.volumeDownKey(load(ctx)) ?: return false",
        "ClockRingReports.stopped(ctx, key, RingReport.BY_VOLUME_DOWN)", "dismiss(ctx, key)"], "a part")
    if "ClockRingReports.stopped(ctx, key, RingReport.BY_STOP)" not in body(e, "dismiss"): bad.append("a Stop is not recorded")
    if "ClockRingReports.stopped(ctx, key, RingReport.BY_SNOOZE)" not in body(e, "snooze"): bad.append("a Snooze is not recorded")
    if "fun volumeDownKey(d: ClockData): String? = d.ringing.lastOrNull()?.key" not in rp: bad.append("Volume Down does not stop the newest ring")
    # #2056 the page no longer asks for notifications as it opens: it is granted in Configs > Perms, the banner links there
    bad += need("AlarmsScreen", body(scr, "AlarmsScreen"), ["RingReportCard()", "PermissionBanners()"], "a part")
    if "askNotifications(" in body(scr, "AlarmsScreen"): bad.append("the Alarms page asks for notifications itself (only Configs > Perms may)")
    bad += need("RingReportCard", body(scr, "RingReportCard"), ["ClockRingReports.last(ctx)", "ClockTags.RING_REPORT", "ClockTags.RING_REPORT_STEP", "r.step()",
        "r.shows()", "R.string.clock_ring_report_app, r.host, r.version, r.versionCode", "R.string.clock_ring_report_notifications, yn(r.notificationsEnabled)",
        "R.string.clock_ring_report_channel, r.channelImportance", "R.string.clock_ring_report_full_screen, yn(r.canFullScreen)",
        "R.string.clock_ring_report_posted", "R.string.clock_ring_report_activity, yn(r.activityLaunched)", "R.string.clock_ring_report_ended"], "a field")
    return bad

NEW_STRINGS = ["clock_ring_report_title", "clock_ring_report_none", "clock_ring_report_when", "clock_ring_report_app", "clock_ring_report_notifications",
    "clock_ring_report_channel", "clock_ring_report_full_screen", "clock_ring_report_posted", "clock_ring_report_activity", "clock_ring_report_screen",
    "clock_ring_report_ended", "clock_ring_report_seen", "clock_ring_report_step", "clock_report_yes", "clock_report_no", "clock_report_ringing",
    "clock_report_volume_down", "clock_step_ok", "clock_step_pending", "clock_step_notifications_off", "clock_step_channel_off", "clock_step_channel_low",
    "clock_step_not_posted", "clock_step_full_screen_denied", "clock_step_ring_screen", "clock_volume_down_stops"]
SAME_OK = {"clock_ring_report_app", "clock_report_no"}

def t6_proofs(f):
    bad = []
    for lang in ("strings", "strings_es"):
        bad += ["%s lacks %s" % (FILES[lang], n) for n in NEW_STRINGS if '<string name="%s">' % n not in f[lang]]
    es = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings_es"])); en = dict(re.findall(r'<string name="(\w+)">(.*?)</string>', f["strings"]))
    same = [n for n in NEW_STRINGS if n not in SAME_OK and es.get(n) == en.get(n)]
    if same: bad.append("not translated in values-es: %s" % ", ".join(same))
    bad += need("ClockRing2036bTest", f["robo"], ["@RunWith(RobolectricTestRunner::class)", "ClockAlerts.canFullScreen = { false }",
        'listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss")', "RingReport.Step.FULL_SCREEN_DENIED", "RingReport.Step.NOTIFICATIONS_OFF",
        "am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_LOWER, 0)", "assertTrue(\"the session is active\", session!!.isActive)",
        "the older ring's report is untouched", "switched off while ringing, the screen is turned on again", "KeyEvent.KEYCODE_VOLUME_DOWN",
        "app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))", "assertEquals(app.packageName, r.host)", "assertEquals(info.versionName.orEmpty(), r.version)",
        "ShadowLog.getLogsForTag(ClockRingReports.TAG)", "ClockTags.RING_REPORT).assertExists()"], "a Robolectric check")
    bad += need("RingReportTest", f["jvm"], ["RingReport.Step.NOTIFICATIONS_OFF", "RingReport.startDirectly(", "RingReport.volumeDownKey(", "RingReport.isVolumeDown(",
        "RingReport.decode(RingReport.encode("], "a JVM check")
    bad += need("the emulator walk", f["walk"], ["appops set $PKG USE_FULL_SCREEN_INTENT deny", "appops set $PKG USE_FULL_SCREEN_INTENT allow", "locksettings set-pin", "KEYCODE_VOLUME_DOWN",
        "shot card-expanded-fsi-denied", "shot ring-screen-over-lock", "shot stopped-by-volume-down", "shot alarms-ring-report"], "a scene")
    return bad

TESTS = [("t1_ring_report", t1_report), ("t2_direct_start", t2_direct), ("t3_volume_session", t3_session), ("t4_volume_fallbacks", t4_fallbacks),
         ("t5_engine_and_page", t5_engine_page), ("t6_proofs_wired", t6_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-no-report-on-ring", "t1_ring_report", "service", "        if (newRing) d.ringing.lastOrNull()?.let { reportRing(it, card.fullScreenIntent != null) }\n", ""),
    ("m2-card-never-checked", "t1_ring_report", "service", "        main.postDelayed({ runCatching { ClockRingReports.check(this, ring.key, ring.since) } }, ClockRingReports.CHECK_AFTER_MS)\n", ""),
    ("m3-host-not-recorded", "t1_ring_report", "reports", "host = ctx.packageName, ", ""),
    ("m4-posted-ignores-grants", "t1_ring_report", "reports", "        if (!s.notifications || s.channelImportance <= AlarmAlert.IMPORTANCE_NONE) return false\n", ""),
    ("m5b-older-ring-takes-the-stop", "t1_ring_report", "reports", "RingReport.open(all(ctx), key, since)", "RingReport.open(all(ctx), key)"),
    ("m5-not-logged", "t1_ring_report", "reports", "        runCatching { Log.i(TAG, r.toJson().toString()) }\n", ""),
    ("m6-no-direct-start", "t2_direct_start", "service", 'if (ring.key.startsWith("alarm:") && RingReport.startDirectly(r, inFront = false))', "if (false)"),
    ("m7-launch-not-marked", "t2_direct_start", "ring", "        runCatching { ClockRingReports.launched(this, ClockEngine.load(this)) }\n", ""),
    ("m8-direct-start-ignores-denied-fsi", "t2_direct_start", "report", " || !r.canFullScreen)", ")"),
    ("m9-no-media-session", "t3_volume_session", "service", "        volumeOn()\n", ""),
    ("m10-session-on-media-stream", "t3_volume_session", "service", "                setPlaybackToLocal(ClockEngine.alarmAudio)\n", ""),
    ("m11-session-inactive", "t3_volume_session", "service", "                isActive = true\n", ""),
    ("m12-volume-up-stops", "t3_volume_session", "service", "if (direction < 0) main.post", "if (direction != 0) main.post"),
    ("m13-session-leaks", "t3_volume_session", "service", "        if (playing == null) return\n        volumeOff()\n", "        if (playing == null) return\n"),
    ("m14-no-stream-watch", "t4_volume_fallbacks", "service", "IntentFilter(VOLUME_CHANGED)", "IntentFilter()"),
    ("m15-step-not-undone", "t4_volume_fallbacks", "service", "        runCatching { am.setStreamVolume(down, volumes.getValue(down), 0) }\n", ""),
    ("m16b-dark-phone-while-ringing", "t4_volume_fallbacks", "service", "        volumeOn()\n        screenOn()\n", "        volumeOn()\n"),
    ("m16c-screen-off-stays-off", "t4_volume_fallbacks", "service", "if (playing != null) screenOn()", "Unit"),
    ("m16d-no-wakeup", "t4_volume_fallbacks", "service", "PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP", "PowerManager.PARTIAL_WAKE_LOCK"),
    ("m16-ring-screen-ignores-key", "t4_volume_fallbacks", "ring", "if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && ClockEngine.volumeDown(this)) return true", "Unit"),
    ("m17-volume-down-not-recorded", "t5_engine_and_page", "engine", "        runCatching { ClockRingReports.stopped(ctx, key, RingReport.BY_VOLUME_DOWN) }\n", ""),
    ("m18-stops-the-oldest", "t5_engine_and_page", "report", "fun volumeDownKey(d: ClockData): String? = d.ringing.lastOrNull()?.key",
     "fun volumeDownKey(d: ClockData): String? = d.ringing.firstOrNull()?.key"),
    ("m19-no-report-card", "t5_engine_and_page", "screens", "        RingReportCard()\n", ""),
    ("m20-page-asks-notifications", "t5_engine_and_page", "screens", "        PermissionBanners()\n", "        askNotifications(listOf())\n"),
    ("m21-report-hides-full-screen", "t5_engine_and_page", "screens", "R.string.clock_ring_report_full_screen, yn(r.canFullScreen)", "R.string.clock_ring_report_full_screen, yes"),
    ("m22-spanish-string-missing", "t6_proofs_wired", "strings_es", '    <string name="clock_report_volume_down">Bajar volumen</string>\n', ""),
    ("m23-walk-keeps-fsi", "t6_proofs_wired", "walk", "appops set $PKG USE_FULL_SCREEN_INTENT deny", "appops set $PKG USE_FULL_SCREEN_INTENT allow"),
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
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2036b" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
