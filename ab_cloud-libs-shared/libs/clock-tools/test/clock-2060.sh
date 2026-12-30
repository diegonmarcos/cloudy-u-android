#!/usr/bin/env bash
# #2060 the next-alarm card stays in the notification centre (libs:clock-tools): six source tests over the Android wiring, each
# with mutations on a scratch copy that must turn it red. Root cause: since Android 14 an ongoing card (setOngoing,
# FLAG_ONGOING_EVENT) is dismissible by a swipe on every app (a foreground service's card too; only a locked screen and Clear
# all keep it), and the card had no delete intent; a force-stop cancels an app's notifications and alarms and only a Clock
# write, a boot or Cloud Calc's screen posted it again. The rules (when a put-back shows the card, the record) are JVM-tested
# in Clock2060Test with planted mutants (test-clock-1970.yml jvm job, guard-* / restore-*); the behaviour runs on Android in
# Cloud Tasks' ClockPersist2060Test (Robolectric, every Ship Cloud Tasks); the emulator walk is clock-2060-walk.sh.
#   t1_delete_intent    the card carries a delete intent to this app's own receiver (OP_REPOST), still ongoing and silent
#   t2_repost_wired     OP_REPOST reaches ClockEngine.restoreNext(DISMISSED), which posts the card again only while
#                       NextCard.restores holds and records the put-back
#   t3_process_start    the lib's provider (not exported, every process start) runs ClockEngine.restore: wakeups planned
#                       again, the card put back when it is not listed (a listed one is not counted)
#   t4_boot_update      boot, app update, time and zone changes still reach ClockEngine.reschedule (which re-posts the card)
#   t5_real_state       the Alarms page line reads the card from the active notifications (never a flag) and the record
#   t6_proofs_wired     strings in values and values-es, the Robolectric suite, the JVM suite and its mutants, the walk's scenes
# Usage: clock-2060.sh   JUNIT_OUT=<file> also writes a JUnit XML (the CI verdict reads it, never this script's exit code)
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
    "service": K + "ClockService.kt", "engine": K + "ClockEngine.kt", "screens": K + "ui/ClockScreens.kt", "next": C + "NextCard.kt",
    "startup": K + "ClockStartup.kt", "receiver": K + "ClockReceiver.kt", "manifest": LIB + "src/main/AndroidManifest.xml",
    "strings": LIB + "src/main/res/values/strings.xml", "strings_es": LIB + "src/main/res/values-es/strings.xml",
    "robo": "ac_cloud-tasks/app/src/test/java/com/diegonmarcos/cloudagenda/ClockPersist2060Test.kt",
    "jvm": LIB + "core/src/commonTest/kotlin/com/diegonmarcos/clocktools/Clock2060Test.kt",
    "jvm_job": ".github/workflows/test-clock-1970.yml",
    "walk": LIB + "test/clock-2060-walk.sh",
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

def t1_delete(f):
    nc = body(code(f["service"]), "nextCard")
    bad = need("nextCard", nc, [".setDeleteIntent(control(ctx, NextCard.OP_REPOST, ClockLogic.alarmKey(next.id)))", ".setOngoing(true)", ".setSilent(true)"], "the swipe guard")
    if nc.find(".setDeleteIntent(") > nc.find(".build()"): bad.append("the delete intent is set after build()")
    if 'const val OP_REPOST = "next_repost"' not in f["next"]: bad.append("NextCard.OP_REPOST changed")
    ctl = body(code(f["service"]), "control")
    bad += need("control", ctl, ["Intent(ctx, ClockReceiver::class.java).setAction(ClockEngine.ACTION_CONTROL)"], "this app's own receiver")
    return bad

def t2_repost(f):
    e = code(f["engine"])
    bad = need("ClockEngine.control", body(e, "control"), ["NextCard.OP_REPOST -> restoreNext(ctx, NextCard.Restore.DISMISSED)"], "the swipe's put-back")
    r = body(e, "restoreNext")
    bad += need("ClockEngine.restoreNext", r, ["if (!NextCard.restores(d, t, zone())) return false", "nextGuard(ctx).after(reason, t).encode()",
        "ClockNotifications.nextCard(ctx, d, t)"], "the put-back")
    if r.find("return false") > r.find("ClockNotifications.nextCard("): bad.append("restoreNext posts before it checks NextCard.restores")
    return bad

def t3_start(f):
    st = code(f["startup"]); m = f["manifest"]
    bad = need("ClockStartup.onCreate", body(st, "onCreate"), ["ClockEngine.restore(ctx)"], "the restore")
    mm = re.search(r'<provider\s[^>]*android:name="com\.diegonmarcos\.clocktools\.ClockStartup"[^>]*/>', m, re.S)
    if not mm: bad.append("the manifest does not declare ClockStartup")
    else:
        if 'android:exported="false"' not in mm.group(0): bad.append("ClockStartup is exported")
        if "${applicationId}.clocktools.startup" not in mm.group(0): bad.append("ClockStartup's authority is not per app")
    e = code(f["engine"])
    bad += need("ClockEngine.restore", body(e, "restore"), ["schedule(ctx, ClockLogic.plan(d, now(), zone(), config(ctx).ringMs))", "restoreNext(ctx, NextCard.Restore.PROCESS_START)"], "plan and card")
    bad += need("ClockEngine.restoreNext", body(e, "restoreNext"), ["if (reason == NextCard.Restore.PROCESS_START && ClockNotifications.nextListed(ctx)) return false"], "a listed card left alone")
    return bad

def t4_boot(f):
    m = f["manifest"]; rc = code(f["receiver"]); e = code(f["engine"])
    bad = need("the boot receiver's filter", m, ["android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED", "android.intent.action.TIME_SET", "android.intent.action.TIMEZONE_CHANGED"], "an action")
    bad += need("ClockBootReceiver", rc[rc.find("class ClockBootReceiver"):], ["ClockEngine.reschedule(ctx)"], "the re-plan")
    bad += need("ClockEngine.settle", body(e, "settle"), ["ClockNotifications.nextCard(ctx, d, now())"], "the card")
    return bad

def t5_state(f):
    s = code(f["service"]); sc = code(f["screens"])
    bad = need("nextListed", body(s, "nextListed"), ["activeNotifications?.any { it.tag == NextCard.TAG && it.id == NextCard.ID }"], "the real state")
    g = body(sc, "NextCardGuardLine")
    bad += need("NextCardGuardLine", g, ["ClockNotifications.nextListed(ctx)", "ClockEngine.nextGuard(ctx)", "R.string.clock_next_guard_missing",
        "g.dismissed, g.restarts", "testTag(ClockTags.NEXT_GUARD)", "MaterialTheme.colorScheme.error"], "the line")
    bad += need("AlarmsScreen", body(sc, "AlarmsScreen"), ["NextCardGuardLine(d, resumes)"], "the line on the page")
    return bad

KEYS = ["clock_next_guard", "clock_next_guard_listed", "clock_next_guard_missing", "clock_next_guard_none", "clock_next_guard_never",
        "clock_next_guard_reason_dismissed", "clock_next_guard_reason_restart"]

def t6_proofs(f):
    bad = []
    for k in KEYS:
        for w in ("strings", "strings_es"):
            if '<string name="%s">' % k not in f[w]: bad.append("%s lacks %s" % (w, k))
    bad += need("ClockPersist2060Test", f["robo"], ["a swipe sends the card's delete intent", "with nothing on a swipe does not bring", "a new process puts a missing card back",
        "boot and an app update re-post", "missing from the notification centre"], "a case")
    bad += need("Clock2060Test", f["jvm"], ["a put-back shows the card while an alarm is on", "a swipe and a restart are counted apart", "the record survives the store"], "a case")
    bad += need("test-clock-1970.yml", f["jvm_job"], ["NextCardTest Clock2056Test Clock2060Test", "restore-always@Clock2060Test", "guard-swipe-uncounted@Clock2060Test"], "the JVM suite and its mutants")
    bad += need("clock-2060-walk.sh", f["walk"], ["2060-card-after-swipe", "2060-card-after-clear-all", "2060-card-after-force-stop-restart", "shade 2060-card-after-update", "shade 2060-card-after-reboot"], "a scene")
    return bad

TESTS = [("t1_delete_intent", t1_delete), ("t2_repost_wired", t2_repost), ("t3_process_start", t3_start), ("t4_boot_update", t4_boot),
         ("t5_real_state", t5_state), ("t6_proofs_wired", t6_proofs)]

MUTATIONS = [  # name, the test it must turn red, file key, old text, new text
    ("m1-no-delete-intent", "t1_delete_intent", "service", "            .setDeleteIntent(control(ctx, NextCard.OP_REPOST, ClockLogic.alarmKey(next.id)))\n", ""),
    ("m2-delete-to-skip", "t1_delete_intent", "service", "control(ctx, NextCard.OP_REPOST, ClockLogic.alarmKey(next.id))", "control(ctx, NextCard.OP_SKIP, ClockLogic.alarmKey(next.id))"),
    ("m3-op-renamed", "t1_delete_intent", "next", 'const val OP_REPOST = "next_repost"', 'const val OP_REPOST = "skip_next"'),
    ("m4-not-ongoing", "t1_delete_intent", "service", "            .setSilent(true)\n            .setOngoing(true)\n", "            .setSilent(true)\n"),
    ("m5-repost-unwired", "t2_repost_wired", "engine", "            NextCard.OP_REPOST -> restoreNext(ctx, NextCard.Restore.DISMISSED)\n", ""),
    ("m6-repost-unchecked", "t2_repost_wired", "engine", "        if (!NextCard.restores(d, t, zone())) return false\n", ""),
    ("m7-repost-not-posted", "t2_repost_wired", "engine", "        runCatching { ClockNotifications.nextCard(ctx, d, t) }\n", ""),
    ("m8-repost-not-recorded", "t2_repost_wired", "engine", "nextGuard(ctx).after(reason, t).encode()", "nextGuard(ctx).encode()"),
    ("m9-provider-noop", "t3_process_start", "startup", "        runCatching { ClockEngine.restore(ctx) }\n", ""),
    ("m10-provider-exported", "t3_process_start", "manifest", 'android:authorities="${applicationId}.clocktools.startup"\n            android:exported="false" />', 'android:authorities="${applicationId}.clocktools.startup"\n            android:exported="true" />'),
    ("m11-provider-undeclared", "t3_process_start", "manifest", 'android:name="com.diegonmarcos.clocktools.ClockStartup"', 'android:name="com.diegonmarcos.clocktools.ClockStartupX"'),
    ("m12-restore-no-plan", "t3_process_start", "engine", "        runCatching { schedule(ctx, ClockLogic.plan(d, now(), zone(), config(ctx).ringMs)) }\n        restoreNext(", "        restoreNext("),
    ("m13-restart-counts-listed", "t3_process_start", "engine", "        if (reason == NextCard.Restore.PROCESS_START && ClockNotifications.nextListed(ctx)) return false\n", ""),
    ("m14-no-package-replaced", "t4_boot_update", "manifest", '<action android:name="android.intent.action.MY_PACKAGE_REPLACED" />', ""),
    ("m15-boot-noop", "t4_boot_update", "receiver", "        ClockEngine.reschedule(ctx)\n    }\n}", "    }\n}"),
    ("m16-settle-no-card", "t4_boot_update", "engine", "        runCatching { ClockNotifications.nextCard(ctx, d, now()) }\n        changes.value", "        changes.value"),
    ("m17-state-from-flag", "t5_real_state", "screens", "remember(resumes, d, version) { ClockNotifications.nextListed(ctx) }", "remember(resumes, d, version) { true }"),
    ("m18-no-missing-state", "t5_real_state", "screens", "        else -> R.string.clock_next_guard_missing\n", ""),
    ("m19-line-not-on-page", "t5_real_state", "screens", "        NextCardGuardLine(d, resumes)\n", ""),
    ("m20-listed-any-tag", "t5_real_state", "service", "activeNotifications?.any { it.tag == NextCard.TAG && it.id == NextCard.ID }", "activeNotifications?.isNotEmpty()"),
    ("m21-spanish-missing", "t6_proofs_wired", "strings_es", '<string name="clock_next_guard_missing">', '<string name="x_clock_next_guard_missing">'),
    ("m22-robo-no-swipe", "t6_proofs_wired", "robo", "a swipe sends the card's delete intent", "a swipe"),
    ("m23-jvm-mutants-unlisted", "t6_proofs_wired", "jvm_job", "restore-always@Clock2060Test", "restore-always@NextCardTest"),
    ("m24-walk-no-reboot", "t6_proofs_wired", "walk", "shade 2060-card-after-reboot", "shade 2060-card-after-nothing"),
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
        h.write('<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="clock-2060" tests="%d" failures="%d">\n' % (len(cases), sum(1 for c in cases if c[2])))
        for cl, n, m in cases:
            h.write('  <testcase classname=%s name=%s>%s</testcase>\n' % (quoteattr(cl), quoteattr(n), "" if not m else "<failure message=%s/>" % quoteattr(m)))
        h.write("</testsuite>\n")
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
