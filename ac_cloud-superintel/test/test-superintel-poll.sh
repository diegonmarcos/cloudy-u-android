#!/usr/bin/env bash
# #2087 c3-bot polls in Cloud SI's Topics: the bubble, the vote and the live edit are wired through libs:chat.
#
#   Q1  the thread bubble draws a message that carries a poll with PollBody and every other message with its plain text as before
#   Q2  the live post-edited frame reaches the thread: libs:chat names the event, the backend maps it, the model replaces the post
#   Q3  a vote is the standard post action: libs:chat's doPostAction posts /posts/{id}/actions/{action_id}, the backend calls it, the model votes per chosen option
#   Q4  libs:chat refuses a poll whose version is not 1 (the post then reads as plain text)
#   Q5  the poll's words are string resources in English and Spanish, never literals in Kotlin
# then plants a defect per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {   # check <app copy> <libs/chat copy>
python3 - "$1" "$2" <<'PY'
import os, re, sys
app, lib = sys.argv[1], sys.argv[2]
bad = []
def read(*p):
    with open(os.path.join(*p), encoding="utf-8") as f: return f.read()
kt = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudsuperintel")
cm = os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel")   # #2490 the shared half
ch = os.path.join(lib, "src/commonMain/kotlin/com/diegonmarcos/superapp/chat")
scr = read(kt, "ui/TopicsScreen.kt"); bub = read(kt, "ui/PollBubble.kt"); model = read(cm, "TopicsModel.kt"); be = read(kt, "ChatBackend.kt"); host = read(kt, "ui/TopicsHost.kt")
# Q1
if "if (m.poll != null) PollBody(" not in scr or "else Text(m.text" not in scr: bad.append("Q1 the bubble must draw a poll with PollBody and every other message with its text")
if "onVote = model::vote" not in host: bad.append("Q1 TopicsHost does not wire the vote to the model")
# Q2
if '"post_edited"' not in read(ch, "MattermostJson.kt") or "MattermostEvent.Edited(" not in read(ch, "MattermostJson.kt"): bad.append("Q2 libs:chat does not turn post_edited into MattermostEvent.Edited")
if "is MattermostEvent.Edited -> onEvent(ChatLive.Edited(" not in be: bad.append("Q2 the backend does not map the Edited event")
if "is ChatLive.Edited -> edit(e.post)" not in model: bad.append("Q2 the model ignores the Edited event")
# Q3
if "/api/v4/posts/$postId/actions/$actionId" not in read(ch, "MattermostClient.kt"): bad.append("Q3 libs:chat has no doPostAction on /posts/{id}/actions/{action_id}")
if "session().client.doPostAction(postId, actionId)" not in be: bad.append("Q3 the backend does not vote through doPostAction")
if "presses.forEach { c -> backend.vote(" not in model: bad.append("Q3 the model does not press one action per chosen option")
# Q4
if "p.optInt(\"v\", -1) != VERSION) return null" not in read(ch, "MattermostPoll.kt"): bad.append("Q4 MattermostPolls.parse does not refuse a version other than 1")
# Q5
for k in ("topics_poll", "topics_poll_multiple", "topics_poll_vote", "topics_poll_no_votes"):
    for lang, root in (("values", "app/src/commonMain/composeResources"), ("values-es", "app/src/main/res")):   # #2490 the shared screens' strings
        if 'name="%s"' % k not in read(app, root, lang, "strings.xml"): bad.append("Q5 %s lacks %s" % (lang, k))
    if "Res.string.%s" % k not in bub: bad.append("Q5 PollBubble does not use Res.string.%s" % k)
if "Res.plurals.topics_poll_votes" not in bub: bad.append("Q5 PollBubble does not use the votes plural")
if re.search(r'Text\(\s*"(Poll|Vote|Multiple|votes?)\b', bub): bad.append("Q5 PollBubble spells a word of its own")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

LIB="$APP/../ab_cloud-libs-shared/libs/chat"
echo "[superintel-poll] the poll bubble, the vote and the live edit"
out="$(check "$APP" "$LIB")" && ok "Q1-Q5 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
KT=app/src/main/java/com/diegonmarcos/cloudsuperintel
CM=app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel
CH=src/commonMain/kotlin/com/diegonmarcos/superapp/chat
mutant() {   # mutant <name> <edit run in the copy of the app (cwd $W/app; the lib copy is $W/lib)> <needle expected in the output>
  rm -rf "$W/app" "$W/lib"; mkdir -p "$W/app"; cp -r "$APP/app" "$W/app/app"; cp -r "$LIB" "$W/lib"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" "$W/lib" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "a poll draws as plain text"      "sed -i 's/if (m.poll != null) PollBody(/if (false) PollBody(/' $KT/ui/TopicsScreen.kt"              "Q1 the bubble must draw a poll"
mutant "plain messages lose their text"  "sed -i 's/else Text(m.text/else Text(\"\"/' $KT/ui/TopicsScreen.kt"                                  "Q1 the bubble must draw a poll"
mutant "the vote is not wired"           "sed -i 's/onVote = model::vote, //' $KT/ui/TopicsHost.kt"                                           "Q1 TopicsHost does not wire the vote"
mutant "post_edited is not parsed"       "sed -i 's/\"post_edited\"/\"post_edit\"/' ../lib/$CH/MattermostJson.kt" "Q2 libs:chat does not turn post_edited"
mutant "the backend drops Edited"        "sed -i 's/is MattermostEvent.Edited -> /is MattermostEvent.Edited -> Unit; /' $KT/ChatBackend.kt"    "Q2 the backend does not map the Edited"
mutant "the model ignores Edited"        "sed -i 's/is ChatLive.Edited -> edit(e.post)/is ChatLive.Edited -> Unit/' $CM/TopicsModel.kt"        "Q2 the model ignores the Edited"
mutant "doPostAction goes elsewhere"     "sed -i 's#/actions/#/action/#' ../lib/$CH/MattermostClient.kt"                                       "Q3 libs:chat has no doPostAction"
mutant "the backend does not vote"       "sed -i 's/session().client.doPostAction(postId, actionId)/Unit/' $KT/ChatBackend.kt"                 "Q3 the backend does not vote"
mutant "one action for all choices"      "sed -i 's/presses.forEach { c -> backend.vote(/presses.take(1).forEach { c -> backend.vote(/' $CM/TopicsModel.kt" "Q3 the model does not press one action"
mutant "any poll version is accepted"    "sed -i 's/!= VERSION) return null/< 0) return null/' ../lib/$CH/MattermostPoll.kt"                   "Q4 MattermostPolls.parse does not refuse"
mutant "Spanish lacks a string"          "sed -i '/name=\"topics_poll_vote\"/d' app/src/main/res/values-es/strings.xml"                        "Q5 values-es lacks topics_poll_vote"
mutant "the bubble spells its caption"   "echo 'val x = Text(\"Poll\")' >> $KT/ui/PollBubble.kt"                                               "Q5 PollBubble spells a word"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
