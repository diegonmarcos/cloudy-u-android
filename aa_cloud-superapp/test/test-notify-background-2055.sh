#!/usr/bin/env bash
# Tester (#2055, owner order): SuperApp Notify > Cards > Background. Static contract over the sources (the rule and the render are
# pinned by NotifyBackground2055Test); each check is proven red by a mutation of an in-memory copy.
#   B1 cards_order     the Cards strip is All | Persistents | Background | Cloudy Apps | Phone Apps | Configs, Background after a |,
#                      sharing the one state, its stack is the background_apps panel; every earlier page keeps id, label, icon
#   B2 declared        every app that declares background_cards names its installed package (android.application_id or its fork's
#                      app_id) and per card an id, a label, a channel and what it does; Tasks, Calc and the SuperApp declare the
#                      clock's cards on the channels the clock lib posts on; app/build.gradle bakes them all into BACKGROUND_APPS_B64
#   B3 grouping        BackgroundSection.group: fleet packages only, background cards only (ongoing, foreground service, hub),
#                      a card matches its declared channel (silent suffix and hub card included), running before idle before not
#                      installed, by label; undeclared fleet apps get their own row
#   B4 live_sources    the listener's background() keeps other apps' ongoing / foreground cards (live, not the history store);
#                      the snapshot adds this app's own shade and files a hub card under the app it speaks for
#   B5 render          the panel kind is drawn on the shade; each row has its state, its cards, the app's own buttons (sent as
#                      they are), Open and Notifications; the notification access line when the listener is off
#   B6 proofs          strings in values/ and values-es/, NotifyBackground2055Test's cases, the walk's scene
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$(cd "$APP/.." && pwd)"
exec python3 -I - <<'PY'
import glob, json, os, re, sys
ROOT = os.environ["ROOT"]; A = "aa_cloud-superapp/"; D = A + "app/src/main/java/com/diegonmarcos/superapp/"
FILES = {
    "bj": A + "build.json", "gradle": A + "app/build.gradle", "section": D + "notificationcenter/BackgroundSection.kt",
    "panel": D + "launcher/BackgroundAppsPanel.kt", "panels": D + "launcher/AggregatorPanels.kt", "stack": D + "launcher/AggregatorStackFragment.kt",
    "listener": D + "notificationcenter/PhoneNotificationListenerService.kt",
    "strings": A + "app/src/main/res/values/strings.xml", "strings_es": A + "app/src/main/res/values-es/strings.xml",
    "robo": A + "app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyBackground2055Test.kt",
    "dataset": "data/fleet/background-apps.json", "seed": A + "app/src/main/assets/seed/background-apps.json",
    "manifest": "data/fleet/manifest.json",
    "clock": "ab_cloud-libs-shared/libs/clock-tools/src/main/java/com/diegonmarcos/clocktools/ClockService.kt",
    "next": "ab_cloud-libs-shared/libs/clock-tools/core/src/main/kotlin/com/diegonmarcos/clocktools/NextCard.kt",
    "alert": "ab_cloud-libs-shared/libs/clock-tools/core/src/main/kotlin/com/diegonmarcos/clocktools/AlarmAlert.kt",
    "walk": "ab_cloud-libs-shared/libs/clock-tools/test/clock-2055-walk.sh",
}
DECL = sorted(os.path.relpath(p, ROOT) for p in glob.glob(os.path.join(ROOT, "*", "build.json"))
              if '"background_cards"' in open(p, encoding="utf-8").read())
for p in DECL: FILES["decl:" + p] = p

def load():
    return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}

def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)

def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]

def comm(f):
    return next(s for s in json.loads(f["bj"])["ui"]["sections"] if s["id"] == "communication")

def b1(f):
    bad = []
    try: c = comm(f)
    except Exception as e: return ["build.json unreadable: %s" % e]
    rg = next((r for r in c["row_groups"] if r["id"] == "cards"), None)
    want = ["my-rss", "notify-badges", "notify-background", "notify-cloudy", "notify-phone", "notify-configs"]
    if rg is None or rg["pages"] != want: bad.append("Cards row %r" % (rg and rg["pages"]))
    pages = {p["id"]: p for p in c["pages"]}
    vis = [p["id"] for p in c["pages"] if not p.get("hidden")][:6]
    if vis != want: bad.append("visible pages %r" % vis)
    before = {"my-rss": ("All", "ic_p_sol_personal"), "notify-badges": ("Persistents", "ic_rss"), "notify-cloudy": ("Cloudy Apps", "ic_p_sol_cloud"),
              "notify-phone": ("Phone Apps", "ic_p_inbox"), "notify-configs": ("Configs", "ic_settings")}
    for k, v in before.items():
        p = pages.get(k)
        if p is None or (p.get("label"), p.get("icon")) != v: bad.append("page %s changed: %r" % (k, p))
    b = pages.get("notify-background") or {}
    # #2060 Persistents and Background are one group: no bar before Background, the bar moved before Cloudy Apps
    if b.get("label") != "Background" or b.get("separator_before") or not b.get("facet"): bad.append("Background page %r" % b)
    if not (pages.get("notify-cloudy") or {}).get("separator_before"): bad.append("no bar after the Persistents Background group")
    if c.get("state_pages", {}).get("notify-background") != "my-rss": bad.append("Background does not share the one state")
    if [p.get("kind") for p in c.get("stack_notify-background", [])] != ["background_apps"]: bad.append("stack_notify-background %r" % c.get("stack_notify-background"))
    for k in ("stack_my-rss", "stack_notify-badges", "stack_notify-cloudy", "stack_notify-phone", "stack_notify-configs"):
        if not c.get(k): bad.append("%s gone" % k)
    return bad

def fork_ids(d):
    out = set()
    for v in (d.get("forks") or {}).values():
        if isinstance(v, dict) and v.get("app_id"): out.add(v["app_id"])
    return out

def b2(f):
    bad = []
    pk = {}
    for k in [k for k in f if k.startswith("decl:")]:
        try: d = json.loads(f[k])
        except Exception as e: bad.append("%s unreadable: %s" % (k, e)); continue
        bc = d["background_cards"]
        ids = {(d.get("android") or {}).get("application_id")} | fork_ids(d)
        if bc.get("package") not in ids: bad.append("%s package %r is not its installed id %r" % (k, bc.get("package"), ids))
        if not bc.get("cards"): bad.append("%s declares no card" % k)
        for c in bc.get("cards", []):
            for fld in ("id", "label", "channel", "what"):
                if not c.get(fld): bad.append("%s card %r lacks %s" % (k, c.get("id"), fld))
            if not isinstance(c.get("controls"), list): bad.append("%s card %r controls is not a list" % (k, c.get("id")))
        pk[bc.get("package")] = [c.get("channel") for c in bc.get("cards", [])]
    clock = {"clock_next", "clock_running", "clock_alarm_v2", "clock_snoozed"}
    for p in ("com.diegonmarcos.cloudagenda", "com.diegonmarcos.cloudcalc", "com.diegonmarcos.superapp"):
        if not clock <= set(pk.get(p, [])): bad.append("%s does not declare the clock cards (%r)" % (p, pk.get(p)))
    if 'const val CHANNEL = "clock_next"' not in f["next"] or 'CH_RUNNING = "clock_running"' not in f["clock"] or 'const val CHANNEL = "clock_alarm_v2"' not in f["alert"] \
            or 'const val CHANNEL_SNOOZED = "clock_snoozed"' not in f["alert"]:
        bad.append("the clock lib's channel ids moved: the declared channels would never match")
    # #1477 the declarations are the shared dataset data/fleet/background-apps.json (gen-background-apps.py), its seed a byte copy,
    # listed in the manifest for the SuperApp, read served-first by BackgroundSection.declared(ctx); no BuildConfig bake any more.
    want = []
    for k in sorted(k for k in f if k.startswith("decl:")):
        try: d = json.loads(f[k])
        except Exception: continue
        bc = d["background_cards"]
        want.append({"dir": k[5:].split("/")[0], "package": bc.get("package"), "label": d.get("display_name") or k[5:].split("/")[0],
                     "cards": [{"id": c.get("id"), "label": c.get("label") or c.get("id"), "channel": c.get("channel"), "what": c.get("what") or "",
                                "controls": c.get("controls") or []} for c in bc.get("cards") or []]})
    try:
        ds = json.loads(f["dataset"])
        if ds.get("schemaVersion") != 1: bad.append("background-apps.json has no schemaVersion 1")
        if ds.get("apps") != want: bad.append("data/fleet/background-apps.json is not what the build.json files declare (run gen-background-apps.py gen)")
    except Exception as e: bad.append("background-apps.json unreadable: %s" % e)
    if f["seed"] != f["dataset"]: bad.append("the seed is not a byte copy of the served dataset")
    try:
        sh = json.loads(f["manifest"])["shared"].get("background-apps") or {}
        if "com.diegonmarcos.superapp" not in sh.get("consumers", []): bad.append("manifest does not serve background-apps to the SuperApp")
    except Exception as e: bad.append("manifest unreadable: %s" % e)
    s = code(f["section"])
    bad += need("BackgroundSection", s, ['const val DATASET = "background-apps"', 'const val SEED = "seed/background-apps.json"',
        "FleetData.get(app, DATASET) { parse(it) }", "app.assets.open(SEED)", "group(declared(ctx), live, installed)"])
    if "BACKGROUND_APPS_B64" in code(f["gradle"]) or "BACKGROUND_APPS_B64" in s: bad.append("the declarations are baked into BuildConfig again")
    return bad

def b3(f):
    s = code(f["section"])
    bad = need("BackgroundSection", s, [
        'fun fleet(pkg: String): Boolean = pkg.startsWith("com.diegonmarcos.") || pkg.startsWith("cld.")',
        "fun background(l: Live): Boolean = l.ongoing || l.foreground || l.hub",
        "channelOf(l.channel) == c.channel || (l.hub && c.channel in KEEP_ALIVE_CHANNELS)",
        "val bg = live.filter { fleet(it.pkg) && background(it) }",
        "rows.sortedWith(compareBy<Row>({ it.state.ordinal }, { it.label.lowercase() }, { it.pkg }))",
        "enum class State { RUNNING, IDLE, NOT_INSTALLED }",
        "bg.filter { it.pkg !in byPkg }.groupBy { it.pkg }",
        'const val SILENT_SUFFIX = "_silent_v2"',
        'val KEEP_ALIVE_CHANNELS = setOf("fleet_background_service", "fleet_keep_alive")'])
    return bad

def b4(f):
    l = code(f["listener"]); s = code(f["section"])
    i = l.find("fun background(): List<StatusBarNotification>?")
    blk = l[i:i + 700] if i >= 0 else ""
    bad = [] if i >= 0 else ["the listener has no background()"]
    bad += need("listener.background", blk, ["val c = connected ?: return null", "c.activeNotifications", "sbn.packageName != c.packageName",
        "sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0"])
    bad += need("BackgroundSection.snapshot", s, ["PhoneNotificationListenerService.background()", "NotificationManager::class.java)?.activeNotifications",
        "Snapshot(group(declared(ctx), live, installed), others != null)", "val pkg = if (hub) source!! else sbn.packageName",
        "BackgroundApps.X_SOURCE_PKG", "if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null"])
    if "PhoneNotificationStore" in s: bad.append("the section reads the history store, not the live shade")
    return bad

def b5(f):
    p = code(f["panel"]); ps = code(f["panels"]); st = code(f["stack"])
    bad = need("AggregatorPanels", ps, ['if (panel.kind == "background_apps") {', '"background_apps" -> BackgroundAppsBody()'])
    bad += need("AggregatorStackFragment", st, ['it.kind == "background_apps"'])
    bad += need("BackgroundAppsPanel", p, ["s.rows.forEach { BackgroundRow(it) }", "BackgroundTags.state(r.pkg)", "BackgroundCardLine(r.pkg, i, r.cards[i])",   # #2060 every card of the row, through the one notification-centre card
        "ShadeCardActions(l.actions.map { a -> ShadeAction(a.label, BackgroundTags.action(pkg, a.label)) { runCatching { a.intent?.send() } } })",
        "getLaunchIntentForPackage(r.pkg)", "Settings.ACTION_APP_NOTIFICATION_SETTINGS", "if (!s.listenerConnected)",
        "R.string.bg_not_declared", "R.string.bg_card_not_posted", "snap = runCatching { BackgroundSection.snapshot(ctx) }"])
    return bad

KEYS = ["notify_background_title", "bg_summary", "bg_listener_off", "bg_listener_grant", "bg_none", "bg_state_running", "bg_state_idle",
        "bg_state_not_installed", "bg_not_declared", "bg_flag_foreground", "bg_flag_ongoing", "bg_flag_hub", "bg_posted_at", "bg_card_meta",
        "bg_card_undeclared", "bg_card_not_posted", "bg_controls_declared", "bg_open", "bg_notifications"]

def b6(f):
    bad = []
    for k in KEYS:
        for w in ("strings", "strings_es"):
            if '<string name="%s">' % k not in f[w]: bad.append("%s lacks %s" % (w, k))
    bad += need("NotifyBackground2055Test", f["robo"], ["B1 the Cards strip is All, Persistents, Background", "B2 the declarations come from",
        "B3 rows, their order", "B4 the page draws the rows", "the app's own action was sent"])
    bad += need("clock-2055-walk.sh", f["walk"], ["shot 2055-notify-background; keep_ui notify-background", 'shortcut_action "page:communication/notify-background"'])
    return bad

TESTS = [("B1 cards_order", b1), ("B2 declared", b2), ("B3 grouping", b3), ("B4 live_sources", b4), ("B5 render", b5), ("B6 proofs", b6)]

MUT = [
    ("Background moved after Configs", "B1 cards_order", "bj", '"notify-badges", "notify-background", "notify-cloudy", "notify-phone", "notify-configs"]', '"notify-badges", "notify-cloudy", "notify-phone", "notify-configs", "notify-background"]'),
    ("Persistents dropped from the strip", "B1 cards_order", "bj", '["my-rss", "notify-badges", "notify-background"', '["my-rss", "notify-background"'),
    ("the Background panel kind renamed", "B1 cards_order", "bj", '"kind": "background_apps"', '"kind": "notification_center"'),
    ("Tasks declares no next-alarm card", "B2 declared", "decl:ac_cloud-tasks/build.json", '"channel": "clock_next"', '"channel": "clock_nxt"'),
    ("Calc's package wrong", "B2 declared", "decl:ac_cloud-calc/build.json", '"package": "com.diegonmarcos.cloudcalc"', '"package": "com.diegonmarcos.calc"'),
    ("a SuperApp card without what", "B2 declared", "decl:aa_cloud-superapp/build.json", '"what": "The mesh VPN', '"what_": "The mesh VPN'),
    ("the served dataset not read", "B2 declared", "section", "FleetData.get(app, DATASET) { parse(it) }", "null"),
    ("the seed drifted from the dataset", "B2 declared", "seed", '"channel": "clock_next"', '"channel": "clock_nxt"'),
    ("the dataset not regenerated after a declaration change", "B2 declared", "dataset", '"label": "Cloud Tasks"', '"label": "Cloud Agenda"'),
    ("non-fleet apps let in", "B3 grouping", "section", "val bg = live.filter { fleet(it.pkg) && background(it) }", "val bg = live.filter { background(it) }"),
    ("any card counts as background", "B3 grouping", "section", "fun background(l: Live): Boolean = l.ongoing || l.foreground || l.hub", "fun background(l: Live): Boolean = true"),
    ("the silent channel unmatched", "B3 grouping", "section", "channelOf(l.channel) == c.channel ||", "l.channel == c.channel ||"),
    ("idle rows first", "B3 grouping", "section", "compareBy<Row>({ it.state.ordinal }, ", "compareBy<Row>({ -it.state.ordinal }, "),
    ("undeclared apps dropped", "B3 grouping", "section", "bg.filter { it.pkg !in byPkg }.groupBy { it.pkg }", "bg.filter { false }.groupBy { it.pkg }"),
    ("the listener keeps own cards", "B4 live_sources", "listener", "sbn.packageName != c.packageName && (sbn.isOngoing", "(sbn.isOngoing"),
    ("own shade not read", "B4 live_sources", "section", "NotificationManager::class.java)?.activeNotifications", "NotificationManager::class.java)?.let { emptyArray<StatusBarNotification>() }"),
    ("hub card filed under the SuperApp", "B4 live_sources", "section", "val pkg = if (hub) source!! else sbn.packageName", "val pkg = sbn.packageName"),
    ("panel not dispatched", "B5 render", "panels", '"background_apps" -> BackgroundAppsBody()', '"background_appsx" -> BackgroundAppsBody()'),
    ("buttons not sent", "B5 render", "panel", "runCatching { a.intent?.send() }", "Unit"),
    ("listener line hidden", "B5 render", "panel", "if (!s.listenerConnected)", "if (false)"),
    ("a Spanish string missing", "B6 proofs", "strings_es", '<string name="bg_state_idle">', '<string name="bg_state_idleX">'),
    ("walk scene dropped", "B6 proofs", "walk", "shot 2055-notify-background; keep_ui", "shot 2055-notify-bg; keep_ui"),
]

def run(f): return {n: fn(f) for n, fn in TESTS}
base = load(); fails = 0
for n, r in run(base).items():
    print(("  PASS: " if not r else "  FAIL: ") + n + ("" if not r else " -- " + "; ".join(r))); fails += bool(r)
for name, target, key, old, new in MUT:
    f = dict(base)
    if key not in f or old not in f[key]: print("  FAIL: mutation anchor missing: " + name); fails += 1; continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    if target in red: print("  PASS: mutation red: %s (%s)" % (name, target))
    else: print("  FAIL: mutation stayed green: %s (red: %s)" % (name, red)); fails += 1
print("%d passed, %d failed" % (len(TESTS) + len(MUT) - fails, fails))
sys.exit(1 if fails else 0)
PY
