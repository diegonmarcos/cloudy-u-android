#!/usr/bin/env bash
# Tester (#2090, owner order): SuperApp Notify > Boards > Me is exactly four dense tables, Nav, Health, Money, Media, fed from Cloud
# Me > Pers > Trackers (#2089: Cloud Me's fleet door, op trackers/<id>). Static contract over the sources (the render is measured by
# MeBoard2090Test); each check is proven red by a mutation of an in-memory copy.
#   B1 declared   build.json::ui.me_board: the four tables in order, each table's page == the page Cloud Me publishes for its
#                 dataset (ac_cloud-me/build.json::ui.published_datasets), the source is Cloud Me's door, Money's mock label,
#                 Media's Cloud Gallery fallback
#   B2 removed    boards.stack_my-pm is the one board_me_trackers panel; the three removed panels are recorded in
#                 test/data/me-board-removed-2090.json; Notify's boards-me still mirrors boards/my-pm
#   B3 code       MeBoard reads the baked declaration (no list in Kotlin), the header link is extapp:cloud-me#page:<page>, the mock
#                 label follows the published mock flag, Media falls back to ONE link row; the kind is dispatched; the declaration is the served dataset me-board (gen-ui-datasets.py, #1477), no BuildConfig bake
#   B4 no_copy    no Trackers data is copied into the SuperApp (its sources and assets carry none of Cloud Me's published rows)
#   B5 proofs     MeBoard2090Test's cases and planted defects
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import json, os, re, sys
ROOT = os.environ["ROOT"]; A = "aa_cloud-superapp/"; L = A + "app/src/main/java/com/diegonmarcos/superapp/"
FILES = {
    "bj": A + "build.json", "me_bj": "ac_cloud-me/build.json", "removed": A + "test/data/me-board-removed-2090.json",
    "model": L + "boards/MeBoard.kt", "view": L + "launcher/BoardsReportPanels.kt", "panels": L + "launcher/AggregatorPanels.kt",
    "gradle": A + "app/build.gradle", "dataset": "data/fleet/me-board.json", "seed": A + "app/src/main/assets/seed/me-board.json",
    "manifest": "data/fleet/manifest.json", "robo": A + "app/src/test/java/com/diegonmarcos/superapp/boards/MeBoard2090Test.kt",
}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]
FOUR = [("nav", "Nav"), ("health", "Health"), ("money", "Money"), ("media", "Media")]

def b1(f):
    try:
        mb = json.loads(f["bj"])["ui"]["me_board"]; pub = json.loads(f["me_bj"])["ui"]["published_datasets"]
    except Exception as e: return ["build.json: %r" % e]
    bad = []
    t = mb.get("tables", [])
    if [(x.get("id"), x.get("label")) for x in t] != FOUR: bad.append("tables %r" % [(x.get("id"), x.get("label")) for x in t])
    pages = {d["id"]: d.get("page") for d in pub.get("datasets", [])}
    for x in t:
        if pages.get(x.get("dataset")) != x.get("page"): bad.append("%s page %r, Cloud Me publishes %r" % (x.get("id"), x.get("page"), pages.get(x.get("dataset"))))
    src = mb.get("source", {})
    if (src.get("package"), src.get("op_prefix")) != (pub.get("authority", "").removesuffix(".fleet"), pub.get("group", "") + "/"):
        bad.append("source %r is not Cloud Me's door %r" % (src, pub.get("authority")))
    by = {x.get("id"): x for x in t}
    if not by.get("money", {}).get("mock_label"): bad.append("Money has no mock label")
    if by.get("media", {}).get("fallback") != "extapp:cloud-gallery": bad.append("Media's fallback is not Cloud Gallery")
    return bad

def b2(f):
    j = json.loads(f["bj"]); bad = []
    boards = next(s for s in j["ui"]["sections"] if s["id"] == "boards")
    if [p.get("kind") for p in boards.get("stack_my-pm", [])] != ["board_me_trackers"]: bad.append("stack_my-pm %r" % [p.get("kind") for p in boards.get("stack_my-pm", [])])
    rec = json.loads(f["removed"]).get("removed_panels", [])
    if [(p.get("title"), p.get("kind")) for p in rec] != [("MyBuro/MyFin", "open_link"), ("MyHealth", "board_steps"), ("MyTrips", "board_timeline")]:
        bad.append("the removal record changed: %r" % [p.get("title") for p in rec])
    comm = next(s for s in j["ui"]["sections"] if s["id"] == "communication")
    if next((p for p in comm["pages"] if p["id"] == "boards-me"), {}).get("mirror_page") != "boards/my-pm": bad.append("Notify boards-me no longer mirrors boards/my-pm")
    return bad

def b3(f):
    m = code(f["model"]); v = code(f["view"])
    bad = need("MeBoard", m, ['"extapp:cloud-me#page:$page"', 'const val DATASET = "me-board"', 'const val SEED = "seed/me-board.json"', "FleetData.get(app, DATASET) { parse(it) }", "board.source.opPrefix + d.dataset",
        'r.value.optBoolean("mock", false) || data.optBoolean("mock", false)', 'Table(d, listOf(Row("Cloud Gallery", "Open", target)))',
        'src.optJSONArray("ops")?.optJSONObject(0)'])
    if re.search(r'"(Nav|Health|Money|Media)"', m): bad.append("MeBoard names a table in Kotlin")
    bad += need("MeTrackersView", v, ["clickable { onOpen(t.decl.link) }", "if (t.mock) MockBadge(t.decl.mockLabel", "MeBoard.tables(MeBoard.declared(ctx), s::fleetJson)",
        "for (t in tables) {"])
    bad += need("AggregatorPanels", code(f["panels"]), ['"board_me_trackers" -> BoardMeTrackersBody(state, onOpen)'])
    if "UI_ME_BOARD_B64" in f["gradle"] or "UI_ME_BOARD_B64" in m: bad.append("the declaration is baked into BuildConfig again")
    try:
        mb = json.loads(f["bj"])["ui"]["me_board"]; ds = json.loads(f["dataset"])
        if ds.get("source") != mb.get("source") or ds.get("tables") != mb.get("tables"): bad.append("data/fleet/me-board.json is not build.json::ui.me_board (run gen-ui-datasets.py gen)")
        if f["seed"] != f["dataset"]: bad.append("the seed is not a byte copy of the served dataset")
        if "com.diegonmarcos.superapp" not in json.loads(f["manifest"])["shared"]["me-board"]["consumers"]: bad.append("manifest does not serve me-board to the SuperApp")
    except Exception as e: bad.append("me-board dataset: %r" % e)
    return bad

def b4(f):
    bad = []
    try:
        rows = [r.get("merchant") for r in json.load(open(os.path.join(ROOT, "ac_cloud-me/data/web/trackers/money-mock.json")))["rows"]]
    except Exception as e: return ["Cloud Me's money dataset: %r" % e]
    probe = sorted(set(rows))[:3]
    for base in ("app/src/main",):
        for dp, _, fs in os.walk(os.path.join(ROOT, A, base)):
            for n in fs:
                if not n.endswith((".kt", ".json", ".xml")): continue
                t = open(os.path.join(dp, n), encoding="utf-8", errors="ignore").read()
                if any(p and p in t for p in probe): bad.append("%s carries Cloud Me's Trackers rows" % os.path.join(dp, n))
    if '"merchant"' in f["model"] and "Mercado" in f["model"]: bad.append("MeBoard carries money rows")
    return bad

def b5(f):
    return need("MeBoard2090Test", f["robo"], ["fun `E1 the four tables in the declared order`", "fun `E2 every header opens its Trackers page`",
        "fun `E3 nothing else is rendered`", "fun `E3 planted a stray text on the board is red`", "fun `E4 mock label, media link row, nav from the descriptor`",
        "// planted: a table missing, two swapped", "// planted: a header that opens Cloud Me's home", "// planted: the label shown without mock data"])

TESTS = [("B1 declared", b1), ("B2 removed", b2), ("B3 code", b3), ("B4 no_copy", b4), ("B5 proofs", b5)]

MUT = [
    ("Money before Health", "B1 declared", "bj", '            {"id": "health", "label": "Health", "dataset": "health", "page": "pers/trk-health"},\n            {"id": "money", "label": "Money", "dataset": "money", "page": "pers/trk-money", "mock_label": "Mock data"},\n',
        '            {"id": "money", "label": "Money", "dataset": "money", "page": "pers/trk-money", "mock_label": "Mock data"},\n            {"id": "health", "label": "Health", "dataset": "health", "page": "pers/trk-health"},\n'),
    ("a fifth table", "B1 declared", "bj", '"fallback": "extapp:cloud-gallery"}\n', '"fallback": "extapp:cloud-gallery"},\n            {"id": "x", "label": "X", "dataset": "x", "page": "pers/x"}\n'),
    ("Nav's header to the old Geo page", "B1 declared", "bj", '"page": "pers/trk-nav"}', '"page": "pers/geo-timeline"}'),
    ("Money loses its mock label", "B1 declared", "bj", ', "mock_label": "Mock data"}', '}'),
    ("a source other than Cloud Me", "B1 declared", "bj", '"package": "com.diegonmarcos.cloudme", "op_prefix": "trackers/"', '"package": "com.diegonmarcos.cloudnav", "op_prefix": "trackers/"'),
    ("an old panel back on Me", "B2 removed", "bj", '"kind": "board_me_trackers",', '"kind": "board_steps",'),
    ("the removal record loses MyTrips", "B2 removed", "removed", '"title": "MyTrips"', '"title": "Trips"'),
    ("the header opens Cloud Me's home", "B3 code", "model", '"extapp:cloud-me#page:$page"', '"extapp:cloud-me"'),
    ("the mock flag ignored", "B3 code", "model", 'r.value.optBoolean("mock", false) || data.optBoolean("mock", false)', 'false'),
    ("a table list in Kotlin", "B3 code", "model", "    data class Source(", '    val NAMES = listOf("Nav", "Health")\n    data class Source('),
    ("the header no longer a link", "B3 code", "view", "clickable { onOpen(t.decl.link) }", "clickable { }"),
    ("the mock label always shown", "B3 code", "view", "if (t.mock) MockBadge(t.decl.mockLabel", "if (true) Text(t.decl.mockLabel"),
    ("the kind not dispatched", "B3 code", "panels", '"board_me_trackers" -> BoardMeTrackersBody(state, onOpen)', '"board_me_trackers" -> BoardEmptyBody("")'),
    ("money rows copied into the model", "B4 no_copy", "model", "object MeBoard {", 'object MeBoard {\n    val ROWS = """{"merchant": "Mercado Central"}"""'),
    ("the served dataset not read", "B3 code", "model", "FleetData.get(app, DATASET) { parse(it) }", "null"),
    ("the seed drifted from the dataset", "B3 code", "seed", '"id": "money"', '"id": "moneyx"'),
    ("the dataset not regenerated", "B3 code", "dataset", '"label": "Health"', '"label": "Vitals"'),
    ("the stray-text case dropped", "B5 proofs", "robo", "fun `E3 planted a stray text on the board is red`", "fun `E3x`"),
    ("the planted link dropped", "B5 proofs", "robo", "// planted: a header that opens Cloud Me's home", "// planted"),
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
