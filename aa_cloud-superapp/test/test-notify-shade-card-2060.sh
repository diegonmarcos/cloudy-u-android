#!/usr/bin/env bash
# Tester (#2060, owner order): SuperApp Notify > Cards. Persistents and Background are one group of the strip, and All,
# Persistents and Background draw every card through the one notification-centre card (launcher/ShadeCard.kt). Static
# contract over the sources (the render is measured by NotifyShadeCard2060Test); each check is proven red by a mutation of an
# in-memory copy.
#   S1 strip        Cards = All | Persistents Background | Cloudy Apps, Phone Apps, Configs: a bar before Persistents and before
#                   Cloudy Apps, none before Background; every page keeps its id, label, icon and panel (rule 16)
#   S2 component    ShadeCardBox is the one container (surface, 28 dp corners, the view in its semantics), ShadeCardHeader the one
#                   app row (glyph, name, time, the header in its semantics), with the chevron, the entry and the action pills
#   S3 all          All: the app groups, the timeline, the persistent summary box and line, the live alarm cards use them
#   S4 persistent   Persistents: the opened and the folded badge card use them (the opened one still the one BadgeCardBody)
#   S5 background   Background: every app row uses them (header, chevron, entries, action pills; the fold remembered)
#   S6 no_own_card  none of these renderers draws a card container of its own (clip to the card shape + the card surface)
#   S7 proofs       NotifyShadeCard2060Test's cases, the build.json doc of the grouping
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
    bad = need("ShadeCardBox", body(s, "ShadeCardBox"), [".clip(NotifCard.shape).background(surface).semantics { shadeCardView = view }"])
    bad += need("ShadeCardHeader", body(s, "ShadeCardHeader"), ["semantics { shadeCardHeader = appName }", "glyph()", 'Text(" • $time"',
        "fontSize = NotifCard.nameSp", "trailing()"])
    bad += need("ShadeCard.kt", s, ["fun ShadeCardChevron(", "fun ShadeCardEntry(", "fun ShadeCardActions(", 'const val ALL = "all"',
        'const val PERSISTENT = "persistent"', 'const val BACKGROUND = "background"', "val radius = 28.dp" if False else "NotifCard.shape"])
    return bad

def s3(f):
    n = code(f["notify"]); b = code(f["badges"]); a = code(f["alarms"])
    bad = need("GroupBlock", body(n, "GroupBlock"), ["ShadeCardBox(if (shade) ShadeCard.ALL else ShadeCard.OTHER)", "ShadeCardHeader(", "ShadeCardChevron("])
    bad += need("Timeline", body(n, "Timeline"), ["ShadeCardBox(ShadeCard.ALL", "ShadeCardHeader("])
    bad += need("BadgeCards (All's summary)", body(b, "BadgeCards"), ["ShadeCardBox(ShadeCard.ALL)"])
    bad += need("SummaryBadgeLine", body(b, "SummaryBadgeLine"), ["ShadeCardHeader(", "BadgeCardBody(d, onChevron = step)"])
    bad += need("LiveAlarmCards", body(a, "LiveAlarmCards"), ["ShadeCardBox(ShadeCard.ALL", "ShadeCardHeader(", "ShadeCardEntry(", "ShadeCardActions("])
    return bad

def s4(f):
    b = code(f["badges"])
    bad = need("BadgeCardBody", body(b, "BadgeCardBody"), ["ShadeCard.PERSISTENT,", "ShadeCardHeader(", "ShadeCardChevron(expanded = true"])
    bad += need("CollapsedBadgeCard", body(b, "CollapsedBadgeCard"), ["ShadeCardBox(ShadeCard.PERSISTENT", "ShadeCardHeader(", "ShadeCardChevron(expanded = false"])
    bad += need("BadgeCard", body(b, "BadgeCard"), ["BadgeCardBody(d, flip)", "CollapsedBadgeCard(d, accent, icon, flip)"])
    return bad

def s5(f):
    g = code(f["bg"])
    r = body(g, "BackgroundRow"); l = body(g, "BackgroundCardLine")
    bad = need("BackgroundRow", r, ["ShadeCardBox(ShadeCard.BACKGROUND,", "ShadeCardHeader(", "ShadeCardChevron(expanded = !collapsed",
        "BadgeCollapse.set(ctx, BackgroundTags.foldKey(r.pkg), collapsed)", "ShadeCardActions(", "BackgroundCardLine(r.pkg, i, r.cards[i])",
        "else r.cards.indices.toList()"])
    bad += need("BackgroundCardLine", l, ["ShadeCardEntry(", "ShadeCardActions(l.actions.map", "text = l.text", "lines = l.lines",
        "R.string.bg_card_not_posted", "R.string.bg_controls_declared"])
    return bad

def s6(f):
    bad = []
    for k in ("notify", "badges", "bg", "alarms"):
        if re.search(r"\.clip\(NotifCard\.shape\)\s*\.background\(", code(f[k])): bad.append("%s draws a card container of its own" % FILES[k])
    return bad

def s7(f):
    bad = need("NotifyShadeCard2060Test", f["robo"], ["C1 All draws", "C2 Persistents draws", "C3 Background draws", "C4 the app row has one height",
        "ShadeCard.View", "ShadeCard.Header"])
    if '"_doc_row_groups_2060"' not in f["bj"]: bad.append("build.json lacks _doc_row_groups_2060")
    return bad

TESTS = [("S1 strip", s1), ("S2 component", s2), ("S3 all", s3), ("S4 persistent", s4), ("S5 background", s5), ("S6 no_own_card", s6), ("S7 proofs", s7)]

MUT = [
    ("a bar back between Persistents and Background", "S1 strip", "bj", '"icon": "ic_p_sol_tools",\n            "facet": true\n', '"icon": "ic_p_sol_tools",\n            "facet": true,\n            "separator_before": true\n'),
    ("no bar after the group", "S1 strip", "bj", '"icon": "ic_p_sol_cloud",\n            "facet": true,\n            "separator_before": true\n', '"icon": "ic_p_sol_cloud",\n            "facet": true\n'),
    ("Background renamed", "S1 strip", "bj", '"label": "Background",', '"label": "Background apps",'),
    ("the container loses its marker", "S2 component", "shade", ".background(surface).semantics { shadeCardView = view }", ".background(surface)"),
    ("the header loses the time", "S2 component", "shade", 'if (time != null) Text(" • $time"', 'if (false) Text(""'),
    ("GroupBlock draws its own box", "S3 all", "notify", "ShadeCardBox(if (shade) ShadeCard.ALL else ShadeCard.OTHER)", "Column(Modifier.fillMaxWidth())"),
    ("the summary box its own", "S3 all", "badges", "ShadeCardBox(ShadeCard.ALL) {", "Column(Modifier.fillMaxWidth()) {"),
    ("the live alarm card its own", "S3 all", "alarms", "ShadeCardBox(ShadeCard.ALL, outer", "Column(Modifier.fillMaxWidth(), outer"),
    ("Persistents' header its own", "S4 persistent", "badges", "        ShadeCardHeader(\n            glyph = { Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(NotifCard.headerIcon)) },\n            appName = d.appName,\n            time =", "        OwnHeaderRow(\n            glyph = { Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(NotifCard.headerIcon)) },\n            appName = d.appName,\n            time ="),
    ("the folded card its own", "S4 persistent", "badges", "ShadeCardBox(ShadeCard.PERSISTENT, modifier = Modifier.clickable(onClick = flip)", "Column(Modifier.clickable(onClick = flip)"),
    ("the opened card off the component", "S4 persistent", "badges", "        ShadeCard.PERSISTENT,\n", "        ShadeCard.OTHER,\n"),
    ("Background row its own", "S5 background", "bg", "ShadeCardBox(ShadeCard.BACKGROUND,\n", "Column(\n"),
    ("Background cannot fold", "S5 background", "bg", "ShadeCardChevron(expanded = !collapsed", "ShadeCardChevron(expanded = true"),
    ("Background loses cards when opened", "S5 background", "bg", "else r.cards.indices.toList()", "else listOf(0)"),
    ("a card's buttons dropped", "S5 background", "bg", "ShadeCardActions(l.actions.map", "listOf(l.actions.map"),
    ("a declared-only card loses its controls", "S5 background", "bg", "R.string.bg_controls_declared", "R.string.bg_card_undeclared"),
    ("an own container in Background", "S6 no_own_card", "bg", "    val stacked = r.cards.size > 1\n", "    val stacked = r.cards.size > 1\n    Box(Modifier.clip(NotifCard.shape).background(NotifCard.surface))\n"),
    ("an own container on All", "S6 no_own_card", "notify", "internal fun GroupList(", "private val x = Modifier.clip(NotifCard.shape).background(NotifCard.surface)\ninternal fun GroupList("),
    ("the parity case dropped", "S7 proofs", "robo", "C3 Background draws", "C3 Background"),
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
