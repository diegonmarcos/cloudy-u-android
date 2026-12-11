#!/usr/bin/env bash
# #2087 c3-bot polls in Cloud Chat: a post with props.c3_poll is drawn by the poll renderer, never by the stock attachment buttons.
#
#   P1  content.tsx routes a post that carries c3_poll to C3Poll BEFORE any stock attachment handling, and an unparseable (unknown v)
#       poll draws nothing there (plain text), never the stock buttons
#   P2  the post body mounts Content for a c3_poll post even when it has no attachments or embeds
#   P3  the parse refuses any version but the contract's (v 1) and the tallies exist (pure, jest-covered in app/products/c3_poll/poll.test.ts)
#   P4  the renderer votes through the existing post-action client call (postActionWithCookie), once per chosen option's action, and
#       does not import the stock attachment components
#   P5  the strings the renderer shows are in assets/base/i18n/en.json
#   P6  build.json::build.prepare runs the poll's jest tests and this guard before anything is built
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
    with open(os.path.join(app, p), encoding="utf-8") as f: return f.read()
content = read("app/components/post_list/post/body/content/content.tsx")
body = read("app/components/post_list/post/body/index.tsx")
poll = read("app/products/c3_poll/poll.ts")
view = read("app/products/c3_poll/components/c3_poll.tsx")
en = json.loads(read("assets/base/i18n/en.json"))
bj = json.loads(read("build.json"))

# P1
m = re.search(r"if \(hasC3Poll\(post\.props\)\) \{(.*?)\n    \}\n", content, re.S)
if not m: bad.append("P1 content.tsx has no hasC3Poll(post.props) branch")
else:
    br = m.group(1)
    if "<C3Poll" not in br: bad.append("P1 the hasC3Poll branch does not render C3Poll")
    if "parseC3Poll(post.props)" not in br or ": null" not in br: bad.append("P1 an unparseable poll must draw nothing (plain text), not fall through to the stock attachment")
    if "return" not in br: bad.append("P1 the hasC3Poll branch does not return")
    first_stock = min([content.find(x) for x in ("contentType.message_attachment:", "post.metadata?.embeds", "<MessageAttachments") if content.find(x) >= 0] or [10**9])
    if m.start() > first_stock: bad.append("P1 the poll branch comes after the stock attachment handling")
if "<MessageAttachments" not in content: bad.append("P1 the stock attachment path was removed: it must stay for every other post")
# P2
hc = re.search(r"const hasContent = (.*);", body)
if not hc or "hasC3Poll(post.props)" not in hc.group(1): bad.append("P2 body/index.tsx hasContent does not include hasC3Poll(post.props)")
# P3
if "p.v !== C3_POLL_VERSION" not in poll or not re.search(r"C3_POLL_VERSION = 1;", poll): bad.append("P3 parseC3Poll does not refuse every version but 1")
for fn in ("tally", "totalVoters", "percent", "myChoices", "withMyVote", "showResults", "pollActionIds"):
    if "export function %s(" % fn not in poll: bad.append("P3 poll.ts lost %s" % fn)
# P4
if "postActionWithCookie(serverUrl, postId, actionIds[i]" not in view: bad.append("P4 the renderer does not vote through postActionWithCookie with the option's action id")
if "message_attachments" in view or "action_button" in view: bad.append("P4 the renderer imports the stock attachment components")
# P5
for k in re.findall(r"id: '(c3_poll\.[a-z_]+)'", view):
    if k not in en: bad.append("P5 %s is not in en.json" % k)
if len(set(re.findall(r"id: '(c3_poll\.[a-z_]+)'", view))) < 4: bad.append("P5 the renderer lost one of its four strings (poll, multiple-choice poll, vote, votes)")
# P6
prep = " ".join(bj["forks"]["chat"]["build"]["prepare"])
if "app/products/c3_poll" not in prep or "test-chat-c3-poll.sh" not in prep: bad.append("P6 build.json::build.prepare does not run the poll jest tests and this guard")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[chat-c3-poll] the poll renderer is wired and guarded"
out="$(check "$APP")" && ok "P1-P6 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
C=app/components/post_list/post/body/content/content.tsx
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app"; mkdir -p "$W/app"
  ( cd "$APP" && cp -r app assets build.json "$W/app/" ) 2>/dev/null
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "the poll branch is removed"      "sed -i 's/hasC3Poll(post.props)) {/false) {/' $C"                             "P1 content.tsx has no hasC3Poll"
mutant "the poll renders nothing"        "sed -i 's/<C3Poll/<Other/' $C"                                                 "P1 the hasC3Poll branch does not render C3Poll"
mutant "an unknown version falls through" "python3 -c \"p='$C';s=open(p).read();open(p,'w').write(s.replace(') : null;',') : undefined;'))\"" "P1 an unparseable poll must draw nothing"
mutant "the stock attachment is removed" "sed -i 's/<MessageAttachments/<Gone/' $C"                                       "P1 the stock attachment path was removed"
mutant "the body skips Content"          "sed -i 's/ || hasC3Poll(post.props))/)/' app/components/post_list/post/body/index.tsx" "P2 body/index.tsx hasContent"
mutant "any version is accepted"         "sed -i 's/p.v !== C3_POLL_VERSION/false/' app/products/c3_poll/poll.ts"        "P3 parseC3Poll does not refuse"
mutant "the tally is gone"               "sed -i 's/export function tally(/function tally(/' app/products/c3_poll/poll.ts" "P3 poll.ts lost tally"
mutant "the vote call changes"           "sed -i 's/postActionWithCookie(serverUrl, postId, actionIds\[i\]/Nope(serverUrl, postId, actionIds[i]/' app/products/c3_poll/components/c3_poll.tsx" "P4 the renderer does not vote through"
mutant "the stock buttons are imported"  "echo \"import A from '@components/post_list/post/body/content/message_attachments/action_button';\" >> app/products/c3_poll/components/c3_poll.tsx" "P4 the renderer imports the stock"
mutant "a string is missing from en.json" "sed -i '/\"c3_poll.vote\"/d' assets/base/i18n/en.json"                         "P5 c3_poll.vote is not in en.json"
mutant "the jest step is dropped"        "sed -i 's#app/products/c3_poll#app/products/gone#' build.json"                  "P6 build.json::build.prepare"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
