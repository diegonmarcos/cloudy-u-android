#!/usr/bin/env bash
# #2215 Cloud Chat channel tree (unlimited nesting): the sidebar draws the declared tree (cloudy-t-infra notify-policy.json#chat_tree) with
# collapsible folders, depth indentation and the unread / mention roll-up. The pure rules are jest-covered against the shared fixture
# (app/products/c3_tree/tree.test.ts, sidebar.test.ts); this guard proves the wiring and plants a defect per rule (each must turn RED).
#
#   T1  tree.ts keeps the rules: longest prefix wins, DM by username, projection names, the live tree from the preference (parts joined)
#   T2  the sidebar observer reads the tree state (live preference, bundled fallback) and replaces the projection categories by the tree
#   T3  categories.tsx draws a folder row (TreeFolder) and indents a tree channel by its depth; the list sizes the folder row
#   T4  a folder tap toggles the user's cloud_chat/tree_collapsed preference (savePreference), the roll-up shows on the folder
#   T5  the bundled data is the generated copy (gen_tree_data.py, the GENERATED marker) and the fixture carries a seven-level tree
#   T6  build.json::build.prepare runs the c3_tree jest tests and this guard; the @c3_tree alias is declared for tsc and babel
#   T9  #2243 no plain JS palette call inside a worklet
#   T10 #2321 the channel menu: every action, grouped, state shown, move to folder reaches the sidebar
#   T11 #2322 the sheet closes on an outside tap (not passed through) and on Back
#   T8  #2243 cloud_chat is a kept preference category
#   T7  #2243 folders: Slack caret (no folder icon), unread message count, long-press menu (a sheet, like the category menu); Unreads keeps the counts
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
T = "app/products/c3_tree/"
tree = read(T + "tree.ts"); side = read(T + "sidebar.ts"); fold = read(T + "components/tree_folder.tsx"); idx = read(T + "components/index.ts")
flat = read("app/screens/home/channel_list/categories_list/categories/helpers/observe_flattened_categories.ts")
fc = read("app/screens/home/channel_list/categories_list/categories/helpers/flatten_categories.ts")
cats = read("app/screens/home/channel_list/categories_list/categories/categories.tsx")
bj = json.loads(read("build.json")); ts = read("tsconfig.json"); bb = read("babel.config.js")
# T1
if "if (k > key)" not in tree or "} else if (k === key) {" not in tree or "return tie ? null : best;" not in tree: bad.append("T1 placeSlug lost the longest-prefix rule (a tie is UNFILED)")
if "dm_username_prefix" not in tree or "export function placeDm" not in tree: bad.append("T1 tree.ts lost the direct-message placement")
if "labels.length > 1 ? labels.slice(1) : labels" not in tree: bad.append("T1 treeCategories lost the projection naming (path below the top-level folder)")
if "`${PREF_TREE}.${i}`" not in tree or "chunks.join('')" not in tree: bad.append("T1 treeFromPreferences does not join the split parts")
if "UNFILED_NODE_ID" not in tree or "lost.length" not in tree: bad.append("T1 a channel no rule places must be drawn under UNFILED")
if "s.mentions += cs.mentions" not in tree or "s.unread = s.unread || cs.unread" not in tree: bad.append("T1 the folder roll-up (unread, mentions) is gone")
# T2
if "observeTreeState(database)" not in flat or "treeFromPreferences(list) || BUNDLED_TREE" not in flat: bad.append("T2 the sidebar does not read the live tree with the bundled fallback")
if "applyTree(processed" not in flat or "flattenCategories(withTree.rest, unreadsOnTopValue, withTree.tree)" not in flat: bad.append("T2 the sidebar does not draw the tree in place of its categories")
if "prevItem.type === 'folder' && currItem.type === 'folder'" not in flat: bad.append("T2 a folder change (collapse, roll-up) would not redraw the list")
if "type: 'folder'; nodeId: string" not in fc or "result.push(...tree.items)" not in fc: bad.append("T2 flatten_categories has no folder row or never inserts the tree")
if "catData.category.type === 'custom' ? nodeOfCategory.get(catData.category.displayName)" not in side: bad.append("T2 only the tree's projection categories may become the tree")
# T3
if "<TreeFolder" not in cats or "item.type === 'folder'" not in cats: bad.append("T3 categories.tsx does not draw the folder rows")
if "paddingLeft: item.indent * INDENT_PX" not in cats: bad.append("T3 a channel of the tree is not indented by its depth")
if "layout.size = FOLDER_ROW_HEIGHT" not in cats: bad.append("T3 the list does not size the folder row")
# T4
if "savePreference(serverUrl, [{category: PREF_CATEGORY, name: PREF_COLLAPSED" not in fold or "toggledCollapsed(" not in fold: bad.append("T4 a folder tap does not toggle the collapsed preference")
if "mentions > 0" not in fold or "styles.unread" not in fold: bad.append("T4 the folder does not show the roll-up (mentions badge, unread)")
if "observeCurrentUserId(database)" not in idx: bad.append("T4 the folder does not know the user whose preference it writes")
# T7 #2243 the folder system: a folder icon, the unread message count, a long-press menu; unread channels stay counted by their folders
menu = read("app/screens/home/channel_list/categories_list/categories/bulk_menu.ts"); head = read("app/screens/home/channel_list/categories_list/categories/header/header.tsx")
if "name={collapsed ? 'chevron-right' : 'chevron-down'}" not in fold or "unread: unreadCount" not in fold: bad.append("T7 the folder lost its caret or its unread count")
if "onLongPress={showMenu}" not in fold or "setChannelsMuted(serverUrl, channelIds, true)" not in menu or "markChannelsRead(serverUrl, channelIds)" not in menu: bad.append("T7 a folder long-press does not act on its channels")
if "openActionSheet(" not in head or "Alert.alert" in head: bad.append("T7 the category menu is not the dismissable sheet")
if "movedUp: catData.sortedChannels.filter" not in flat: bad.append("T7 the channels in the Unreads section drop out of their folder counts")
# T8 the preference category is one the database keeps: without it nothing collapses and no feed arrives
if "CLOUD_CHAT: 'cloud_chat'," not in read("app/constants/preferences.ts"): bad.append("T8 the cloud_chat preferences are dropped before they are stored")
# T9 a worklet (useAnimatedStyle) runs on the UI thread: it must not call the palette's plain JS functions (the home screen crashed)
home = read("app/screens/home/channel_list/channel_list.tsx")
if any("Theme(" in body for body in re.findall(r"useAnimatedStyle\(\(\) => \{(.*?)\n    \}", home, re.S)): bad.append("T9 a worklet calls a palette function")
# T10 #2321 the channel menu keeps every action it had, groups them, shows the state and moves to a folder of the tree
H = "app/screens/home/channel_list/categories_list/categories/"
row = read(H + "channel_menu.tsx"); pick = read(H + "folder_picker.ts")
for item in ("mark_read", "mute", "star", "move_folder", "copy_url", "copy_rss", "details", "leave"):
    if "id: '%s'," % item not in row: bad.append("T10 the channel menu lost " + item)
if "state: [" not in row or "isMuted ? 'muted'" not in row or "starred ? 'starred'" not in row: bad.append("T10 the channel menu does not show the channel state")
if "`${PREF_MOVE}${picker.channelId}`" not in pick or "movesFromPreferences(prefs)" not in flat or "nodeId = c.moveTo;" not in tree: bad.append("T10 move to folder does not move the channel in the sidebar")
# T11 #2322 a tap outside and Back close the sheet; the tap does not reach the row underneath
sheet = read("app/screens/bottom_sheet/index.tsx")
if "pressBehavior='close'" not in sheet or "enableTouchThrough={false}" not in sheet: bad.append("T11 a tap outside does not close the sheet or reaches the row underneath")
if "useAndroidHardwareBackHandler(componentId, handleClose);" not in sheet: bad.append("T11 Back does not close the sheet")
# T5
data = json.loads(read(T + "chat_tree.json")); fx = json.loads(read(T + "tree_fixture.json"))
if "GENERATED" not in data.get("_comment", "") or {k: v for k, v in data.items() if k != "_comment"} != fx["tree"]: bad.append("T5 chat_tree.json is not the generated copy of the fixture's tree")
if len([r for r in fx["seven_level"]["rows"] if r["kind"] == "folder"]) < 7: bad.append("T5 the fixture lost its seven-level tree")
# T6
prep = " ".join(bj["forks"]["chat"]["build"]["prepare"])
if "app/products/c3_tree" not in prep or "test-chat-c3-tree.sh" not in prep: bad.append("T6 build.json::build.prepare does not run the c3_tree jest tests and this guard")
if '"@c3_tree/*": ["app/products/c3_tree/*"]' not in ts or "'@c3_tree': './app/products/c3_tree'" not in bb: bad.append("T6 the @c3_tree alias is not declared for tsc and babel")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[chat-c3-tree] the channel tree is wired and guarded"
out="$(check "$APP")" && ok "T1-T11 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <shell edit run in the copy> <needle expected in the output>
  rm -rf "$W/app"; mkdir -p "$W/app"
  ( cd "$APP" && cp -r app build.json tsconfig.json babel.config.js "$W/app/" ) 2>/dev/null
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
T=app/products/c3_tree
H=app/screens/home/channel_list/categories_list/categories
mutant "the first rule wins, not the longest"  "sed -i 's/if (k > key)/if (key < 0)/' $T/tree.ts"                                     "T1 placeSlug lost the longest-prefix rule"
mutant "split parts are not joined"            "sed -i \"s/chunks.join('')/chunks[0]/\" $T/tree.ts"                                 "T1 treeFromPreferences does not join"
mutant "the mentions do not roll up"           "sed -i 's/s.mentions += cs.mentions/s.mentions += 0/' $T/tree.ts"                   "T1 the folder roll-up"
mutant "the bundled fallback is dropped"       "sed -i 's/treeFromPreferences(list) || BUNDLED_TREE/treeFromPreferences(list)/' $H/helpers/observe_flattened_categories.ts" "T2 the sidebar does not read the live tree"
mutant "the tree is never drawn"               "sed -i 's/flattenCategories(withTree.rest, unreadsOnTopValue, withTree.tree)/flattenCategories(processed, unreadsOnTopValue)/' $H/helpers/observe_flattened_categories.ts" "T2 the sidebar does not draw the tree"
mutant "a user category becomes the tree"      "sed -i \"s/catData.category.type === 'custom' ? nodeOfCategory/true ? nodeOfCategory/\" $T/sidebar.ts" "T2 only the tree's projection categories"
mutant "folders are not drawn"                 "sed -i 's/<TreeFolder/<View/' $H/categories.tsx"                                    "T3 categories.tsx does not draw the folder rows"
mutant "tree channels are not indented"        "sed -i 's/paddingLeft: item.indent \* INDENT_PX/paddingLeft: 0/' $H/categories.tsx"  "T3 a channel of the tree is not indented"
mutant "a tap does not collapse"               "sed -i 's/savePreference(serverUrl, \[{category: PREF_CATEGORY, name: PREF_COLLAPSED/noop(serverUrl, [{category: PREF_CATEGORY, name: PREF_COLLAPSED/' $T/components/tree_folder.tsx" "T4 a folder tap does not toggle"
mutant "the bundled tree is hand edited"       "python3 -c \"import json;p='$T/chat_tree.json';d=json.load(open(p));d['nodes']=d['nodes'][:1];open(p,'w').write(json.dumps(d))\"" "T5 chat_tree.json is not the generated copy"
mutant "the folder has no unread count"         "sed -i 's/unread: unreadCount/unread: 0/' $T/components/tree_folder.tsx"                "T7 the folder lost its caret or its unread count"
mutant "a folder long-press does nothing"      "sed -i 's/onLongPress={showMenu}/onLongPress={toggle}/' $T/components/tree_folder.tsx" "T7 a folder long-press"
mutant "unread channels drop from the counts"  "sed -i 's/movedUp: catData.sortedChannels.filter/dropped: catData.sortedChannels.filter/' $H/helpers/observe_flattened_categories.ts" "T7 the channels in the Unreads section"
mutant "the preferences are not stored"       "sed -i '/CLOUD_CHAT: /d' app/constants/preferences.ts"                             "T8 the cloud_chat preferences are dropped"
mutant "the palette is called in a worklet"    "sed -i 's/backgroundColor: sidebarBg}/backgroundColor: slackTheme(theme).sidebarBg}/' app/screens/home/channel_list/channel_list.tsx" "T9 a worklet calls a palette function"
mutant "the jest step is dropped"              "sed -i 's#app/products/c3_tree##' build.json"                                       "T6 build.json::build.prepare"
mutant "the alias is not declared"             "sed -i \"s#'@c3_tree': './app/products/c3_tree',##\" babel.config.js"               "T6 the @c3_tree alias"

mutant "the menu loses leave"                  "sed -i \"s/id: 'leave',/id: 'gone',/\" $H/channel_menu.tsx"                                "T10 the channel menu lost leave"
mutant "the menu hides the muted state"        "sed -i \"s/isMuted ? 'muted'/false ? 'muted'/\" $H/channel_menu.tsx"                      "T10 the channel menu does not show the channel state"
mutant "a moved channel stays put"             "sed -i 's/nodeId = c.moveTo;/nodeId = nodeId;/' $T/tree.ts"                                "T10 move to folder does not move"
mutant "an outside tap leaves the sheet open"  "sed -i \"s/pressBehavior='close'/pressBehavior='none'/\" app/screens/bottom_sheet/index.tsx" "T11 a tap outside does not close"
mutant "the outside tap reaches the row"       "sed -i 's/enableTouchThrough={false}/enableTouchThrough={true}/' app/screens/bottom_sheet/index.tsx" "T11 a tap outside does not close"
mutant "Back is not handled"                   "sed -i '/useAndroidHardwareBackHandler(componentId, handleClose);/d' app/screens/bottom_sheet/index.tsx" "T11 Back does not close"

[ "$FAILS" -eq 0 ] && echo "[chat-c3-tree] PASS" || { echo "[chat-c3-tree] FAIL ($FAILS)"; exit 1; }
