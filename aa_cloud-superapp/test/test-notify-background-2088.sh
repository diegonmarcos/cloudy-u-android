#!/usr/bin/env bash
# Tester (#2088, owner order 2026-12-11): SuperApp Notify > Cards > Background is exactly ONE card per declared background app,
# each THE Notify card, gray when its app does not run. Static contract over the sources (the render is NotifyBackground2088Test
# and NotifyCardOneTest O6); each check is proven red by a mutation of an in-memory copy.
#   D1 declared   build.json::ui.notify_background is Cloud Mail, Cloud C3 Webserver, Cloud Tasks, Cloud Store, SuperApp Media in
#                 that order; each names a known source (shade | media_hub), a running rule (posted | media_playing), an idle
#                 text (not_running | no_daemon; Tasks no_daemon), an ext_id ui.external_apps declares (Media: Spotify, Tidal)
#   D2 baked      the list is the served dataset notify-background (gen-ui-datasets.py, #1477; no BuildConfig bake) read by NotifyBackground (no list in Kotlin)
#   D3 sources    the shade source is the apps' own posted notifications (BackgroundSection.liveCards, background cards only);
#                 the media source is MediaHub's target, running only while a declared player plays
#   D4 render     one NotifyCard per declared card, in order; enabled = running (gray otherwise), titled by the idle text
#   D5 removed    test/data/notify-background-removed-2088.json records what the page drew before; none of it is drawn
#   D6 proofs     strings in values/ and values-es/; NotifyBackground2088Test's cases and planted defects
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$APP"
exec python3 -I - <<'PY'
import json, os, re, sys
ROOT = os.environ["ROOT"]; M = "app/src/main/java/com/diegonmarcos/superapp/"
FILES = {"bj": "build.json", "gradle": "app/build.gradle", "model": M + "notificationcenter/NotifyBackground.kt",
         "section": M + "notificationcenter/BackgroundSection.kt", "panel": M + "launcher/BackgroundAppsPanel.kt",
         "rec": "test/data/notify-background-removed-2088.json",
         "dataset": "../data/fleet/notify-background.json", "seed": "app/src/main/assets/seed/notify-background.json", "manifest": "../data/fleet/manifest.json", "en": "app/src/main/res/values/strings.xml",
         "es": "app/src/main/res/values-es/strings.xml",
         "robo": "app/src/test/java/com/diegonmarcos/superapp/launcher/NotifyBackground2088Test.kt"}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]
FIVE = [("cloud-mail", "Cloud Mail"), ("cloud-c3-webserver", "Cloud C3 Webserver"), ("cloud-tasks", "Cloud Tasks"),
        ("cloud-store", "Cloud Store"), ("superapp-media", "SuperApp Media")]

def d1(f):
    try: ui = json.loads(f["bj"])["ui"]
    except Exception as e: return ["build.json: %s" % e]
    nb = ui.get("notify_background") or []
    bad = [] if [(c.get("id"), c.get("label")) for c in nb] == FIVE else ["declared %r" % [(c.get("id"), c.get("label")) for c in nb]]
    ext = {e.get("id") for e in ui.get("external_apps", [])}
    for c in nb:
        if c.get("source") not in ("shade", "media_hub"): bad.append("%s source %r" % (c.get("id"), c.get("source")))
        if c.get("running") != {"shade": "posted", "media_hub": "media_playing"}.get(c.get("source")): bad.append("%s running %r" % (c.get("id"), c.get("running")))
        if c.get("idle") not in ("not_running", "no_daemon"): bad.append("%s idle %r" % (c.get("id"), c.get("idle")))
        if c.get("source") == "shade" and c.get("ext_id") not in ext: bad.append("%s ext_id %r unknown" % (c.get("id"), c.get("ext_id")))
    tasks = next((c for c in nb if c.get("id") == "cloud-tasks"), {})
    if tasks.get("idle") != "no_daemon": bad.append("Cloud Tasks does not say No trigger daemon")
    media = next((c for c in nb if c.get("id") == "superapp-media"), {})
    if sorted(media.get("packages", [])) != ["com.aspiro.tidal", "com.spotify.music"]: bad.append("Media players %r" % media.get("packages"))
    return bad

def d2(f):
    g = f["gradle"]; m = code(f["model"])
    bad = []
    if "UI_NOTIFY_BACKGROUND_B64" in g or "UI_NOTIFY_BACKGROUND_B64" in m: bad.append("the list is baked into BuildConfig again")
    bad += need("NotifyBackground", m, ['const val DATASET = "notify-background"', 'const val SEED = "seed/notify-background.json"',
        "FleetData.get(app, DATASET) { parse(it) }", "app.assets.open(SEED)"])
    try:
        want = json.loads(f["bj"])["ui"]["notify_background"]
        if json.loads(f["dataset"]).get("cards") != want: bad.append("data/fleet/notify-background.json is not build.json::ui.notify_background (run gen-ui-datasets.py gen)")
    except Exception as e: bad.append("notify-background dataset: %r" % e)
    if f["seed"] != f["dataset"]: bad.append("the seed is not a byte copy of the served dataset")
    try:
        if "com.diegonmarcos.superapp" not in json.loads(f["manifest"])["shared"]["notify-background"]["consumers"]: bad.append("manifest does not serve notify-background to the SuperApp")
    except Exception as e: bad.append("manifest: %r" % e)
    for label in ("Cloud C3 Webserver", "SuperApp Media", "com.spotify.music"):
        if label in m: bad.append("NotifyBackground carries the list in Kotlin: %s" % label)
    return bad

def d3(f):
    m = code(f["model"]); s = code(f["section"]); p = code(f["panel"])
    bad = need("NotifyBackground.cards", m, ["live.filter { it.pkg in d.packages && BackgroundSection.background(it) }",
        "media != null && media.playing && media.pkg in d.packages", "SOURCE_MEDIA ->"])
    bad += need("BackgroundSection.liveCards", s, ["fun liveCards(ctx: Context): Pair<List<Live>, Boolean>", "PhoneNotificationListenerService.background()"])
    bad += need("BackgroundAppsBody", p, ["BackgroundSection.liveCards(ctx)", "MediaHub.state.collectAsState()"])
    return bad

def d4(f):
    p = code(f["panel"])
    bad = need("BackgroundCardsList", p, ["for (c in cards) androidx.compose.runtime.key(c.decl.id) { BackgroundCard(c) }",
        "idleText = { if (it == NotifyBackground.IDLE_NO_DAEMON) noDaemon else notRunning }"])
    bad += need("BackgroundCard", p, ["NotifyCard(\n        ShadeCard.BACKGROUND,", "enabled = c.running,", "title = c.title,"])
    return bad

def d5(f):
    try: rec = json.loads(f["rec"])
    except Exception as e: return ["record: %s" % e]
    bad = [] if [r["id"] for r in rec.get("removed", [])] == ["summary", "listener-off", "app-subtitle", "per-notification-card", "app-set"] else ["record %r" % rec.get("removed")]
    p = code(f["panel"])
    for gone in ("BackgroundTags.SUMMARY", "LISTENER_OFF", "BackgroundRow(", "R.string.bg_summary", "getLaunchIntentForPackage", "ACTION_APP_NOTIFICATION_SETTINGS", "s.rows.forEach"):
        if gone in p: bad.append("a removed part is drawn again: %s" % gone)
    return bad

def d6(f):
    bad = []
    for k in ("bg2_not_running", "bg2_no_daemon", "bg2_no_access", "bg2_live", "bg2_prev", "bg2_play_pause", "bg2_next"):
        for w in ("en", "es"):
            if '<string name="%s">' % k not in f[w]: bad.append("%s lacks %s" % (w, k))
    if '<string name="bg2_not_running">App not running</string>' not in f["en"]: bad.append("the idle text is not App not running")
    if '<string name="bg2_no_daemon">No trigger daemon</string>' not in f["en"]: bad.append("the no-daemon text is not No trigger daemon")
    bad += need("NotifyBackground2088Test", f["robo"], ["G1 the card set and order equal the declaration", "G2 not running is the same card, gray",
        "G3 the sources are the apps' published status", "planted: a card missing", "planted: a gray card with another text"])
    return bad

TESTS = [("D1 declared", d1), ("D2 baked", d2), ("D3 sources", d3), ("D4 render", d4), ("D5 removed", d5), ("D6 proofs", d6)]
MUT = [
    ("Store before Tasks", "D1 declared", "bj", '      { "id": "cloud-tasks", "label": "Cloud Tasks", "ext_id": "cloud-tasks", "source": "shade", "running": "posted", "idle": "no_daemon" },\n      { "id": "cloud-store", "label": "Cloud Store", "ext_id": "cloud-store", "source": "shade", "running": "posted", "idle": "not_running" },',
        '      { "id": "cloud-store", "label": "Cloud Store", "ext_id": "cloud-store", "source": "shade", "running": "posted", "idle": "not_running" },\n      { "id": "cloud-tasks", "label": "Cloud Tasks", "ext_id": "cloud-tasks", "source": "shade", "running": "posted", "idle": "no_daemon" },'),
    ("a sixth card", "D1 declared", "bj", '      { "id": "superapp-media"', '      { "id": "cloud-nav", "label": "Cloud Nav", "ext_id": "cloud-nav", "source": "shade", "running": "posted", "idle": "not_running" },\n      { "id": "superapp-media"'),
    ("Tasks says App not running", "D1 declared", "bj", '"ext_id": "cloud-tasks", "source": "shade", "running": "posted", "idle": "no_daemon"', '"ext_id": "cloud-tasks", "source": "shade", "running": "posted", "idle": "not_running"'),
    ("an invented source", "D1 declared", "bj", '"ext_id": "cloud-store", "source": "shade"', '"ext_id": "cloud-store", "source": "store_api"'),
    ("the served dataset not read", "D2 baked", "model", "FleetData.get(app, DATASET) { parse(it) }", "null"),
    ("the seed drifted from the dataset", "D2 baked", "seed", '"id": "cloud-mail"', '"id": "cloud-mailx"'),
    ("the dataset not regenerated", "D2 baked", "dataset", '"label": "Cloud Store"', '"label": "Cloud Shop"'),
    ("the list written in Kotlin", "D2 baked", "model", "    const val SOURCE_SHADE", '    val LIST = listOf("Cloud C3 Webserver")\n    const val SOURCE_SHADE'),
    ("any posted card lights an app", "D3 sources", "model", "live.filter { it.pkg in d.packages && BackgroundSection.background(it) }", "live.filter { it.pkg in d.packages }"),
    ("Media runs while paused", "D3 sources", "model", "media != null && media.playing && media.pkg in d.packages", "media != null && media.pkg in d.packages"),
    ("a not-running card drawn enabled", "D4 render", "panel", "enabled = c.running,", "enabled = true,"),
    ("one idle text for all", "D4 render", "panel", "idleText = { if (it == NotifyBackground.IDLE_NO_DAEMON) noDaemon else notRunning }", "idleText = { notRunning }"),
    ("the old summary back", "D5 removed", "panel", "    val cards = NotifyBackground.cards(", "    androidx.compose.material3.Text(stringResource(R.string.bg_summary, 0, 0, 0))\n    val cards = NotifyBackground.cards("),
    ("the record lost the app rows", "D5 removed", "rec", '"id": "app-subtitle"', '"id": "app-subtitleX"'),
    ("the idle text reworded", "D6 proofs", "en", '<string name="bg2_not_running">App not running</string>', '<string name="bg2_not_running">Idle</string>'),
    ("the gray case dropped", "D6 proofs", "robo", "G2 not running is the same card, gray", "G2 gray"),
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
