#!/usr/bin/env bash
# Tester (#2060, owner order): SuperApp Notify > Cards. Persistents and Background are one group of the strip, and All,
# Persistents and Background draw every card through the one notification-centre card (launcher/ShadeCard.kt). Static
# contract over the sources (the render is measured by NotifyShadeCard2060Test); each check is proven red by a mutation of an
# in-memory copy.
#   S1 strip        Cards = All | Persistents Background | Cloudy Apps, Phone Apps, Configs: a bar before Persistents and before
#                   Cloudy Apps, none before Background; every page keeps its id, label, icon and panel (rule 16)
#   S2 component    NotifyCard is THE card: the container (surface, 28 dp corners, the view in its semantics) and the app row
#                   (glyph, name, time, the header in its semantics) are PRIVATE to ShadeCard.kt and called only by NotifyCard;
#                   its body is NotifyCardText (headline, text, progress, sub text, lines) and NotifyCardButtons
#   S3 all          All: the app groups, the timeline items, the persistent summary lines, the live alarm cards are NotifyCards
#   S4 persistent   Persistents: the opened and the folded badge card are NotifyCards (the opened one still the one BadgeCardBody)
#   S5 background   Background: every card is a NotifyCard exactly as a Persistents badge card (one card per background card,
#                   opened: NotifyCardText + NotifyCardButtons, folded: the one-line form, the fold remembered per card)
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
    bad += need("NotifyCard", body(s, "NotifyCard"), ["internal fun NotifyCard(", "ShadeCardBox(view,", "ShadeCardHeader(", "body()"])
    bad += need("NotifyCardText", body(s, "NotifyCardText"), ["Text(headline", "fontSize = 26.sp", "Text(sub", "Text(subText", "for (l in lines)"])
    bad += need("NotifyCardButtons", body(s, "NotifyCardButtons"), ["Modifier.size(40.dp).clip(CircleShape)", "Text(a.label, color = NotifCard.meta", ".clickable(onClick = a.onClick)"])
    bad += need("ShadeCard.kt", s, ["fun ShadeCardChevron(", 'const val ALL = "all"', 'const val PERSISTENT = "persistent"', 'const val BACKGROUND = "background"'])
    if s.count("ShadeCardBox(") != 2 or s.count("ShadeCardHeader(") != 2: bad.append("the private parts are called outside NotifyCard")
    return bad

def s3(f):
    n = code(f["notify"]); b = code(f["badges"]); a = code(f["alarms"])
    bad = need("GroupBlock", body(n, "GroupBlock"), ["NotifyCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,", "ShadeCardChevron("])
    bad += need("Timeline", body(n, "Timeline"), ["NotifyCard(\n                    ShadeCard.ALL,", "NotifRowItem("])
    bad += need("BadgeCards (All's summary)", body(b, "BadgeCards"), ["for (d in cards) androidx.compose.runtime.key(d.badge.id) { SummaryBadgeLine(d) }"])
    bad += need("SummaryBadgeLine", body(b, "SummaryBadgeLine"), ["NotifyCard(\n        ShadeCard.ALL,", "oneLine =", "BadgeCardBody(d, onChevron = step)"])
    bad += need("LiveAlarmCards", body(a, "LiveAlarmCards"), ["NotifyCard(\n                ShadeCard.ALL,", "NotifyCardText(headline = c.title, sub = c.text)", "NotifyCardButtons("])
    return bad

def s4(f):
    b = code(f["badges"])
    bad = need("BadgeCardBody", body(b, "BadgeCardBody"), ["NotifyCard(\n        ShadeCard.PERSISTENT,", "NotifyCardText(", "ShadeCardChevron(expanded = true", "ActionRow(d, accent, hostView)"])
    bad += need("CollapsedBadgeCard", body(b, "CollapsedBadgeCard"), ["NotifyCard(\n        ShadeCard.PERSISTENT,", "oneLine =", "ShadeCardChevron(expanded = false"])
    bad += need("BadgeCard", body(b, "BadgeCard"), ["BadgeCardBody(d, flip)", "CollapsedBadgeCard(d, accent, icon, flip)"])
    bad += need("ActionRow", body(b, "ActionRow"), ["NotifyCardButtons(d.actions.map"])
    return bad

def s5(f):
    g = code(f["bg"])
    r = body(g, "BackgroundRow"); c = body(g, "BackgroundCard"); l = body(g, "BackgroundAppsList")
    bad = need("BackgroundRow", r, ["r.cards.indices.forEach { i -> androidx.compose.runtime.key(i) { BackgroundCard(r, i) } }", "BackgroundTags.state(r.pkg)",
        "getLaunchIntentForPackage(r.pkg)", "Settings.ACTION_APP_NOTIFICATION_SETTINGS", "R.string.bg_not_declared"])
    bad += need("BackgroundCard", c, ["NotifyCard(ShadeCard.BACKGROUND, glyph = glyph, appName = r.label, modifier = card.clickable(onClick = flip),",
        "oneLine =", "ShadeCardChevron(expanded = false", "ShadeCardChevron(expanded = true",
        "NotifyCard(ShadeCard.BACKGROUND, glyph = glyph, appName = r.label, time = if (l != null) \"live\" else \"not posted\",",
        "BadgeCollapse.set(ctx, BackgroundTags.foldKey(pkg, i), collapsed)", "NotifyCardText(headline = title, sub = sub, subText = subText, lines = lines)",
        "NotifyCardButtons(buttons, tint)", "l.lines.forEach", "a.intent?.send()", "R.string.bg_card_not_posted", "R.string.bg_controls_declared",
        "R.string.bg_flag_foreground", "R.string.bg_posted_at", "d?.what"])
    bad += need("BackgroundAppsList", l, ["NotifyCard(ShadeCard.BACKGROUND, glyph = { AppGlyph(ctx.packageName", "R.string.bg_listener_off", "s.rows.forEach { BackgroundRow(it) }"])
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
        "O4 a card drawn by anything but NotifyCard is red", "planted-card", "text outside a NotifyCard", "O5 the card's container"])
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
    ("the card's buttons drop the label", "S2 component", "shade", "            Text(a.label, color = NotifCard.meta", "            Box(Modifier"),
    ("GroupBlock draws another card", "S3 all", "notify", "        NotifyCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,", "        OwnCard(\n            if (shade) ShadeCard.ALL else ShadeCard.OTHER,"),
    ("the summary lines back in a box of their own", "S3 all", "badges", "for (d in cards) androidx.compose.runtime.key(d.badge.id) { SummaryBadgeLine(d) }", "Column { for (d in cards) SummaryBadgeLine(d) }"),
    ("the live alarm card its own text", "S3 all", "alarms", "NotifyCardText(headline = c.title, sub = c.text)", "Text(c.title)"),
    ("Persistents' opened card off the component", "S4 persistent", "badges", "    NotifyCard(\n        ShadeCard.PERSISTENT,\n        glyph = { Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(NotifCard.headerIcon)) },\n        appName = d.appName,\n        time =", "    OwnCard(\n        ShadeCard.PERSISTENT,\n        glyph = { Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(NotifCard.headerIcon)) },\n        appName = d.appName,\n        time ="),
    ("Persistents' buttons their own", "S4 persistent", "badges", "NotifyCardButtons(d.actions.map", "OwnButtons(d.actions.map"),
    ("Background card its own text", "S5 background", "bg", "NotifyCardText(headline = title, sub = sub, subText = subText, lines = lines)", "Text(title)"),
    ("Background cannot fold", "S5 background", "bg", "ShadeCardChevron(expanded = false", "ShadeCardChevron(expanded = true"),
    ("Background back to one row per app", "S5 background", "bg", "r.cards.indices.forEach { i -> androidx.compose.runtime.key(i) { BackgroundCard(r, i) } }", "BackgroundCard(r, 0)"),
    ("a card's buttons dropped", "S5 background", "bg", "NotifyCardButtons(buttons, tint)", "Unit"),
    ("a declared-only card loses its controls", "S5 background", "bg", "R.string.bg_controls_declared", "R.string.bg_card_undeclared"),
    ("an own container in Background", "S6 no_own_card", "bg", "    val tint = appTint(pkg, r.label)\n", "    val tint = appTint(pkg, r.label)\n    Box(Modifier.clip(NotifCard.shape).background(NotifCard.surface))\n"),
    ("an own container on All", "S6 no_own_card", "notify", "internal fun GroupList(", "private val x = Modifier.clip(NotifCard.shape).background(NotifCard.surface)\ninternal fun GroupList("),
    ("the parity case dropped", "S7 proofs", "robo", "C3 Background draws", "C3 Background"),
    ("the planted card dropped", "S7 proofs", "one", "planted-card", "no-card"),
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
