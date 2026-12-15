#!/usr/bin/env bash
# Tester (#2060, owner order): SuperApp Notify > Cards. Persistents and Background are one group of the strip, and All,
# Persistents and Background draw every card through the one notification-centre card (launcher/ShadeCard.kt). Static
# contract over the sources (the render is measured by NotifyShadeCard2060Test); each check is proven red by a mutation of an
# in-memory copy.
#   S1 strip        Cards = All | Persistents Background | Cloudy Apps, Phone Apps, Configs: a bar before Persistents and before
#                   Cloudy Apps, none before Background; every page keeps its id, label, icon and panel (rule 16)
#   S2 component    NotifyCard is THE card and owns the #2088 three states: COLLAPSED (title + at most 1 row), EXPANDED_1 (at
#                   most 13 rows), EXPANDED_2 (all), the chevron cycling them, the buttons only once expanded, the gray
#                   (not running) surface; the container and the app row are PRIVATE to ShadeCard.kt and called only by it
#   S3 all          All: the app groups, the timeline items, the persistent badges (THE badge card), the live alarm cards
#   S4 persistent   Persistents: every badge is THE badge card (BadgeCardBody), its rows and buttons given to NotifyCard
#   S5 background   Background: one NotifyCard per declared app, gray when the app does not run
#   S6 no_own_card  none of these renderers draws a card container of its own (the card shape) nor calls the private parts
#   S7 proofs       NotifyShadeCard2060Test's and NotifyCardOneTest's cases, the build.json doc of the grouping
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import json, os, re, sys
ROOT = os.environ["ROOT"]; A = "aa_cloud-superapp/"; D = A + "app/src/main/java/com/diegonmarcos/superapp/launcher/"
FILES = {
    "bj": A + "build.json", "shade": D + "ShadeCard.kt", "notify": D + "AggregatorNotify.kt", "badges": D + "BadgeCards.kt",
    "bg": D + "BackgroundAppsPanel.kt", "alarms": D + "LiveAlarmCards.kt",
    "robo": A + "app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyShadeCard2060Test.kt",
    "one": A + "app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyCardOneTest.kt",
}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]

def body(src, fun):
    m = re.search(r"\n(?:@\w+[^\n]*\n)*(?:(?:private|internal) )?fun " + re.escape(fun) + r"\(", src)
    if not m: return ""
    n = re.search(r"\n(?:@Composable|@OptIn[^\n]*|(?:private |internal )?(?:fun|object|val|class|data class) )", src[m.end():])
    return src[m.start(): m.end() + (n.start() if n else len(src))]

def s1(f):
    try: c = next(s for s in json.loads(f["bj"])["ui"]["sections"] if s["id"] == "communication")
    except Exception as e: return ["build.json: %s" % e]
    bad = []
    cards = next((g for g in c.get("row_groups", []) if g["id"] == "cards"), {})
    want = ["my-rss", "notify-badges", "notify-background", "notify-cloudy", "notify-phone", "notify-configs"]
    if cards.get("pages") != want: bad.append("Cards order %r" % cards.get("pages"))
    pages = {p["id"]: p for p in c["pages"]}
    seps = [i for i in want if pages.get(i, {}).get("separator_before")]
    if seps != ["notify-badges", "notify-cloudy"]: bad.append("bars before %r (want Persistents and Cloudy Apps only)" % seps)
    keep = {"my-rss": ("All", "ic_p_sol_personal"), "notify-badges": ("Persistents", "ic_rss"), "notify-background": ("Background", "ic_p_sol_tools"),
            "notify-cloudy": ("Cloudy Apps", "ic_p_sol_cloud"), "notify-phone": ("Phone Apps", "ic_p_inbox"), "notify-configs": ("Configs", "ic_settings")}
    for k, v in keep.items():
        p = pages.get(k) or {}
        if (p.get("label"), p.get("icon")) != v or not p.get("facet"): bad.append("page %s changed: %r" % (k, p))
    for k, kind in (("stack_notify-badges", "notification_badges"), ("stack_notify-background", "background_apps")):
        if [x.get("kind") for x in c.get(k, [])] != [kind]: bad.append("%s %r" % (k, c.get(k)))
    if [x.get("kind") for x in c.get("stack_my-rss", [])] != ["notification_badges", "notification_center"]: bad.append("stack_my-rss changed")
    return bad

def s2(f):
    s = code(f["shade"])
    bad = need("ShadeCardBox", body(s, "ShadeCardBox"), ["private fun ShadeCardBox(", ".clip(NotifCard.shape).background(surface).semantics { shadeCardView = view }"])
    bad += need("ShadeCardHeader", body(s, "ShadeCardHeader"), ["private fun ShadeCardHeader(", "semantics { shadeCardHeader = appName }", "glyph()",
        'Text(" • $time"', "fontSize = NotifCard.nameSp", "trailing()"])
    bad += need("CardStage", s, ["COLLAPSED(NotifyCardModel.COLLAPSED_ROWS), EXPANDED_1(NotifyCardModel.EXPANDED_1_ROWS), EXPANDED_2(Int.MAX_VALUE);",
        "COLLAPSED -> EXPANDED_1; EXPANDED_1 -> EXPANDED_2; EXPANDED_2 -> COLLAPSED"])
    bad += need("NotifyCard", body(s, "NotifyCard"), ["internal fun NotifyCard(", "ShadeCardBox(view,", "ShadeCardHeader(",
        "rows.take(stage.maxRows).forEachIndexed", "if (stage != CardStage.COLLAPSED) {", "NotifyCardButtons(buttons", "onStage(stage.next())",
        "if (enabled) surface else NOTIFY_CARD_DISABLED", "semantics { notifyCardRow = i }"])
    bad += need("NotifyCardButtons", body(s, "NotifyCardButtons"), ["private fun NotifyCardButtons(", "Modifier.size(40.dp).clip(CircleShape)",
        "Text(a.label, color = NotifCard.meta", ".clickable(onClick = a.onClick)"])
    bad += need("ShadeCard.kt", s, ["fun ShadeCardChevron(", 'const val ALL = "all"', 'const val PERSISTENT = "persistent"', 'const val BACKGROUND = "background"'])
    if s.count("ShadeCardBox(") != 2 or s.count("ShadeCardHeader(") != 2: bad.append("the private parts are called outside NotifyCard")
    if s.count("NotifyCardButtons(") != 2: bad.append("the buttons are drawn outside NotifyCard")
    return bad

def s3(f):
    n = code(f["notify"]); b = code(f["badges"]); a = code(f["alarms"])
    bad = need("GroupBlock", body(n, "GroupBlock"), ["NotifyCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,", "stage = stage,", "rows = cardRows,",
        "val stage = state.groupStage(g.key)", "state.setGroupStage(g.key, stage.next())"])
    bad += need("Timeline", body(n, "Timeline"), ["NotifyCard(\n                    ShadeCard.ALL,", "rows = listOf(timelineRow("])
    bad += need("BadgeCards (All's summary)", body(b, "BadgeCards"), ["for (d in cards) androidx.compose.runtime.key(d.badge.id) { SummaryBadgeLine(d) }"])
    bad += need("SummaryBadgeLine", body(b, "SummaryBadgeLine"), ["BadgeCardBody(d, BadgeExpansion.card(stage), ShadeCard.ALL"])
    bad += need("LiveAlarmCards", body(a, "LiveAlarmCards"), ["NotifyCard(\n                ShadeCard.ALL,", "title = c.title,", "buttons = c.buttons.mapIndexed"])
    return bad

def s4(f):
    b = code(f["badges"])
    bad = need("BadgeCardBody", body(b, "BadgeCardBody"), ["NotifyCard(\n        view,", "rows = rows,", "buttons = actionButtons(d, hostView),",
        "stage = stage,", "if (!weather) rows += textRows("])
    bad += need("BadgeCard", body(b, "BadgeCard"), ["BadgeCardBody(d, stage, ShadeCard.PERSISTENT", "BadgeCollapse.setStage(ctx, d.badge.id, s)"])
    bad += need("actionButtons", body(b, "actionButtons"), ["d.actions.map { a ->", "NotifyCardButton(a.label, BadgeCardTags.action(d.badge.id, a.id)"])
    return bad

def s5(f):
    g = code(f["bg"])
    c = body(g, "BackgroundCard"); l = body(g, "BackgroundCardsList")
    bad = need("BackgroundCard", c, ["NotifyCard(\n        ShadeCard.BACKGROUND,", "enabled = c.running,", "title = c.title,",
        "rows = (listOf(c.text) + c.lines).filter { it.isNotBlank() }.map { textRow(it) } + listOfNotNull(c.graphic?.let { graphicRow(it, \"bg:graphic:$id\") }),", "BadgeCollapse.setStage(ctx, BackgroundTags.stageKey(id), s)"])
    bad += need("BackgroundCardsList", l, ["for (c in cards) androidx.compose.runtime.key(c.decl.id) { BackgroundCard(c) }", "NotifyBackground.cards(decls, live, media, listenerConnected"])
    return bad

def s6(f):
    bad = []
    for k in ("notify", "badges", "bg", "alarms"):
        src = code(f[k])
        if re.search(r"\.clip\(NotifCard\.shape\)", src): bad.append("%s draws a card container of its own" % FILES[k])
        if re.search(r"\bShadeCard(Box|Header)\(", src): bad.append("%s calls the card's private parts" % FILES[k])
    return bad

def s7(f):
    bad = need("NotifyShadeCard2060Test", f["robo"], ["C1 All draws", "C2 Persistents draws", "C3 Background draws", "C4 the app row has one height",
        "ShadeCard.View", "ShadeCard.Header"])
    bad += need("NotifyCardOneTest", f["one"], ["O1 All draws every card through NotifyCard", "O2 Persistents draws", "O3 Background draws",
        "O4 a card drawn by anything but NotifyCard is red", "planted-card", "text outside a NotifyCard", "O6 the three states", "planted: a card that shows 14 rows"])
    if '"_doc_row_groups_2060"' not in f["bj"]: bad.append("build.json lacks _doc_row_groups_2060")
    return bad

TESTS = [("S1 strip", s1), ("S2 component", s2), ("S3 all", s3), ("S4 persistent", s4), ("S5 background", s5), ("S6 no_own_card", s6), ("S7 proofs", s7)]

MUT = [
    ("a bar back between Persistents and Background", "S1 strip", "bj", '"icon": "ic_p_sol_tools",\n            "facet": true\n', '"icon": "ic_p_sol_tools",\n            "facet": true,\n            "separator_before": true\n'),
    ("no bar after the group", "S1 strip", "bj", '"icon": "ic_p_sol_cloud",\n            "facet": true,\n            "separator_before": true\n', '"icon": "ic_p_sol_cloud",\n            "facet": true\n'),
    ("Background renamed", "S1 strip", "bj", '"label": "Background",', '"label": "Background apps",'),
    ("the container loses its marker", "S2 component", "shade", ".background(surface).semantics { shadeCardView = view }", ".background(surface)"),
    ("the header loses the time", "S2 component", "shade", 'if (time != null) Text(" • $time"', 'if (false) Text(""'),
    ("the container made callable by any page", "S2 component", "shade", "private fun ShadeCardBox(", "internal fun ShadeCardBox("),
    ("EXPANDED_1 shows 14 rows", "S2 component", "shade", "EXPANDED_1(NotifyCardModel.EXPANDED_1_ROWS)", "EXPANDED_1(14)"),
    ("COLLAPSED shows two rows", "S2 component", "shade", "COLLAPSED(NotifyCardModel.COLLAPSED_ROWS), ", "COLLAPSED(2), "),
    ("the chevron skips a state", "S2 component", "shade", "EXPANDED_1 -> EXPANDED_2; EXPANDED_2 -> COLLAPSED", "EXPANDED_1 -> COLLAPSED; EXPANDED_2 -> COLLAPSED"),
    ("every row drawn in every state", "S2 component", "shade", "rows.take(stage.maxRows).forEachIndexed", "rows.forEachIndexed"),
    ("buttons on a collapsed card", "S2 component", "shade", "if (stage != CardStage.COLLAPSED) {\n            NotifyCardButtons", "if (true) {\n            NotifyCardButtons"),
    ("a not-running card not gray", "S2 component", "shade", "if (enabled) surface else NOTIFY_CARD_DISABLED", "surface"),
    ("GroupBlock draws another card", "S3 all", "notify", "        NotifyCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,", "        OwnCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,"),
    ("a group back to a two-state fold", "S3 all", "notify", "state.setGroupStage(g.key, stage.next())", "state.collapsedGroups[g.key] = open"),
    ("the summary lines back in a box of their own", "S3 all", "badges", "for (d in cards) androidx.compose.runtime.key(d.badge.id) { SummaryBadgeLine(d) }", "Column { for (d in cards) SummaryBadgeLine(d) }"),
    ("the All badge its own renderer", "S3 all", "badges", "BadgeCardBody(d, BadgeExpansion.card(stage), ShadeCard.ALL", "OwnSummary(d, BadgeExpansion.card(stage), ShadeCard.ALL"),
    ("the live alarm card its own buttons", "S3 all", "alarms", "buttons = c.buttons.mapIndexed", "footer = null, x = c.buttons.mapIndexed"),
    ("Persistents' rows drawn by the page", "S4 persistent", "badges", "        rows = rows,\n        buttons = actionButtons(d, hostView),", "        rows = emptyList(),\n        buttons = actionButtons(d, hostView),"),
    ("Persistents' buttons their own", "S4 persistent", "badges", "buttons = actionButtons(d, hostView),", "buttons = emptyList(),"),
    ("Background card never gray", "S5 background", "bg", "enabled = c.running,", "enabled = true,"),
    ("Background back to one row per notification", "S5 background", "bg", "for (c in cards) androidx.compose.runtime.key(c.decl.id) { BackgroundCard(c) }", "for (c in cards) for (l in c.lines) BackgroundCard(c)"),
    ("an own container in Background", "S6 no_own_card", "bg", "    val tint = appTint(pkg, c.decl.label)\n", "    val tint = appTint(pkg, c.decl.label)\n    Box(Modifier.clip(NotifCard.shape).background(NotifCard.surface))\n"),
    ("an own container on All", "S6 no_own_card", "notify", "internal fun GroupList(", "private val x = Modifier.clip(NotifCard.shape).background(NotifCard.surface)\ninternal fun GroupList("),
    ("the parity case dropped", "S7 proofs", "robo", "C3 Background draws", "C3 Background"),
    ("the planted card dropped", "S7 proofs", "one", "planted-card", "no-card"),
    ("the row-limit case dropped", "S7 proofs", "one", "planted: a card that shows 14 rows", "planted"),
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
