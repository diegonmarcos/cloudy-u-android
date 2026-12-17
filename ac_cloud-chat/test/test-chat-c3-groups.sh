#!/usr/bin/env bash
# #2082 Cloud Chat Groups: a Telegram-style group with a left topic rail, Add a Group in the + sheet, the empty Channels group
# not drawn, the group categories in the sidebar.
#
#   G1  channel.tsx draws the channel content inside C3GroupFrame, both platform branches, ChannelContent untouched inside
#   G2  the group layout has the rail (All first, one entry per topic, New Topic), opens a topic with switchToChannelById, and the
#       All view draws the stock PostList (so c3_poll polls and every post type look as in their own topic)
#   G3  the + sheet offers Add a Group (item, handler, string) beside Browse Channels, Create New Channel, Open a Direct Message, Invite
#   G4  the sidebar: GroupsSync is mounted in categories_list, writes local categories, and the Channels category is hidden only while empty
#   G5  the form screen is registered (constants, modal list, screens/index) and creates through createGroupChannel with the exact
#       <group>--<topic> channel name
#   G6  every string the Groups code shows is in assets/base/i18n/en.json
#   G7  the marker contract: parse accepts only v 1, build keeps the key order of the bridge (pure, jest-covered in group.test.ts)
#   G8  build.json::build.prepare runs the Groups jest tests and this guard
#   G9  (#2163) the sidebar drops channels whose purpose carries cloud-chat-hidden:1 (town-square), also from the unread count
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
ch = read("app/screens/channel/channel.tsx")
lay = read("app/products/c3_groups/components/group_layout.tsx")
rail = read("app/products/c3_groups/components/group_rail.tsx")
allf = read("app/products/c3_groups/components/all_feed.tsx")
grp = read("app/products/c3_groups/group.ts")
act = read("app/products/c3_groups/actions.ts")
form = read("app/screens/c3_group_form/c3_group_form.tsx")
plus = read("app/screens/home/channel_list/categories_list/header/plus_menu/index.tsx")
item = read("app/screens/home/channel_list/categories_list/header/plus_menu/item.tsx")
cl = read("app/screens/home/channel_list/categories_list/categories_list.tsx")
flat = read("app/screens/home/channel_list/categories_list/categories/helpers/observe_flattened_categories.ts")
sync = read("app/products/c3_groups/components/groups_sync.tsx")
consts = read("app/constants/screens.ts")
reg = read("app/screens/index.tsx")
en = json.loads(read("assets/base/i18n/en.json"))
bj = json.loads(read("build.json"))

# G1
m = re.search(r"<C3GroupFrame(.*?)</C3GroupFrame>", ch, re.S)
if not m: bad.append("G1 channel.tsx does not draw the content inside C3GroupFrame")
else:
    inner = m.group(1)
    if len(re.findall(r"<ChannelContent\b", inner)) != 2 or "KeyboardProvider" not in inner: bad.append("G1 both ChannelContent branches (iOS KeyboardProvider, Android) must sit inside C3GroupFrame")
    if "channelId={channelId}" not in m.group(0).split(">")[0] + inner[:80]: bad.append("G1 C3GroupFrame is not given the channelId")
if "<ChannelHeader" not in ch or ch.find("<ChannelHeader") > ch.find("<C3GroupFrame"): bad.append("G1 the channel header must stay above the frame")
# G2
for needle, why in (("ALL_TOPIC_ID", "the All entry"), ("onNewTopic", "New Topic"), ("switchToChannelById(serverUrl, id)", "opening a topic"), ("Screens.C3_GROUP_FORM", "the New Topic modal"), ("<AllFeed", "the All view")):
    if needle not in lay: bad.append("G2 group_layout.tsx lost %s" % why)
if "c3_groups.rail.new_topic" not in rail or "items.map(" not in rail or "item.pinned" not in rail: bad.append("G2 group_rail.tsx lost New Topic, the topic entries or the pinned mark")
if not re.search(r"\[\s*\{id: ALL_TOPIC_ID.*?\.\.\.topics\.map", read("app/products/c3_groups/group.ts"), re.S): bad.append("G2 railItems must put All first, then every topic")
if "from '@components/post_list'" not in allf or "<PostList" not in allf: bad.append("G2 the All view must draw the stock PostList")
if "Q.oneOf(channelIds)" not in allf: bad.append("G2 the All view must merge the posts of every topic channel")
# G3
for k in ("browseChannels", "createNewChannel", "openDirectMessage", "invitePeopleToTeam"):
    if "pickerAction='%s'" % k not in plus: bad.append("G3 the + sheet lost %s" % k)
if "pickerAction='addGroup'" not in plus or "Screens.C3_GROUP_FORM" not in plus: bad.append("G3 the + sheet has no Add a Group opening the group form")
if "addGroup:" not in item or "plus_menu.add_group.title" not in item: bad.append("G3 item.tsx has no addGroup entry")
# G4
if "<GroupsSync/>" not in cl: bad.append("G4 categories_list does not mount GroupsSync")
if "syncGroupCategories(" not in sync or "storeCategories(" not in act or "diffGroupCategories(" not in act: bad.append("G4 the sidebar sync does not write the diff of the local group categories")
if not re.search(r"filter\(\(c\) => c\.category\.type !== CHANNELS_CATEGORY \|\| c\.sortedChannels\.length > 0\)", flat): bad.append("G4 the Channels category must be hidden only while it is empty (a channel never disappears)")
if "!channels.length" not in flat and "channels.length ? [" not in flat: bad.append("G4 a category emptied by the groups must not leave a bare header")
# G5
if consts.count("C3_GROUP_FORM") < 3: bad.append("G5 C3_GROUP_FORM is not in the screen list and the modal list")
if "Screens.C3_GROUP_FORM" not in reg: bad.append("G5 screens/index.tsx does not register the group form")
if "createGroupChannel(serverUrl, made.channelName" not in form: bad.append("G5 the form does not create through createGroupChannel")
if "`${groupSlug}--${topicSlug}`" not in grp or "topicChannelName(slug, 'general')" not in grp or "topicChannelName(group.slug, t)" not in grp: bad.append("G5 channel names are not <group>--<topic>")
if "name: channelName" not in act: bad.append("G5 createGroupChannel does not send the exact channel name")
# G6
src = "".join(read(p) for p in ("app/products/c3_groups/components/group_layout.tsx", "app/products/c3_groups/components/group_rail.tsx", "app/products/c3_groups/components/all_feed.tsx", "app/screens/c3_group_form/c3_group_form.tsx", "app/screens/home/channel_list/categories_list/header/plus_menu/item.tsx"))
ids = set(re.findall(r"id[:=]\s*'((?:c3_groups|plus_menu\.add_group)[a-z_.]*)'", src))
if len(ids) < 10: bad.append("G6 the Groups code lost strings (found %d)" % len(ids))
for k in sorted(ids):
    if k not in en: bad.append("G6 %s is not in en.json" % k)
# G7
if not re.search(r"m\.v === 1", grp): bad.append("G7 parseGroupMarker must accept only version 1")
if "JSON.stringify({v: 1, g: m.g, gn: m.gn, t: m.t, l: m.l, o: m.o, i: m.i, pin: m.pin, gen: m.gen, ca: m.ca})" not in grp: bad.append("G7 buildGroupMarker lost the bridge's key order")
# G8
prep = " ".join(bj["forks"]["chat"]["build"]["prepare"])
if "app/products/c3_groups" not in prep or "test-chat-c3-groups.sh" not in prep: bad.append("G8 build.json::build.prepare does not run the Groups jest tests and this guard")
# G9 (#2163) hidden channels: the server marker keeps town-square out of the sidebar (never archived, never leaves its members)
hid = read("app/products/c3_groups/hidden.ts")
if "cloud-chat-hidden:" not in hid or "`${HIDDEN_MARKER}1`" not in hid: bad.append("G9 hidden.ts lost the cloud-chat-hidden:1 marker")
if "observeHiddenChannelIds(database)" not in flat or "withoutHidden(catData.sortedChannels, hiddenChannelIds)" not in flat: bad.append("G9 the sidebar does not drop the hidden channels")
if "withoutHidden(catData.allUnreadChannels, hiddenChannelIds)" not in flat: bad.append("G9 a hidden channel would still count as unread")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[chat-c3-groups] the Groups feature is wired and guarded"
out="$(check "$APP")" && ok "G1-G8 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app"; mkdir -p "$W/app"
  ( cd "$APP" && cp -r app assets build.json "$W/app/" ) 2>/dev/null
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
G=app/products/c3_groups
mutant "the frame is dropped"            "sed -i 's/<C3GroupFrame/<Fragment/; s#</C3GroupFrame>#</Fragment>#' app/screens/channel/channel.tsx" "G1 channel.tsx does not draw"
mutant "one platform branch leaves"      "sed -i '0,/<ChannelContent/s//<ChannelContentX/' app/screens/channel/channel.tsx" "G1 both ChannelContent branches"
mutant "the All entry is dropped"        "sed -i 's/ALL_TOPIC_ID/NOPE_ID/g' $G/components/group_layout.tsx"               "G2 group_layout.tsx lost the All entry"
mutant "New Topic is dropped"            "sed -i 's/c3_groups.rail.new_topic/gone/' $G/components/group_rail.tsx"          "G2 group_rail.tsx lost New Topic"
mutant "a topic opens without switching" "sed -i 's/switchToChannelById(serverUrl, id)/noop(id)/' $G/components/group_layout.tsx" "G2 group_layout.tsx lost opening a topic"
mutant "the rail forgets the pin mark"   "sed -i 's/item.pinned/false/' $G/components/group_rail.tsx"                         "G2 group_rail.tsx lost"
mutant "All is not first in the rail"    "sed -i 's/{id: ALL_TOPIC_ID/{idx: ALL_TOPIC_ID/' $G/group.ts"                    "G2 railItems must put All first"
mutant "All draws its own list"          "sed -i \"s#from '@components/post_list'#from '@components/other'#\" $G/components/all_feed.tsx" "G2 the All view must draw the stock PostList"
mutant "All shows one topic only"        "sed -i 's/Q.oneOf(channelIds)/channelIds[0]/' $G/components/all_feed.tsx"       "G2 the All view must merge"
mutant "Add a Group leaves the + sheet"  "sed -i \"s/pickerAction='addGroup'/pickerAction='browseChannels'/\" app/screens/home/channel_list/categories_list/header/plus_menu/index.tsx" "G3 the + sheet has no Add a Group"
mutant "Create New Channel is dropped"   "sed -i \"s/pickerAction='createNewChannel'/pickerAction='gone'/\" app/screens/home/channel_list/categories_list/header/plus_menu/index.tsx" "G3 the + sheet lost createNewChannel"
mutant "the item entry is dropped"       "sed -i 's/addGroup: {/addGroupX: {/' app/screens/home/channel_list/categories_list/header/plus_menu/item.tsx" "G3 item.tsx has no addGroup"
mutant "the sidebar sync is unmounted"   "sed -i 's#<GroupsSync/>##' app/screens/home/channel_list/categories_list/categories_list.tsx" "G4 categories_list does not mount"
mutant "the sync writes nothing"         "sed -i 's/storeCategories(/noop(/' $G/actions.ts"                                "G4 the sidebar sync does not write"
mutant "Channels is hidden always"       "sed -i 's/ || c.sortedChannels.length > 0//' app/screens/home/channel_list/categories_list/categories/helpers/observe_flattened_categories.ts" "G4 the Channels category must be hidden only while it is empty"
mutant "an emptied category keeps a header" "sed -i 's/channels.length ? \[/true ? [/; s/!channels.length/false/' app/screens/home/channel_list/categories_list/categories/helpers/observe_flattened_categories.ts" "G4 a category emptied by the groups"
mutant "the form is unregistered"        "sed -i 's/C3_GROUP_FORM/C3_GONE/g' app/constants/screens.ts"                     "G5 C3_GROUP_FORM is not in the screen list"
mutant "the form is not in the registry" "sed -i 's/Screens.C3_GROUP_FORM/Screens.CODE/' app/screens/index.tsx"            "G5 screens/index.tsx does not register"
mutant "the form uses the stock create"  "sed -i 's/createGroupChannel(serverUrl, made.channelName/createChannel(serverUrl, made.channelName/' app/screens/c3_group_form/c3_group_form.tsx" "G5 the form does not create through createGroupChannel"
mutant "the channel name drifts"         "sed -i '/topicChannelName = /s/--/_/' $G/group.ts"                              "G5 channel names are not <group>--<topic>"
mutant "the exact name is not sent"      "sed -i 's/name: channelName/name: displayName/' $G/actions.ts"                   "G5 createGroupChannel does not send the exact channel name"
mutant "a string is missing from en.json" "sed -i '/\"c3_groups.new_topic\"/d' assets/base/i18n/en.json"                     "G6 c3_groups.new_topic is not in en.json"
mutant "any marker version is accepted"  "sed -i 's/m.v === 1/true/' $G/group.ts"                                          "G7 parseGroupMarker must accept only version 1"
mutant "the marker key order drifts"     "sed -i 's/pin: m.pin, gen: m.gen, ca: m.ca})/ca: m.ca, pin: m.pin, gen: m.gen})/' $G/group.ts" "G7 buildGroupMarker lost the bridge's key order"
mutant "the hidden marker is renamed"     "sed -i 's/cloud-chat-hidden:/cloud-chat-shown:/' $G/hidden.ts"                    "G9 hidden.ts lost the cloud-chat-hidden:1 marker"
mutant "the sidebar keeps hidden channels" "sed -i 's/withoutHidden(catData.sortedChannels, hiddenChannelIds)/catData.sortedChannels/' app/screens/home/channel_list/categories_list/categories/helpers/observe_flattened_categories.ts" "G9 the sidebar does not drop the hidden channels"
mutant "the jest step is dropped"        "sed -i 's#app/products/c3_groups#app/products/gone#' build.json"                 "G8 build.json::build.prepare"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
