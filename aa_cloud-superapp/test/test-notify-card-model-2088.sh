#!/usr/bin/env bash
# Tester (#2088 part 4, owner order): the Notify card model is the source of truth for the Android notification-centre card.
# One model (libs:fleet-notify NotifyCardModel) holds the limits: collapsed = 1 row (Android collapsed), expanded-1 = 13 rows
# (Android big style), expanded-2 = unlimited (in-app only). The in-app NotifyCard and the shared Android builders read it.
# Static contract over the sources (the posted notifications are measured by NotifyCardModel2088Test); each check is proven
# red by a mutation of an in-memory copy.
#   M1 model     NotifyCardModel: COLLAPSED_ROWS = 1, EXPANDED_1_ROWS = 13, collapsed / expanded1 take them
#   M2 builders  FleetNotify (keep-alive, data widget, background summary) and BackgroundApps (hub child, hub summary) post the
#                content text from collapsed() and the big style from bigText() / expanded1(); no builder writes its own (the
#                hub group header's one-line " · " list of running apps is the one collapsed text that is not a row of lines)
#   M3 in_app    ShadeCard.kt CardStage takes its limits from the model, never a literal
#   M4 proofs    NotifyCardModel2088Test's cases
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import os, re, sys
ROOT = os.environ["ROOT"]; L = "ab_cloud-libs-shared/libs/fleet-notify/src/main/java/com/diegonmarcos/superapp/core/"
FILES = {
    "model": L + "NotifyCardModel.kt", "fleet": L + "FleetNotify.kt", "bg": L + "BackgroundApps.kt",
    "shade": "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/launcher/ShadeCard.kt",
    "robo": "aa_cloud-superapp/app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyCardModel2088Test.kt",
}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]

def m1(f):
    s = code(f["model"])
    return need("NotifyCardModel", s, ["const val COLLAPSED_ROWS = 1\n", "const val EXPANDED_1_ROWS = 13\n",
        "rows(lines).take(COLLAPSED_ROWS)", "rows(lines).take(EXPANDED_1_ROWS)", "expanded1(lines).joinToString(\"\\n\")",
        "lines.filter { it.isNotBlank() }"])

def m2(f):
    bad = []
    # the hub group header's collapsed row names every running app on ONE line (" · "): still one row
    for k, n_text, n_big in (("fleet", 3, 3), ("bg", 2, 2)):
        s = code(f[k])
        texts = re.findall(r"\.setContentText\(([^\n]*)", s)
        own = [t for t in texts if not t.startswith("NotifyCardModel.collapsed(lines)") and not (k == "bg" and t == 'lines.joinToString(" · "))')]
        if own: bad.append("%s writes its own content text: %r" % (FILES[k], own))
        if len(texts) != n_text: bad.append("%s has %d content texts, want %d" % (FILES[k], len(texts), n_text))
        bigs = re.findall(r"\.bigText\(([^\n]*)", s) + re.findall(r"\.forEach \{ (?:st|style)\.addLine", s)
        if len(bigs) != n_big: bad.append("%s has %d big styles, want %d" % (FILES[k], len(bigs), n_big))
        for t in re.findall(r"\.bigText\(([^\n]*)", s):
            if not t.startswith("NotifyCardModel.bigText(lines)"): bad.append("%s writes its own big text: %r" % (FILES[k], t))
        for m in re.finditer(r"([^\n]*)\.forEach \{ (?:st|style)\.addLine", s):
            if "NotifyCardModel.expanded1(lines)" not in m.group(1): bad.append("%s adds its own inbox lines" % FILES[k])
    return bad

def m3(f):
    s = code(f["shade"])
    bad = need("CardStage", s, ["COLLAPSED(NotifyCardModel.COLLAPSED_ROWS), EXPANDED_1(NotifyCardModel.EXPANDED_1_ROWS), EXPANDED_2(Int.MAX_VALUE);",
        "import com.diegonmarcos.superapp.core.NotifyCardModel"])
    if re.search(r"(COLLAPSED|EXPANDED_1)\(\d+\)", s): bad.append("CardStage has a literal limit")
    return bad

def m4(f):
    return need("NotifyCardModel2088Test", f["robo"], ["fun `A1 the in-app stages are the model`", "fun `A2 a keep-alive posts collapsed and big style",
        "fun `A3 the hub child and summary post", "fun `A4 expanded-2 loses nothing`", "// planted: a 14-row big style, a two-row collapsed text"])

TESTS = [("M1 model", m1), ("M2 builders", m2), ("M3 in_app", m3), ("M4 proofs", m4)]

MUT = [
    ("big style allows 14 rows", "M1 model", "model", "const val EXPANDED_1_ROWS = 13\n", "const val EXPANDED_1_ROWS = 14\n"),
    ("collapsed allows 2 rows", "M1 model", "model", "const val COLLAPSED_ROWS = 1\n", "const val COLLAPSED_ROWS = 2\n"),
    ("expanded1 uncapped", "M1 model", "model", "rows(lines).take(EXPANDED_1_ROWS)", "rows(lines)"),
    ("keep-alive back to every line", "M2 builders", "fleet", ".setStyle(NotificationCompat.BigTextStyle().bigText(NotifyCardModel.bigText(lines)))\n            .setOngoing(true)",
        ".setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString(\"\\n\")))\n            .setOngoing(true)"),
    ("data widget its own content text", "M2 builders", "fleet", ".setContentText(NotifyCardModel.collapsed(lines))\n            .setOngoing(pinned)", ".setContentText(lines.firstOrNull())\n            .setOngoing(pinned)"),
    ("background summary every inbox line", "M2 builders", "fleet", "NotifyCardModel.expanded1(lines).forEach { st.addLine(it) }", "lines.forEach { st.addLine(it) }"),
    ("hub summary collapsed on many rows", "M2 builders", "bg", '.setContentText(lines.joinToString(" · "))', '.setContentText(lines.joinToString("\\n"))'),
    ("hub child every line", "M2 builders", "bg", ".bigText(NotifyCardModel.bigText(lines))", ".bigText(lines.joinToString(\"\\n\"))"),
    ("hub summary every line", "M2 builders", "bg", "NotifyCardModel.expanded1(lines).forEach { style.addLine(it) }", "lines.forEach { style.addLine(it) }"),
    ("in-app stage a literal 13", "M3 in_app", "shade", "EXPANDED_1(NotifyCardModel.EXPANDED_1_ROWS)", "EXPANDED_1(13)"),
    ("the builder case dropped", "M4 proofs", "robo", "fun `A2 a keep-alive posts collapsed and big style", "fun `A2"),
    ("the planted rows dropped", "M4 proofs", "robo", "// planted: a 14-row big style, a two-row collapsed text", "// planted"),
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
