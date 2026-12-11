#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ test-superintel-topics — #2083 the Topics section is data        ║
# ╚══════════════════════════════════════════════════════════════════╝
#
#   T1  the bar is Notebook, Topics, SI, Models, Context; Topics is a declared section with its page; build.gradle bakes build.json::topics
#   T2  build.json::topics declares the default C3 Bot group once, as #2082 does: Summary (pinned, #), Questions (🎙), Waiting (🏔),
#       Running (⚡), Done (default bubble), in that order, the marker grammar v1 and the DM with the user c3-bot
#   T3  Kotlin spells none of it: no topic name, icon, group id, marker prefix or channel name in app/src/main (the declaration is the only source)
#   T4  the app holds no token and no server address for the chat (libs:chat's own path, never a literal)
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

# T1
if bj["ui"]["bottom_nav"] != ["notebook", "topics", "si", "models", "context"]: bad.append("T1 the bottom nav must be Notebook, Topics, SI, Models, Context")
sec = [s for s in bj["ui"]["sections"] if s["id"] == "topics"]
if len(sec) != 1 or [p["id"] for p in sec[0]["pages"]] != ["topics"] or sec[0]["label"] != "Topics": bad.append("T1 Topics is not a declared section with its page")
if "TOPICS_B64" not in script or "buildJson.topics" not in script: bad.append("T1 app/build.gradle does not bake build.json::topics")

# T2
t = bj.get("topics", {})
g = (t.get("groups") or [{}])[0]
if len(t.get("groups", [])) != 1 or g.get("g") != "c3-bot" or g.get("gn") != "C3 Bot": bad.append("T2 the default group is not the one C3 Bot group")
want = [("summary", "Summary", "#", True), ("questions", "Questions", "\U0001F399", False), ("waiting", "Waiting", "\U0001F3D4", False), ("running", "Running", "⚡", False), ("done", "Done", "", False)]
got = [(x.get("t"), x.get("l"), x.get("i"), x.get("pin")) for x in g.get("topics", [])]
if got != want: bad.append("T2 the C3 Bot topics are not Summary(pinned, #), Questions, Waiting, Running, Done with their icons, in order: %r" % (got,))
if [x.get("o") for x in g.get("topics", [])] != [1, 2, 3, 4, 5]: bad.append("T2 the topics' order `o` is not 1..5")
if t.get("marker", {}).get("prefix") != "cloud-chat-group:" or t.get("marker", {}).get("v") != 1: bad.append("T2 the marker grammar is not cloud-chat-group: v1")
if t.get("marker", {}).get("channel_pattern") != "{g}--{t}": bad.append("T2 the channel pattern is not {g}--{t}")
if t.get("dm", {}).get("user") != "c3-bot": bad.append("T2 the direct chat is not the DM with c3-bot")

# T3 / T4
names = ["Questions", "Waiting", "Running", "c3-bot", "C3 Bot", "cloud-chat-group", "c3-bot--"]
for dp, dn, fn in os.walk(os.path.join(app, "app/src/main")):
    for f in fn:
        if not f.endswith(".kt"): continue
        txt = read(os.path.join(dp, f))
        for n in names:
            if re.search(r'"[^"\n]*' + re.escape(n) + r'[^"\n]*"', txt): bad.append("T3 %s spells %r: the Topics data is build.json::topics only" % (f, n))
        for ic in ("⚡", "\U0001F399", "\U0001F3D4"):
            if ic in txt: bad.append("T3 %s spells the topic icon %r" % (f, ic))
        if re.search(r"(mattermost|chat)[\w.-]*\.(diegonmarcos\.com|internal|mesh)|https?://[^\"\s]*chat", txt, re.I): bad.append("T4 %s spells a chat server address" % f)
        if re.search(r'"(Bearer |Token |[a-z0-9]{26})', txt) and "Topics" in f: bad.append("T4 %s holds a token-shaped literal" % f)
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
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app"; cp -r "$APP" "$W/app"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
PYJ="import json;p='build.json';d=json.load(open(p));"
mutant "Topics leaves the bar"        "python3 -c \"${PYJ}d['ui']['bottom_nav'].remove('topics');json.dump(d,open(p,'w'))\"" "T1 the bottom nav must be"
mutant "TOPICS_B64 not baked"         "sed -i 's/TOPICS_B64/NOPE/g' app/build.gradle"                       "T1 app/build.gradle does not bake"
mutant "a topic is renamed"           "sed -i 's/\"l\": \"Waiting\"/\"l\": \"Pending\"/' build.json"           "T2 the C3 Bot topics are not"
mutant "Summary loses its pin"        "sed -i 's/\"o\": 1, \"i\": \"#\", \"pin\": true/\"o\": 1, \"i\": \"#\", \"pin\": false/' build.json" "T2 the C3 Bot topics are not"
mutant "the order changes"            "sed -i 's/\"o\": 5/\"o\": 9/' build.json"                               "T2 the topics' order"
mutant "the marker grammar changes"   "sed -i 's/cloud-chat-group:\",/cloud-chat-group2:\",/' build.json"   "T2 the marker grammar"
mutant "the DM user changes"          "sed -i 's/\"user\": \"c3-bot\"/\"user\": \"bot\"/' build.json"           "T2 the direct chat"
mutant "a topic name is hardcoded"    "echo 'val x = \"Questions\"' >> $KT/SiOpen.kt"                          "T3 SiOpen.kt spells 'Questions'"
mutant "a channel name is hardcoded"  "echo 'val x = \"c3-bot--done\"' >> $KT/SiOpen.kt"                       "T3 SiOpen.kt spells 'c3-bot'"
mutant "a topic icon is hardcoded"    "printf 'val x = \"\\xe2\\x9a\\xa1\"\\n' >> $KT/SiOpen.kt"               "T3 SiOpen.kt spells the topic icon"
mutant "a chat address is hardcoded"  "echo 'val u = \"https://chat.diegonmarcos.com\"' >> $KT/SiOpen.kt"     "T4 SiOpen.kt spells a chat server address"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
