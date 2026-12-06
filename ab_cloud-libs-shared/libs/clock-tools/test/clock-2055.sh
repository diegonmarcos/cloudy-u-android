#!/usr/bin/env bash
# #2055 the persistent next-alarm card (libs:clock-tools): six source tests over the Android wiring, each with mutations on a
# scratch copy that must turn it red. The rules (which entries count, the soonest one, its kind and day, Skip next, the stored
# skip) are JVM-tested in NextCardTest with planted mutants (test-clock-1970.yml jvm job, next-* / skip-*); the behaviour runs
# on Android in Cloud Tasks' ClockNext2055Test (Robolectric, every Ship Cloud Tasks).
#   t1_follows_writes   every Clock write re-posts or removes the card (ClockEngine.settle); the Alarms page re-posts it on return
#   t2_quiet_channel    its own channel: low importance, no sound, no vibration, no badge; the card is silent and ongoing, never
#                       on the ringing channel and never marked as the ring's card (the ring report never counts it)
#   t3_hidden_when_none with no alarm or DND entry on, the card is cancelled; shown only through NextCard.shown / NextCard.of
#   t4_card_content     title (or Alarm / DND entry), Today / Tomorrow / date and time, mode or DND action, the header counting
#                       down to the ring, Skip next and Open alarms
#   t5_skip_wired       the card's Skip next reaches NextCard.skip through ClockEngine.control; an edit or a switch drops a
#                       skip; the Alarms row shows the skipped ring
#   t6_proofs_wired     strings in values and values-es, the Robolectric suite, the JVM suite and its mutants, the walk's scenes
# Usage: clock-2055.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT="$(cd "$here/../../../.." && pwd)" JUNIT_OUT="${JUNIT_OUT:-}"
exec python3 -I - <<'PY'
import os, re, sys
from xml.sax.saxutils import quoteattr

ROOT, JUNIT = os.environ["ROOT"], os.environ.get("JUNIT_OUT", "")
LIB = "ab_cloud-libs-shared/libs/clock-tools/"
K = LIB + "src/main/java/com/diegonmarcos/clocktools/"
C = LIB + "core/src/main/kotlin/com/diegonmarcos/clocktools/"
FILES = {
    "service": K + "ClockService.kt", "engine": K + "ClockEngine.kt", "screens": K + "ui/ClockScreens.kt", "next": C + "NextCard.kt",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockNext2055Test.kt",
    "jvm": LIB + "core/src/test/kotlin/com/diegonmarcos/clocktools/NextCardTest.kt",
    "jvm_job": ".github/workflows/test-clock-1970.yml",
    "walk": LIB + "test/clock-2055-walk.sh",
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

def t1_follows(f):
    e = code(f["engine"])
    bad = need("ClockEngine.settle", body(e, "settle"), ["ClockNotifications.nextCard(ctx, d, now())"], "the card after every write")
    if "settle(ctx, d)" not in body(e, "update"): bad.append("ClockEngine.update no longer settles (the card would not follow a write)")
    bad += need("AlarmsScreen", body(code(f["screens"]), "AlarmsScreen"), ["LaunchedEffect(resumes, d) { runCatching { ClockNotifications.nextCard(ctx, d, ClockEngine.now()) } }"], "the re-post on return")
    return bad

def t2_quiet(f):
    s = code(f["service"]); ch = body(s, "channels")
    i = ch.find("NotificationChannel(CH_NEXT")
    blk = ch[i:i + 600] if i >= 0 else ""
    bad = [] if i >= 0 else ["channels() does not create CH_NEXT"]
    bad += need("the CH_NEXT channel", blk, ["NotificationManager.IMPORTANCE_LOW", "setSound(null, null)", "enableVibration(false)", "setShowBadge(false)"], "quiet")
    if 'const val CH_NEXT = NextCard.CHANNEL' not in s: bad.append("CH_NEXT is not NextCard.CHANNEL")
    nc = body(s, "nextCard")
    bad += need("nextCard", nc, ["base(ctx, CH_NEXT, \"alarms\")", ".setSilent(true)", ".setOngoing(true)", ".setPriority(NotificationCompat.PRIORITY_LOW)"], "a silent persistent card")
    for t in ["CH_RING", "AlarmAlert.MARK", "setFullScreenIntent"]:
        if t in nc: bad.append("nextCard uses %s (the ring's)" % t)
    return bad

def t3_hidden(f):
    nc = body(code(f["service"]), "nextCard")
    bad = need("nextCard", nc, ["if (NextCard.shown(d)) NextCard.of(d, now, ClockEngine.zone()) else null", "nm.cancel(NextCard.TAG, NextCard.ID)",
        "nm.notify(NextCard.TAG, NextCard.ID, n)"], "shown / hidden")
    if nc.find("nm.cancel(NextCard.TAG") > nc.find("nm.notify(NextCard.TAG"): bad.append("the card is cancelled after it is posted")
    return bad

def t4_content(f):
    s = code(f["service"]); nc = body(s, "nextCard"); nt = body(s, "nextText")
    bad = need("nextCard", nc, [".setContentTitle(next.title.ifBlank {", ".setContentText(nextText(ctx, alarm, next, now))",
        ".setWhen(next.at).setUsesChronometer(true).setChronometerCountDown(true)",
        "control(ctx, NextCard.OP_SKIP, ClockLogic.alarmKey(next.id))", "R.string.clock_skip_next", "R.string.clock_open_alarms",
        "ClockEngine.openIntent(ctx, ClockTools.host(ctx).modeId(\"alarms\"))"], "the card's content")
    bad += need("nextText", nt, ["R.string.clock_today", "R.string.clock_tomorrow", "ClockLogic.timeText(next.minuteOfDay)",
        "NextCard.KIND_DND_ON -> ctx.getString(R.string.clock_dnd_on_short)", "NextCard.KIND_DND_OFF -> ctx.getString(R.string.clock_dnd_off_short)",
        "else -> modeText(ctx, alarm)"], "the line")
    return bad

def t5_skip(f):
    e = code(f["engine"])
    bad = need("ClockEngine.control", body(e, "control"), ["NextCard.OP_SKIP -> skipNext(ctx, id)"], "Skip next")
    bad += need("ClockEngine.skipNext", body(e, "skipNext"), ["update(ctx) { NextCard.skip(it, id, now(), zone()) }"], "the rule")
    bad += need("ClockEngine.saveAlarm", body(e, "saveAlarm"), ["a.copy(snoozedUntil = 0, skipUntil = 0)"], "an edit drops the skip")
    bad += need("AlarmsScreen", body(code(f["screens"]), "AlarmsScreen"), ["if (a.enabled && a.skipUntil > now)", "R.string.clock_skipped_until"], "the skipped ring on the row")
    if 'const val OP_SKIP = "skip_next"' not in f["next"]: bad.append("NextCard.OP_SKIP changed")
    return bad

KEYS = ["clock_channel_next", "clock_channel_next_doc", "clock_next_card_sub", "clock_next_card_text", "clock_today", "clock_skip_next", "clock_open_alarms", "clock_skipped_until"]

def t6_proofs(f):
    bad = []
    for k in KEYS:
        for w in ("strings", "strings_es"):
            if '<string name="%s">' % k not in f[w]: bad.append("%s lacks %s" % (w, k))
    bad += need("ClockNext2055Test", f["robo"], ["switched off: the card goes", "a DND entry alone keeps the card", "Skip next moves the card",
        "IMPORTANCE_LOW", "next skipped"], "a case")
    bad += need("NextCardTest", f["jvm"], ["shows while an alarm is on and hides", "Skip next on a repeating alarm", "the skip survives the store"], "a case")
    bad += need("test-clock-1970.yml", f["jvm_job"], ["NextCardTest; do", "next-counts-disabled@NextCardTest", "skip-not-stored@NextCardTest"], "the JVM suite and its mutants")
    bad += need("clock-2055-walk.sh", f["walk"], ["shade 2055-card-shown", "shot 2055-card-skipped", "shade 2055-card-gone"], "a scene")
    return bad

TESTS = [("t1_follows_writes", t1_follows), ("t2_quiet_channel", t2_quiet), ("t3_hidden_when_none", t3_hidden), ("t4_card_content", t4_content),
         ("t5_skip_wired", t5_skip), ("t6_proofs_wired", t6_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-not-on-write", "t1_follows_writes", "engine", "        runCatching { ClockNotifications.nextCard(ctx, d, now()) }\n", ""),
    ("m2-not-on-return", "t1_follows_writes", "screens", "LaunchedEffect(resumes, d) { runCatching { ClockNotifications.nextCard(", "LaunchedEffect(resumes, d) { runCatching { listOf("),
    ("m3-loud-channel", "t2_quiet_channel", "service", "NotificationChannel(CH_NEXT, ctx.getString(R.string.clock_channel_next), NotificationManager.IMPORTANCE_LOW)", "NotificationChannel(CH_NEXT, ctx.getString(R.string.clock_channel_next), NotificationManager.IMPORTANCE_HIGH)"),
    ("m4-channel-sound", "t2_quiet_channel", "service", "            setSound(null, null)\n            enableVibration(false)\n            setShowBadge(false)", "            enableVibration(false)\n            setShowBadge(false)"),
    ("m5-on-ring-channel", "t2_quiet_channel", "service", 'base(ctx, CH_NEXT, "alarms")', 'base(ctx, CH_RING, "alarms")'),
    ("m6-not-silent", "t2_quiet_channel", "service", "            .setSilent(true)\n            .setOngoing(true)\n            .setShowWhen(true)", "            .setOngoing(true)\n            .setShowWhen(true)"),
    ("m7-swipeable", "t2_quiet_channel", "service", "            .setSilent(true)\n            .setOngoing(true)\n", "            .setSilent(true)\n"),
    ("m8-marked-as-ring", "t2_quiet_channel", "service", "putLong(NextCard.TAG, next.id)", "putString(AlarmAlert.MARK, \"\")"),
    ("m9-never-cancelled", "t3_hidden_when_none", "service", "            if (nextShown) runCatching { nm.cancel(NextCard.TAG, NextCard.ID) }\n", ""),
    ("m10-shown-unchecked", "t3_hidden_when_none", "service", "if (NextCard.shown(d)) NextCard.of(d, now, ClockEngine.zone()) else null", "NextCard.of(d, now, ClockEngine.zone())"),
    ("m11-untitled", "t4_card_content", "service", ".setContentTitle(next.title.ifBlank {", ".setContentTitle(\"\".ifBlank {"),
    ("m12-no-time-left", "t4_card_content", "service", ".setWhen(next.at).setUsesChronometer(true).setChronometerCountDown(true)", ".setWhen(now)"),
    ("m13-no-skip-button", "t4_card_content", "service", "            .addAction(0, ctx.getString(R.string.clock_skip_next), control(ctx, NextCard.OP_SKIP, ClockLogic.alarmKey(next.id)))\n", ""),
    ("m14-no-open-button", "t4_card_content", "service", "            .addAction(0, ctx.getString(R.string.clock_open_alarms), ClockEngine.openIntent(ctx, ClockTools.host(ctx).modeId(\"alarms\")))\n", ""),
    ("m15-dnd-as-mode", "t4_card_content", "service", "            NextCard.KIND_DND_ON -> ctx.getString(R.string.clock_dnd_on_short)\n", ""),
    ("m16-no-day", "t4_card_content", "service", "            0L -> ctx.getString(R.string.clock_today)\n", ""),
    ("m17-skip-unwired", "t5_skip_wired", "engine", "            NextCard.OP_SKIP -> skipNext(ctx, id)\n", ""),
    ("m18-skip-noop", "t5_skip_wired", "engine", "update(ctx) { NextCard.skip(it, id, now(), zone()) }", "update(ctx) { it }"),
    ("m19-edit-keeps-skip", "t5_skip_wired", "engine", "a.copy(snoozedUntil = 0, skipUntil = 0)", "a.copy(snoozedUntil = 0)"),
    ("m20-row-hides-skip", "t5_skip_wired", "screens", "if (a.enabled && a.skipUntil > now)", "if (false)"),
    ("m21-spanish-missing", "t6_proofs_wired", "strings_es", '<string name="clock_skip_next">', '<string name="x_clock_skip_next">'),
    ("m22-robo-no-toggle", "t6_proofs_wired", "robo", "switched off: the card goes", "switched off"),
    ("m23-jvm-mutants-unlisted", "t6_proofs_wired", "jvm_job", "next-counts-disabled@NextCardTest", "next-counts-disabled@ClockLogicTest"),
    ("m24-walk-no-gone", "t6_proofs_wired", "walk", "shade 2055-card-gone", "shade 2055-card-still"),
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
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2055" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
