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
#   F8  #2103 P1b the feed rides the fleet's SHARED transport: FeedBackend.create hands the client FleetFeedTransport (FleetHttp.routed over
#       EndpointRouter, mesh first, public fallback) and the catalogue's bases (FleetFeedPair.bases), never a hand-built mesh list; no
#       redirect is followed (routed and the plain leg both turn it off); Cloud SI starts FleetBoot (SiApp in the manifest) and Cloud Account
#       seeds it the fleet.endpoints grant; the URL baseline classifies topics.feed.public_base as routed
#   F9  #2103 P1c recovery: every refresh ends in afterRefresh (live restart + backoff retry), the host wires networkChanged, the feed store
#       keeps the cursor and the items, the sign-in redirect has its own sentence
#   F10 #2200 the private mesh is token-free: a missing Cloud Account credential never stops the feed read (FeedBackend.connect and pull do not
#       return early on a blank bearer, the client sends no Authorization header instead of refusing), and the declared channels list while
#       every source is down or the feed is empty (CompositeBackend and the TopicsModel Down branch), so Topics is never "waiting" for that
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
feed = read(os.path.join(cm, "FeedBackend.kt")) + read(os.path.join(kt, "FeedAndroid.kt")); comp = read(os.path.join(cm, "CompositeBackend.kt")); screen = read(os.path.join(kt, "ui/TopicsScreen.kt")); host = read(os.path.join(kt, "ui/TopicsHost.kt"))

# F1
f = bj.get("topics", {}).get("feed", {})
if f.get("path") != "/c3bot/feed" or not str(f.get("public_base", "")).startswith("https://") or f.get("service") != "c3-public-api": bad.append("F1 build.json::topics.feed does not declare the c3-public-api service, the https public_base and the /c3bot/feed path")
for dp, dn, fn in [w for s_ in ("main", "commonMain") for w in os.walk(os.path.join(app, "app/src", s_))]:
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
if "FEED_MESH_URL" not in script or "fleetMeshUrl(feedService)" not in script or "fleetUrl(feedService)" not in script or "buildJson.topics?.feed?.service" not in script: bad.append("F5 build.gradle does not bake FEED_MESH_URL and FEED_PUBLIC_URL from the fleet catalogue's topics.feed.service")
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
fc = read(os.path.join(app, "..", "ab_cloud-libs-shared/libs/chat/src/commonMain/kotlin/com/diegonmarcos/superapp/chat/C3BotFeed.kt"))
leg = read(os.path.join(app, "..", "ab_cloud-libs-shared/libs/chat/src/main/java/com/diegonmarcos/superapp/chat/ChatPlatformAndroid.kt"))
if '"/send/file$q"' not in fc: bad.append("F7 the feed client does not post to the send/file route")
# F8
lib = os.path.join(app, "..", "ab_cloud-libs-shared/libs")
fleet_http = read(os.path.join(lib, "fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/FleetHttp.kt"))
fleet_feed = read(os.path.join(kt, "FleetFeed.kt"))
if "C3BotFeedClient(bases, FleetFeedTransport()) { bearer().first }" not in feed or "FleetFeedPair.bases(BuildConfig.FEED_PUBLIC_URL" not in feed: bad.append("F8 FeedBackend.create does not build the client over the shared transport and the catalogue's bases")
if re.search(r"listOf\(BuildConfig\.FEED_MESH_URL", feed): bad.append("F8 FeedBackend builds its own mesh list again")
if "FleetHttp.routed(" not in fleet_feed or "idempotent = true" not in fleet_feed: bad.append("F8 FleetFeedTransport does not go through FleetHttp.routed")
if "fun routed(" not in fleet_http or ".followRedirects(false).followSslRedirects(false).addNetworkInterceptor(FleetBearerInterceptor" not in fleet_http or "route == EndpointRoute.MESH && r.code !in 200..299" not in fleet_http: bad.append("F8 FleetHttp.routed follows redirects or does not let a mesh 4xx fall through")
if "plainFeedExchange(method, url" not in fc or "c.instanceFollowRedirects = false\n        c.requestMethod" not in leg: bad.append("F8 the plain feed leg follows redirects")
manifest = read(os.path.join(app, "app/src/main/AndroidManifest.xml")); siapp = read(os.path.join(kt, "SiApp.kt"))
if 'android:name=".SiApp"' not in manifest or "FleetBoot.start(this)" not in siapp: bad.append("F8 Cloud SI does not start the fleet endpoints (SiApp, FleetBoot)")
if not re.search(r'com\.diegonmarcos\.cloudsuperintel" to listOf\(FleetEndpointsContract\.GRANT_ENDPOINTS\)', vault): bad.append("F8 Cloud Account does not seed fleet.endpoints for Cloud SI")
base = read(os.path.join(lib, "fleet-endpoints/fleet-url-baseline.txt"))
if "ac_cloud-superintel/build.json\ttopics.feed.public_base\trouted\t" not in base: bad.append("F8 the fleet URL baseline does not classify the feed as routed")
# F9
model = read(os.path.join(cm, "TopicsModel.kt"))
if not re.search(r"\n        afterRefresh\(\)\n    \}", model) or "fun networkChanged()" not in model or "backend.liveKey()" not in model: bad.append("F9 TopicsModel does not recover a source that came up later")
if "model.networkChanged()" not in host: bad.append("F9 the host does not retry on a network change")
if "override var cursor: Long" not in feed or "override fun saveItems(" not in feed: bad.append("F9 the feed store does not keep the cursor and the items")
if "sign-in page" not in feed or "e.signIn" not in feed: bad.append("F9 the sign-in redirect has no sentence of its own")
# F10
if re.search(r"isBlank\(\)\) \{ down =", feed) or "if (bearer().first.isBlank()) return emptyList()" in feed: bad.append("F10 FeedBackend stops on a blank bearer (the mesh is token-free)")
if 'throw FeedException(401, "No fleet bearer", missingBearer = true)' in fc: bad.append("F10 the feed client refuses to send without a bearer (the mesh is token-free)")
if "val mirrorOwnsGroup =" not in read(os.path.join(cm, "CompositeBackend.kt")): bad.append("F10 CompositeBackend lists the declared C3 Bot channels only while the feed is up")
if "val declared = runCatching { backend.publicChannels() }" not in model: bad.append("F10 TopicsModel lists no declared channels while every source is down")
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
CM=app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app" "$W/ab_cloud-libs-shared"; cp -r "$APP" "$W/app"
  CAT=ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt
  VLT=ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/settings/AccountVault.kt
  FCL=ab_cloud-libs-shared/libs/chat/src/commonMain/kotlin/com/diegonmarcos/superapp/chat/C3BotFeed.kt
  FLG=ab_cloud-libs-shared/libs/chat/src/main/java/com/diegonmarcos/superapp/chat/ChatPlatformAndroid.kt
  FHT=ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/FleetHttp.kt
  FUB=ab_cloud-libs-shared/libs/fleet-endpoints/fleet-url-baseline.txt
  mkdir -p "$W/$(dirname "$CAT")" "$W/$(dirname "$VLT")" "$W/$(dirname "$FCL")" "$W/$(dirname "$FHT")" "$W/$(dirname "$FLG")"; cp "$APP/../$FLG" "$W/$FLG"; cp "$APP/../$CAT" "$W/$CAT"; cp "$APP/../$VLT" "$W/$VLT"; cp "$APP/../$FCL" "$W/$FCL"; cp "$APP/../$FHT" "$W/$FHT"; cp "$APP/../$FUB" "$W/$FUB"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "the feed path is not declared"     "sed -i 's#\"path\": \"/c3bot/feed\"#\"path\": \"/x\"#' build.json"                      "F1 build.json::topics.feed does not declare"
mutant "the feed address is hardcoded"     "echo 'val u = \"https://api.diegonmarcos.com/pub/c3bot/feed\"' >> $KT/SiOpen.kt"        "F1 SiOpen.kt spells the feed address"
mutant "the feed backend uses Mattermost"  "echo '// MattermostSession.connect' >> $CM/FeedBackend.kt"                                "F2 FeedBackend names Mattermost"
mutant "the feed asks for the chat login"  "echo 'val x = ChatCredentials.ID_LOGIN' >> $CM/FeedBackend.kt"                            "F2 FeedBackend names Mattermost"
mutant "the bearer grant is dropped"       "sed -i '/Entry(\"fleet.bearer\"/s/PKG_SUPERINTEL/PKG_ME/' ../$CAT"                       "F3 Cloud Account's catalogue does not grant fleet.bearer"
mutant "the bearer seed is dropped"        "sed -i 's/cred.fleet.bearer/cred.fleet.nothing/' ../$VLT"                                "F3 the default grant seed"
mutant "the bearer is not read"            "sed -i 's/AccountClient.credential(ctx, BEARER_ID/Nothing.credential(ctx, BEARER_ID/' $KT/FeedAndroid.kt" "F3 FeedBackend does not read fleet.bearer"
mutant "topics needs both sources up"      "sed -i 's/f is ChatBackend.Link.Up -> f/f is ChatBackend.Link.Down -> f/' $CM/CompositeBackend.kt" "F4 CompositeBackend is not up while the feed alone is up"
mutant "the mirror is always hidden"       "sed -i 's/if (!feedUp) return false/if (false) return false/' $CM/CompositeBackend.kt"    "F4 the mirror group is hidden even while the feed is down"
mutant "the per-source note is dropped"    "sed -i 's/TopicsTags.sourceNote(src)/TopicsTags.NOTE/' $KT/ui/TopicsScreen.kt"           "F4 the screen has no per-source note"
mutant "the mesh URL is not baked"         "sed -i 's/FEED_MESH_URL/FEED_X/' app/build.gradle"                                       "F5 build.gradle does not bake FEED_MESH_URL"
mutant "the public URL is typed, not baked" "sed -i 's/fleetUrl(feedService)/\"x\"/' app/build.gradle"                                 "F5 build.gradle does not bake FEED_MESH_URL"
mutant "the feed service is not declared"  "sed -i 's/\"service\": \"c3-public-api\",//' build.json"                               "F1 build.json::topics.feed does not declare"
mutant "a hand-built mesh list is back"    "sed -i 's/val bases = FleetFeedPair.bases(/val bases0 = listOf(BuildConfig.FEED_MESH_URL); val bases = FleetFeedPair.bases(/' $KT/FeedAndroid.kt" "F8 FeedBackend builds its own mesh list again"
mutant "the client skips the transport"    "sed -i 's/C3BotFeedClient(bases, FleetFeedTransport())/C3BotFeedClient(bases)/' $KT/FeedAndroid.kt"                                  "F8 FeedBackend.create does not build the client over the shared transport"
mutant "the feed transport is plain"       "sed -i 's/FleetHttp.routed(/FleetHttp.plain(/' $KT/FleetFeed.kt"                               "F8 FleetFeedTransport does not go through FleetHttp.routed"
mutant "a blank bearer stops the feed"    "sed -i 's/        return try {\$/        if (bearer().first.isBlank()) { down = NOT_DELIVERED; return ChatBackend.Link.Down(down) }\n        return try {/' $CM/FeedBackend.kt" "F10 FeedBackend stops on a blank bearer"
mutant "the declared channels need the feed" "sed -i 's/val mirrorOwnsGroup =/val mirrorOwnsGroupX =/' $CM/CompositeBackend.kt" "F10 CompositeBackend lists the declared"
mutant "routed follows redirects"          "sed -i 's/.followRedirects(false).followSslRedirects(false).addNetworkInterceptor/.addNetworkInterceptor/' ../$FHT" "F8 FleetHttp.routed follows redirects"
mutant "a mesh 4xx stops"                  "sed -i 's/route == EndpointRoute.MESH \&\& r.code !in 200..299/false/' ../$FHT"            "F8 FleetHttp.routed follows redirects or does not let a mesh 4xx fall through"
mutant "the plain leg follows redirects"   "sed -i 's/c.instanceFollowRedirects = false/c.instanceFollowRedirects = true/' ../$FLG"      "F8 the plain feed leg follows redirects"
mutant "no FleetBoot at start"             "sed -i 's/FleetBoot.start(this)/Unit/' $KT/SiApp.kt"                                      "F8 Cloud SI does not start the fleet endpoints"
mutant "the endpoints grant is not seeded" "sed -i '/cloudsuperintel\" to listOf(FleetEndpointsContract.GRANT_ENDPOINTS)/d' ../$VLT"   "F8 Cloud Account does not seed fleet.endpoints"
mutant "the baseline says pending"         "sed -i 's/public_base\trouted/public_base\tpending/' ../$FUB"                             "F8 the fleet URL baseline"
mutant "no recovery after a refresh"       "sed -i 's/        afterRefresh()$/        Unit/' $CM/TopicsModel.kt"                       "F9 TopicsModel does not recover"
mutant "no retry on a network change"      "sed -i 's/model.networkChanged()/Unit/' $KT/ui/TopicsHost.kt"                             "F9 the host does not retry"
mutant "the cursor is memory only"         "sed -i 's/override var cursor: Long/var cursorX: Long/' $KT/FeedAndroid.kt"                 "F9 the feed store does not keep"
mutant "the sign-in redirect reads as a refusal" "sed -i 's/if (e.signIn) return/if (false) return/; s/e.signIn/false/' $CM/FeedBackend.kt" "F9 the sign-in redirect"
mutant "the mesh host is not allowed"      "sed -i '/c3-public-api.mesh/d' app/src/main/res/xml/network_security_config.xml"          "F5 the cleartext allowlist lacks"
mutant "the feed attach is dropped"        "sed -i 's/override fun attach(/fun attachX(/' $CM/FeedBackend.kt"                          "F7 FeedBackend does not send an attachment"
mutant "the feed attach uses no feed client" "sed -i 's/api.sendFile(/api.sendFileX(/' $CM/FeedBackend.kt"                             "F7 FeedBackend does not send an attachment"
mutant "the send/file route is renamed"     "sed -i 's#/send/file#/send/fileX#' ../$FCL" "F7 the feed client does not post"
mutant "the attach action is unwired"      "sed -i 's/onAttach = /onAttachX = /' $KT/ui/TopicsHost.kt"                                "F6 onAttach is not wired"
mutant "the offline cache is unwired"      "sed -i 's/TopicsFileCache(/TopicsNoCache(/' $KT/ui/TopicsHost.kt"                         "F6 TopicsHost does not use TopicsFileCache("
mutant "notifications are not declared"    "python3 -c \"import json;p='build.json';d=json.load(open(p));d['perms']['needs'].remove('notifications');json.dump(d,open(p,'w'))\"" "F6 perms.needs lacks notifications"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
