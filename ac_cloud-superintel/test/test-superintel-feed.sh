#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ test-superintel-feed — #2092 the C3 Bot is read directly         ║
# ╚══════════════════════════════════════════════════════════════════╝
#
#   F1  the feed is declared once (build.json::topics.feed: public base + path); Kotlin spells neither and holds no token
#   F2  the C3 Bot source never touches Mattermost: FeedBackend names no Mattermost class, credential or login (the login note can never come from it)
#   F3  the credential is Cloud Account's fleet.bearer, granted to this package by the catalogue and the seed, read through AccountClient
#   F4  two independent sources: Topics is up while either is (CompositeBackend), each source's note has its own tag on screen, the mirror group
#       is hidden only while the feed is up
#   F5  the mesh address is reachable: the build bakes FEED_MESH_URL from the fleet catalogue's c3-public-api and the cleartext allowlist lists it
#   F6  the messenger actions are wired from the host: reply, react, attach, open file, offline cache and the notifier
#   F7  the owner's attachment reaches the C3 Bot feed: FeedBackend overrides attach and sends the bytes through the feed client (sendFile), no
#       Cloud Chat upload; the feed client posts them to the declared send/file route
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
feed = read(os.path.join(kt, "FeedBackend.kt")); comp = read(os.path.join(kt, "CompositeBackend.kt")); screen = read(os.path.join(kt, "ui/TopicsScreen.kt")); host = read(os.path.join(kt, "ui/TopicsHost.kt"))

# F1
f = bj.get("topics", {}).get("feed", {})
if f.get("path") != "/c3bot/feed" or not str(f.get("public_base", "")).startswith("https://"): bad.append("F1 build.json::topics.feed does not declare the https public_base and the /c3bot/feed path")
for dp, dn, fn in os.walk(os.path.join(app, "app/src/main")):
    for n in fn:
        if not n.endswith(".kt"): continue
        txt = read(os.path.join(dp, n))
        if re.search(r'"[^"\n]*(c3bot/feed|api\.diegonmarcos\.com|c3-public-api)[^"\n]*"', txt): bad.append("F1 %s spells the feed address: build.json::topics.feed and the fleet catalogue are the only source" % n)
# F2
if re.search(r"MattermostSession|MattermostClient|MattermostLive|MattermostPrefs|ChatCredentials|mattermost\.", feed): bad.append("F2 FeedBackend names Mattermost: the C3 Bot source must not depend on it")
# F3
cat = read(os.path.join(app, "..", "ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt"))
line = next((l for l in cat.splitlines() if 'Entry("fleet.bearer"' in l), "")
if "PKG_SUPERINTEL" not in line: bad.append("F3 Cloud Account's catalogue does not grant fleet.bearer to Cloud SI")
vault = read(os.path.join(app, "..", "ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/settings/AccountVault.kt"))
if "cred.fleet.bearer" not in vault or not re.search(r'com\.diegonmarcos\.cloudsuperintel" to listOf\("cred\.fleet\.bearer"\)', vault): bad.append("F3 the default grant seed does not give Cloud SI cred.fleet.bearer")
if "AccountClient.credential(ctx, BEARER_ID" not in feed or 'BEARER_ID = "fleet.bearer"' not in feed: bad.append("F3 FeedBackend does not read fleet.bearer from Cloud Account")
# F4
if "f is ChatBackend.Link.Up -> f" not in comp: bad.append("F4 CompositeBackend is not up while the feed alone is up")
if "if (!feedUp) return false" not in comp: bad.append("F4 the mirror group is hidden even while the feed is down")
if "TopicsTags.sourceNote(src)" not in screen or "d.sourceNotes" not in screen: bad.append("F4 the screen has no per-source note")
# F5
if "FEED_MESH_URL" not in script or "fleetMeshUrl('c3-public-api')" not in script: bad.append("F5 build.gradle does not bake FEED_MESH_URL from the fleet catalogue")
nsc = read(os.path.join(app, "app/src/main/res/xml/network_security_config.xml"))
if "c3-public-api.mesh.diegonmarcos.com" not in nsc: bad.append("F5 the cleartext allowlist lacks the c3-public-api mesh host")
# F6
for need in ("onReply", "onReact", "onAttach", "onOpenFile"):
    if need not in screen or (need + " = ") not in host: bad.append("F6 %s is not wired between the screen and the host" % need)
for need in ("TopicsFileCache(", "TopicsNotifier(", "CompositeBackend(", "FeedBackend.create("):
    if need not in host: bad.append("F6 TopicsHost does not use %s" % need)
if "notifications" not in bj.get("perms", {}).get("needs", []): bad.append("F6 perms.needs lacks notifications")
# F7
if "override fun attach(" not in feed or "api.sendFile(" not in feed: bad.append("F7 FeedBackend does not send an attachment through the feed")
fc = read(os.path.join(app, "..", "ab_cloud-libs-shared/libs/chat/src/main/java/com/diegonmarcos/superapp/chat/C3BotFeed.kt"))
if '"/send/file$q"' not in fc: bad.append("F7 the feed client does not post to the send/file route")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[superintel-feed] the C3 Bot feed and its guards"
out="$(check "$APP")" && ok "F1-F7 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
KT=app/src/main/java/com/diegonmarcos/cloudsuperintel
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app" "$W/ab_cloud-libs-shared"; cp -r "$APP" "$W/app"
  CAT=ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt
  VLT=ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/settings/AccountVault.kt
  FCL=ab_cloud-libs-shared/libs/chat/src/main/java/com/diegonmarcos/superapp/chat/C3BotFeed.kt
  mkdir -p "$W/$(dirname "$CAT")" "$W/$(dirname "$VLT")" "$W/$(dirname "$FCL")"; cp "$APP/../$CAT" "$W/$CAT"; cp "$APP/../$VLT" "$W/$VLT"; cp "$APP/../$FCL" "$W/$FCL"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "the feed path is not declared"     "sed -i 's#\"path\": \"/c3bot/feed\"#\"path\": \"/x\"#' build.json"                      "F1 build.json::topics.feed does not declare"
mutant "the feed address is hardcoded"     "echo 'val u = \"https://api.diegonmarcos.com/pub/c3bot/feed\"' >> $KT/SiOpen.kt"        "F1 SiOpen.kt spells the feed address"
mutant "the feed backend uses Mattermost"  "echo '// MattermostSession.connect' >> $KT/FeedBackend.kt"                                "F2 FeedBackend names Mattermost"
mutant "the feed asks for the chat login"  "echo 'val x = ChatCredentials.ID_LOGIN' >> $KT/FeedBackend.kt"                            "F2 FeedBackend names Mattermost"
mutant "the bearer grant is dropped"       "sed -i '/Entry(\"fleet.bearer\"/s/PKG_SUPERINTEL/PKG_ME/' ../$CAT"                       "F3 Cloud Account's catalogue does not grant fleet.bearer"
mutant "the bearer seed is dropped"        "sed -i 's/cred.fleet.bearer/cred.fleet.nothing/' ../$VLT"                                "F3 the default grant seed"
mutant "the bearer is not read"            "sed -i 's/AccountClient.credential(ctx, BEARER_ID/Nothing.credential(ctx, BEARER_ID/' $KT/FeedBackend.kt" "F3 FeedBackend does not read fleet.bearer"
mutant "topics needs both sources up"      "sed -i 's/f is ChatBackend.Link.Up -> f/f is ChatBackend.Link.Down -> f/' $KT/CompositeBackend.kt" "F4 CompositeBackend is not up while the feed alone is up"
mutant "the mirror is always hidden"       "sed -i 's/if (!feedUp) return false/if (false) return false/' $KT/CompositeBackend.kt"    "F4 the mirror group is hidden even while the feed is down"
mutant "the per-source note is dropped"    "sed -i 's/TopicsTags.sourceNote(src)/TopicsTags.NOTE/' $KT/ui/TopicsScreen.kt"           "F4 the screen has no per-source note"
mutant "the mesh URL is not baked"         "sed -i 's/FEED_MESH_URL/FEED_X/' app/build.gradle"                                       "F5 build.gradle does not bake FEED_MESH_URL"
mutant "the mesh host is not allowed"      "sed -i '/c3-public-api.mesh/d' app/src/main/res/xml/network_security_config.xml"          "F5 the cleartext allowlist lacks"
mutant "the feed attach is dropped"        "sed -i 's/override fun attach(/fun attachX(/' $KT/FeedBackend.kt"                          "F7 FeedBackend does not send an attachment"
mutant "the feed attach uses no feed client" "sed -i 's/api.sendFile(/api.sendFileX(/' $KT/FeedBackend.kt"                             "F7 FeedBackend does not send an attachment"
mutant "the send/file route is renamed"     "sed -i 's#/send/file#/send/fileX#' ../$FCL" "F7 the feed client does not post"
mutant "the attach action is unwired"      "sed -i 's/onAttach = /onAttachX = /' $KT/ui/TopicsHost.kt"                                "F6 onAttach is not wired"
mutant "the offline cache is unwired"      "sed -i 's/TopicsFileCache(/TopicsNoCache(/' $KT/ui/TopicsHost.kt"                         "F6 TopicsHost does not use TopicsFileCache("
mutant "notifications are not declared"    "python3 -c \"import json;p='build.json';d=json.load(open(p));d['perms']['needs'].remove('notifications');json.dump(d,open(p,'w'))\"" "F6 perms.needs lacks notifications"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
