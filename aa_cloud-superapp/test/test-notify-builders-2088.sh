#!/usr/bin/env bash
# Tester (#2088 part 5, owner order): every app notification that carries text rows goes through the Notify card model
# (libs:fleet-notify NotifyCardModel), not its own setContentText / BigTextStyle / InboxStyle lines. Static contract over the
# sources of the four apps that build their own notification; each check is proven red by a mutation of an in-memory copy.
#   B1 store  TorrentService posts no notification (#2101): its rows are the SuperApp card's, libs:fleet-notify linked
#   B2 clock  ClockService: every text goes through NotifyCardModel.style (no own setContentText), the custom ring layout draws
#             NotifyCardModel.customRows (13 at most), libs:fleet-notify linked
#   B3 media  MediaProxy (media style) sets its text row through NotifyCardModel.collapsedOnly, no own setContentText
#   B4 mail   Notifications.kt new-mail and group summary go through NotifyCardModel (style, collapsedOnly, inbox); no own
#             setContentText for the mail text, InboxStyle addLine or take(6)
#   B5 model  NotifyCardModel offers style / collapsedOnly / inbox / customRows on the 1 / 13 limits
#   B6 proofs NotifyCardReplica2088Test (card == notification, three states, planted) and the model cases
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import os, re, sys
ROOT = os.environ["ROOT"]
FILES = {
    "store": "ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore/TorrentService.kt",
    "storeg": "ac_cloud-store/app/build.gradle",
    "clock": "ab_cloud-libs-shared/libs/clock-tools/src/main/java/com/diegonmarcos/clocktools/ClockService.kt",
    "clockg": "ab_cloud-libs-shared/libs/clock-tools/build.gradle",
    "media": "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/floatingnav/MediaProxy.kt",
    "shade": "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/floatingnav/MediaShadeCard.kt",
    "mail": "ac_cloud-mail/app/src/main/kotlin/app/sterna/push/Notifications.kt",
    "model": "ab_cloud-libs-shared/libs/fleet-notify/src/main/java/com/diegonmarcos/superapp/core/NotifyCardModel.kt",
    "replica": "aa_cloud-superapp/app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyCardReplica2088Test.kt",
    "robo": "aa_cloud-superapp/app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyCardModel2088Test.kt",
}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]
def own(where, s, pats): return ["%s writes its own text: %s" % (where, m.group(0).strip()) for p in pats for m in re.finditer(p, s)]

def b1(f):
    s = code(f["store"])
    # #2101 TorrentService posts no notification of its own: its rows are the SuperApp card's (FleetNotify.keepAliveCard), drawn by the hub
    # through NotifyCardModel (BackgroundApps.childNotification)
    return need("TorrentService", s, ["FleetNotify.keepAliveCard(this, \"Torrents\", rows, ", "listOf(text(a)) + rows"]) + \
        own("TorrentService", s, [r"\.setContentText\(", r"BigTextStyle", r"NotificationCompat\.Builder\("]) + \
        need("store build.gradle", f["storeg"], ["    implementation project(':libs:fleet-notify')"])

def b2(f):
    s = code(f["clock"])
    n = len(re.findall(r"NotifyCardModel\.style\(", s))
    bad = need("ClockService", s, ["NotifyCardModel.customRows(rows)", "import com.diegonmarcos.superapp.core.NotifyCardModel"]) + \
        own("ClockService", s, [r"\.setContentText\(", r"\bb\.setContentText", r"BigTextStyle"]) + \
        need("clock build.gradle", f["clockg"], ["implementation project(':libs:fleet-notify')"])
    if n < 9: bad.append("ClockService has %d NotifyCardModel.style calls, want at least 9 (ring, interval, pomodoro, dnd, snoozed, next, paused timer, bedtime, ring service)" % n)
    return bad

def b3(f):
    s = code(f["media"]); sh = code(f["shade"])  # #2164 P6: the playing card moved to MediaShadeCard, the idle one stays in MediaProxy
    return need("MediaProxy", s, ["import com.diegonmarcos.superapp.core.NotifyCardModel"]) + \
        need("MediaShadeCard", sh, ["import com.diegonmarcos.superapp.core.NotifyCardModel"]) + \
        ([] if len(re.findall(r"NotifyCardModel\.collapsedOnly\(", s)) + len(re.findall(r"NotifyCardModel\.collapsedOnly\(", sh)) == 2 else ["MediaProxy + MediaShadeCard: want 2 collapsedOnly (playing, idle)"]) + \
        own("MediaProxy", s, [r"\.setContentText\("]) + own("MediaShadeCard", sh, [r"\.setContentText\("])

def b4(f):
    s = code(f["mail"])
    return need("Notifications.kt", s, ["NotifyCardModel.style(this, bigText.split(", "NotifyCardModel.collapsedOnly(this, listOf(text))",
        "NotifyCardModel.inbox(NotificationCompat.InboxStyle()", "NotifyCardModel.collapsedOnly(it, listOf(title))"]) + \
        own("Notifications.kt", s, [r"take\(6\)", r"\.addLine\(", r"if \(text != null\) setContentText"])

def b5(f):
    s = code(f["model"])
    return need("NotifyCardModel", s, ["fun style(b: NotificationCompat.Builder, lines: List<String>, collapsedRow: String? = collapsed(lines))",
        "BigTextStyle().bigText(bigText(lines))", "fun collapsedOnly(", "b.setContentText(collapsed(lines))", "expanded1(lines).forEach { style.addLine(it) }",
        "fun customRows(lines: List<String>): List<String> = expanded1(lines)"])

def b6(f):
    return need("NotifyCardReplica2088Test", f["replica"], ["fun `R1 collapsed is the notification's one row`", "fun `R2 expanded-1", "fun `R3 expanded-2",
        "fun `R4 each state is written as a picture`", "fun `R5 a notification that bypasses the model differs from the card`", "val fourteen = (1..14)", "build/board-shots"]) + \
        need("NotifyCardModel2088Test", f["robo"], ["fun `A5 the shared builder steps"])

TESTS = [("B1 store", b1), ("B2 clock", b2), ("B3 media", b3), ("B4 mail", b4), ("B5 model", b5), ("B6 proofs", b6)]

MUT = [
    ("torrent its own notification again", "B1 store", "store", "FleetNotify.keepAliveCard(this, \"Torrents\", rows, ", "NotificationCompat.Builder(this, \"x\").setContentText(text(a)); FleetNotify.keepAliveCard(this, \"Torrents\", rows, "),
    ("torrent lib unlinked", "B1 store", "storeg", "    implementation project(':libs:fleet-notify')", "    testImplementation project(':libs:fleet-notify')"),
    ("clock interval its own text", "B2 clock", "clock", ".let { NotifyCardModel.style(it, listOf(i.label)) }", ".setContentText(i.label)"),
    ("clock ring layout every row", "B2 clock", "clock", "NotifyCardModel.customRows(rows).joinToString", "rows.joinToString"),
    ("clock lib unlinked", "B2 clock", "clockg", "implementation project(':libs:fleet-notify')", "// none"),
    ("media own text row", "B3 media", "shade", ".let { NotifyCardModel.collapsedOnly(it, listOf(m.artist)) }", ".setContentText(m.artist)"),
    ("mail bypasses the model", "B4 mail", "mail", "if (bigText != null) NotifyCardModel.style(this, bigText.split(\"\\n\"), collapsedRow = text)", "if (text != null) setContentText(text)\n                if (bigText != null) setStyle(NotificationCompat.BigTextStyle().bigText(bigText))\n                if (false) NotifyCardModel.style(this, bigText.split(\"\\n\"), collapsedRow = text)"),
    ("mail summary six lines", "B4 mail", "mail", "NotifyCardModel.inbox(NotificationCompat.InboxStyle().setBigContentTitle(title), lines)", "NotificationCompat.InboxStyle().setBigContentTitle(title).also { st -> lines.take(6).forEach { st.addLine(it) } }; NotifyCardModel.inbox(NotificationCompat.InboxStyle(), lines)"),
    ("model style 14 rows", "B5 model", "model", "BigTextStyle().bigText(bigText(lines))", "BigTextStyle().bigText(lines.joinToString(\"\\n\"))"),
    ("model inbox uncapped", "B5 model", "model", "expanded1(lines).forEach { style.addLine(it) }", "lines.forEach { style.addLine(it) }"),
    ("model custom rows uncapped", "B5 model", "model", "fun customRows(lines: List<String>): List<String> = expanded1(lines)", "fun customRows(lines: List<String>): List<String> = lines"),
    ("replica planted dropped", "B6 proofs", "replica", "val fourteen = (1..14)", "val fifteen = (1..14)"),
    ("replica collapsed case dropped", "B6 proofs", "replica", "fun `R1 collapsed is the notification's one row`", "fun `R1`"),
]

def run(f): return {n: fn(f) for n, fn in TESTS}
base = load(); fails = 0
for n, r in run(base).items():
    print(("  PASS: " if not r else "  FAIL: ") + n + ("" if not r else " -- " + "; ".join(r))); fails += bool(r)
for name, target, key, old, new in MUT:
    f = dict(base)
    if old not in f[key]: print("  FAIL: mutation anchor missing: " + name); fails += 1; continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    if target in red: print("  PASS: mutation red: %s (%s)" % (name, target))
    else: print("  FAIL: mutation stayed green: %s (red: %s)" % (name, red)); fails += 1
print("%d passed, %d failed" % (len(TESTS) + len(MUT) - fails, fails))
sys.exit(1 if fails else 0)
PY
