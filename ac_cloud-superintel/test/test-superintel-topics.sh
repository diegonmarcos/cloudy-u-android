#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ test-superintel-topics — #2083 the Topics section is data        ║
# ╚══════════════════════════════════════════════════════════════════╝
#
#   T1  the bar is Topics, SI, Models, Context; Topics is a declared section with its page; build.gradle bakes build.json::topics
#   T2  build.json::topics declares the default C3 Bot group once, as #2082 does: Summary (pinned, #), Questions (🎙), Approvals (🛡),
#       Running (⚡), Waiting (🏔), Done (default bubble), in that order, the marker grammar v1 and the DM with the user c3-bot
#   T3  Kotlin spells none of it: no topic name, icon, group id, marker prefix or channel name in app/src/main (the declaration is the only source)
#   T4  the app holds no token and no server address for the chat (libs:chat's own path, never a literal)
#   T5  the delivery is libs:chat's: the module is declared and linked, the backend signs in through MattermostSession and listens through MattermostLive,
#       the app has no HTTP or websocket client of its own, and Cloud Account's catalogue grants this package the Mattermost login (no token in the repo)
# then plants a defect per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {
python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
bad = []
def read(p):
    with open(p, encoding="utf-8") as f: return f.read()
bj = json.loads(read(os.path.join(app, "build.json")))
script = read(os.path.join(app, "app/build.gradle"))
kt = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudsuperintel")
cm = os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel")   # #2490 the shared half

# T1
if bj["ui"]["bottom_nav"] != ["topics", "si", "models", "context"]: bad.append("T1 the bottom nav must be Topics, SI, Models, Context")
sec = [s for s in bj["ui"]["sections"] if s["id"] == "topics"]
if len(sec) != 1 or [p["id"] for p in sec[0]["pages"]] != ["topics", "telegram", "notebook"] or sec[0]["label"] != "Topics": bad.append("T1 Topics is not a declared section with its page")
if "[topics: buildJson.topics" not in script or "[data: sectionData[it.id]]" not in script: bad.append("T1 app/build.gradle does not bake build.json::topics")
if len(re.findall(r"buildConfigField[^\n]*B64", script)) != 1: bad.append("T1 app/build.gradle has more than the one base64 BuildConfig field (runtime-data guard D3)")

# T2
t = bj.get("topics", {})
g = (t.get("groups") or [{}])[0]
if len(t.get("groups", [])) != 1 or g.get("g") != "c3-bot" or g.get("gn") != "C3 Bot": bad.append("T2 the default group is not the one C3 Bot group")
want = [("summary", "Summary", "#", True), ("questions", "Questions", "\U0001F399", False), ("approvals", "Approvals", "\U0001F6E1", False), ("running", "Running", "⚡", False), ("waiting", "Waiting", "\U0001F3D4", False), ("done", "Done", "", False)]   # owner order 2026-12-11
got = [(x.get("t"), x.get("l"), x.get("i"), x.get("pin")) for x in g.get("topics", [])]
if got != want: bad.append("T2 the C3 Bot topics are not Summary(pinned, #), Questions, Approvals, Running, Waiting, Done with their icons, in order: %r" % (got,))
if [x.get("o") for x in g.get("topics", [])] != [1, 2, 3, 4, 5, 6]: bad.append("T2 the topics' order `o` is not 1..6")
if t.get("marker", {}).get("prefix") != "cloud-chat-group:" or t.get("marker", {}).get("v") != 1: bad.append("T2 the marker grammar is not cloud-chat-group: v1")
if t.get("marker", {}).get("channel_pattern") != "{g}--{t}": bad.append("T2 the channel pattern is not {g}--{t}")
if t.get("dm", {}).get("user") != "c3-bot": bad.append("T2 the direct chat is not the DM with c3-bot")

# T3 / T4
names = ["Questions", "Waiting", "Running", "c3-bot", "C3 Bot", "cloud-chat-group", "c3-bot--"]
for dp, dn, fn in [w for s_ in ("main", "commonMain") for w in os.walk(os.path.join(app, "app/src", s_))]:
    for f in fn:
        if not f.endswith(".kt"): continue
        txt = read(os.path.join(dp, f))
        for n in names:
            if re.search(r'"[^"\n]*' + re.escape(n) + r'[^"\n]*"', txt): bad.append("T3 %s spells %r: the Topics data is build.json::topics only" % (f, n))
        for ic in ("⚡", "\U0001F399", "\U0001F3D4"):
            if ic in txt: bad.append("T3 %s spells the topic icon %r" % (f, ic))
        if re.search(r"(mattermost|chat)[\w.-]*\.(diegonmarcos\.com|internal|mesh)|https?://[^\"\s]*chat", txt, re.I): bad.append("T4 %s spells a chat server address" % f)
        if re.search(r'"(Bearer |Token |[a-z0-9]{26})', txt) and "Topics" in f: bad.append("T4 %s holds a token-shaped literal" % f)
# T5
if "libs:chat" not in bj["modules"] or "project(':libs:chat')" not in script: bad.append("T5 libs:chat is not declared and linked")
be = read(os.path.join(kt, "ChatBackend.kt"))
for need in ("MattermostSession.connect(", "MattermostLive(", "AccountClient.credential("):
    if need not in be: bad.append("T5 ChatBackend.kt does not use %s" % need)
for dp, dn, fn in [w for s_ in ("main", "commonMain") for w in os.walk(os.path.join(app, "app/src", s_))]:
    for f in fn:
        if f.endswith(".kt") and re.match(r"(Topic|Chat)", f) and re.search(r"HttpURLConnection|OkHttpClient|newWebSocket|java\.net\.URL\(", read(os.path.join(dp, f))): bad.append("T5 %s has its own HTTP or websocket client: the chat is libs:chat's" % f)
cat = os.path.join(app, "..", "ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt")
ctext = read(cat)
for cid in ("mattermost.login", "mattermost.password"):
    line = next((l for l in ctext.splitlines() if 'Entry("%s"' % cid in l), "")
    if "PKG_SUPERINTEL" not in line: bad.append("T5 Cloud Account's catalogue does not grant %s to Cloud SI" % cid)
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[superintel-topics] the Topics data and its guards"
out="$(check "$APP")" && ok "T1-T4 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
KT=app/src/main/java/com/diegonmarcos/cloudsuperintel
CM=app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app" "$W/ab_cloud-libs-shared"; cp -r "$APP" "$W/app"
  CAT=ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt
  mkdir -p "$W/$(dirname "$CAT")"; cp "$APP/../$CAT" "$W/$CAT"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
PYJ="import json;p='build.json';d=json.load(open(p));"
mutant "Topics leaves the bar"        "python3 -c \"${PYJ}d['ui']['bottom_nav'].remove('topics');json.dump(d,open(p,'w'))\"" "T1 the bottom nav must be"
mutant "topics data not baked"        "sed -i 's/topics: buildJson.topics/x: 1/' app/build.gradle"            "T1 app/build.gradle does not bake"
mutant "a second base64 field creeps in" "echo 'buildConfigField \"String\", \"X_B64\", \"y\"' >> app/build.gradle" "T1 app/build.gradle has more than the one base64"
mutant "a topic is renamed"           "sed -i 's/\"l\": \"Waiting\"/\"l\": \"Pending\"/' build.json"           "T2 the C3 Bot topics are not"
mutant "Summary loses its pin"        "sed -i 's/\"o\": 1, \"i\": \"#\", \"pin\": true/\"o\": 1, \"i\": \"#\", \"pin\": false/' build.json" "T2 the C3 Bot topics are not"
mutant "the order changes"            "sed -i 's/\"o\": 6/\"o\": 9/' build.json"                               "T2 the topics' order"
mutant "the marker grammar changes"   "sed -i 's/cloud-chat-group:\",/cloud-chat-group2:\",/' build.json"   "T2 the marker grammar"
mutant "the DM user changes"          "sed -i 's/\"user\": \"c3-bot\"/\"user\": \"bot\"/' build.json"           "T2 the direct chat"
mutant "a topic name is hardcoded"    "echo 'val x = \"Questions\"' >> $KT/SiOpen.kt"                          "T3 SiOpen.kt spells 'Questions'"
mutant "a channel name is hardcoded"  "echo 'val x = \"c3-bot--done\"' >> $KT/SiOpen.kt"                       "T3 SiOpen.kt spells 'c3-bot'"
mutant "a topic icon is hardcoded"    "printf 'val x = \"\\xe2\\x9a\\xa1\"\\n' >> $KT/SiOpen.kt"               "T3 SiOpen.kt spells the topic icon"
mutant "a chat address is hardcoded"  "echo 'val u = \"https://chat.diegonmarcos.com\"' >> $KT/SiOpen.kt"     "T4 SiOpen.kt spells a chat server address"

mutant "libs:chat is not linked"      "sed -i \"s/project(':libs:chat')/project(':libs:nope')/\" app/build.gradle" "T5 libs:chat is not declared and linked"
mutant "the backend leaves the session" "sed -i 's/MattermostSession.connect(/Mine.connect(/' $KT/ChatBackend.kt" "T5 ChatBackend.kt does not use MattermostSession.connect("
mutant "the live socket is dropped"   "sed -i 's/MattermostLive(/Mine(/' $KT/ChatBackend.kt"               "T5 ChatBackend.kt does not use MattermostLive("
mutant "the app grows an HTTP client" "echo 'val c = OkHttpClient()' >> $CM/TopicsModel.kt"                    "T5 TopicsModel.kt has its own HTTP"
mutant "the grant is dropped"         "sed -i '/Entry(\"mattermost.password\"/s/PKG_SUPERINTEL/PKG_ME/' ../$CAT" "T5 Cloud Account's catalogue does not grant mattermost.password"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
