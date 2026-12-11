#!/usr/bin/env bash
# Tester (#2017, owner order 2026-12-11): Notify > Boards > Inboxes is a dense REPORT of unread counts for the five
# communication apps only; boards are not cards. Static contract over the sources (the render and the taps are
# InboxesBoard2017Test); each check is proven red by a mutation of an in-memory copy.
#   I1 apps      InboxesBoard.APPS is exactly cloud-mail, cloud-chat, cloud-matrix, cloud-dialer, cloud-superintel, each with the
#                packages ui.external_apps declares; tables() draws every one of them and nothing else (appOf filter)
#   I2 stack     boards.stack_msgs is the unread report alone; the removed cards are recorded verbatim in
#                test/data/inboxes-board-removed-2017.json (owner-named removal)
#   I3 no_card   the report renderer draws no card: no NotifyCard, no inbox / class card, no card shape
#   I4 links     the header opens the app's root (extapp:<id>), each child row its page (extapp:<id>#page:<kind>/<child>)
#   I5 proofs    InboxesBoard2017Test's four cases and their planted defects
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$APP"
exec python3 -I - <<'PY'
import json, os, re, sys
ROOT = os.environ["ROOT"]; M = "app/src/main/java/com/diegonmarcos/superapp/"
FILES = {"model": M + "boards/InboxesBoard.kt", "view": M + "launcher/BoardsReportPanels.kt", "bj": "build.json",
         "rec": "test/data/inboxes-board-removed-2017.json", "rep": M + "boards/InboxesReport.kt",
         "robo": "app/src/test/java/com/diegonmarcos/superapp/boards/InboxesBoard2017Test.kt"}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]
FIVE = ["cloud-mail", "cloud-chat", "cloud-matrix", "cloud-dialer", "cloud-superintel"]

def i1(f):
    m = code(f["model"])
    apps = re.findall(r'App\("([^"]+)", "([^"]+)", listOf\(([^)]*)\), "([^"]+)"\)', m)
    bad = [] if [a[0] for a in apps] == FIVE else ["APPS are %r" % [a[0] for a in apps]]
    try: ext = {e.get("id"): e for e in json.loads(f["bj"])["ui"]["external_apps"]}
    except Exception as e: return ["build.json: %s" % e]
    for a in apps:
        pk = set(x.strip().strip('"') for x in a[2].split(",") if x.strip())
        pk = set("com.diegonmarcos.comms.mail" if p == "Boards.MAIL_PKG" else p for p in pk)
        e = ext.get(a[0]) or {}
        decl = set(e.get(k) for k in ("package", "hub_package", "alt_package", "install_package") if e.get(k))
        if pk != decl: bad.append("%s packages %r vs ui.external_apps %r" % (a[0], sorted(pk), sorted(decl)))
    bad += need("tables()", m, ["fun tables(", "APPS.map { app ->", "items.filter { it.pkg in app.packages && it.unread }"])
    return bad

def i2(f):
    try: b = json.loads(f["bj"]); rec = json.loads(f["rec"])
    except Exception as e: return ["json: %s" % e]
    sec = next(s for s in b["ui"]["sections"] if s["id"] == "boards")
    bad = [] if [p.get("kind") for p in sec.get("stack_msgs", [])] == ["board_unread_report"] else ["stack_msgs is %r" % [p.get("kind") for p in sec.get("stack_msgs", [])]]
    if [p.get("kind") for p in rec.get("removed_panels", [])] != ["board_inbox"] + ["class_inbox"] * 5: bad.append("the removal record is %r" % [p.get("kind") for p in rec.get("removed_panels", [])])
    return bad

def i3(f):
    v = code(f["view"])
    start = v.index("internal fun InboxesDashView(") if "internal fun InboxesDashView(" in v else -1
    body = v[start:v.index("private val GRID", start)] if start >= 0 else ""
    bad = [] if body else ["no InboxesDashView"]
    for t in ("NotifyCard(", "InboxGroupCard(", "ClassInboxBody(", "BoardInboxBody(", "NotifCard.shape", "NotifCard.surface", "KitCard(", "Card("):
        if t in body.replace("BoardReportTags", ""): bad.append("the report draws a card: %s" % t)
    bad += need("BoardUnreadReportBody", v, ["InboxesDashView(tables, System.currentTimeMillis(), onOpen)", '"unread/report"'])
    return bad

def i4(f):
    v = code(f["view"]); m = code(f["model"]); r = code(f["rep"])
    bad = need("InboxesDashView", v, [".clickable { onOpen(t.root) }", ".testTag(BoardReportTags.header(t.id))",
        ".clickable { onOpen(r.target) }", ".testTag(BoardReportTags.row(t.id, g.name, r.label))", "for (r in unread)"])
    bad += need("InboxesBoard", m, ['val root: String get() = "extapp:$extId"'])
    bad += need("InboxesReport", r, ["Row(displayName(it.name, it.kind.ifBlank { \"folder\" }, unnamed), it.unread, it.newest, it.kind, link(root, it.target))".replace('\\"', '"'),
        'fun link(root: String, target: String): String = if (target.isBlank()) root else "$root#page:${target.trimStart(\'/\')}"'.replace("\\'", "'")])
    return bad

def i5(f):
    return need("InboxesBoard2017Test", f["robo"], ["I1 the app set is exactly", "I2 every other app is removed", "I3 no card composable",
        "I4 every row opens its app", "planted: a sixth app", "planted: a table for a non-communication app", "planted: a card drawn on the board",
        "planted: a child that links to the app's root"])

TESTS = [("I1 apps", i1), ("I2 stack", i2), ("I3 no_card", i3), ("I4 links", i4), ("I5 proofs", i5)]
MUT = [
    ("a sixth app", "I1 apps", "model", '        App("cloud-superintel"', '        App("cloud-news", "Cloud News", listOf("com.diegonmarcos.cloudnews"), "feed"),\n        App("cloud-superintel"'),
    ("Cloud SI dropped", "I1 apps", "model", '        App("cloud-superintel", "Cloud SI", listOf("com.diegonmarcos.cloudsuperintel"), "group"),\n', ""),
    ("Messenger loses Element", "I1 apps", "model", 'listOf("com.diegonmarcos.comms.matrix", "io.element.android.x")', 'listOf("com.diegonmarcos.comms.matrix")'),
    ("every app reaches the board", "I1 apps", "model", "items.filter { it.pkg in app.packages && it.unread }", "items.filter { it.unread }"),
    ("the All inboxes card back", "I2 stack", "bj", '"subtitle": "Communication apps > folder, channel, group"\n          }', '"subtitle": "Communication apps > folder, channel, group"\n          },\n          {\n            "kind": "board_inbox",\n            "title": "All inboxes"\n          }'),
    ("the removal record lost a card", "I2 stack", "rec", '"kind": "board_inbox"', '"kind": "board_inboxX"'),
    ("a card in the report", "I3 no_card", "view", "        for (t in tables) {\n", "        for (t in tables) {\n            NotifyCard(ShadeCard.OTHER, glyph = {}, appName = t.app.label)\n"),
    ("the tables on the card surface", "I3 no_card", "view", "val shape = RoundedCornerShape(14.dp)\n", "val shape = NotifCard.shape\n"),
    ("the header opens nothing", "I4 links", "view", ".clickable { onOpen(t.root) }", ".clickable { }"),
    ("a child opens the root", "I4 links", "rep", "it.kind, link(root, it.target))", "it.kind, root)"),
    ("the child link drops its page", "I4 links", "rep", '"$root#page:${target.trimStart(\'/\')}"', '"$root#"'),
    ("the planted card case dropped", "I5 proofs", "robo", "planted: a card drawn on the board", "a card"),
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
