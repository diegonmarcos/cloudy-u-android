#!/usr/bin/env bash
# #2162 The emoji page search: inline under the existing search bar, emojis only, close returns to the emoji page.
#
# THE DEFECT. Searching from the emoji page showed STICKERS. The page's search answered only through the emoji
# dictionary of the optional companion APK (Cloud Keyboard does not bundle it): without it the emoji list was empty and
# the top bar (EmojiSearchBarView) showed what was left, the sticker packs. The tap also opened that second bar above the
# keyboard, and its close mark hid the bar instead of going back to the page.
#
# CHECKS
#   S1  no second bar from the emoji page: EmojiPalettesView never touches EmojiSearchBarView or toggleEmojiSearchBar,
#       and the EMOJI_SEARCH key on the emoji page begins the inline search.
#   S2  results under the existing bar: SearchBox() is followed, in the same emoji branch, by SearchResults that
#       replaces the pager; no new top-level bar view.
#   S3  close returns to the emoji page: the close mark calls endSearch(), which restores the category strip and
#       sends no panel/keyboard-closing key code.
#   S4  emojis, never stickers: the panel search reads EmojiSearchIndex (bundled CLDR names and keywords), which has no
#       sticker or GIF source; the data asset exists and answers "red heart".
#   S5  typing is routed into the field: LatinIME hands code points and delete to the panel while it searches.
#   S6  parity: every emoji category file, the pager, strip, page indicator, recents, pins, skin-tone popups, the
#       sticker/GIF tabs and the legacy bar's own sticker search are still there.
#
# SELF-PROVING: each mutation breaks one piece in a sandbox copy and must turn its check red. python3 only.
set -uo pipefail
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
SELF="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/$(basename "${BASH_SOURCE[0]}")"
K=ab_cloud-libs-shared/libs/keyboard
J=$K/src/main/java/helium314/keyboard
PANEL=$J/keyboard/emoji/EmojiPalettesView.kt
INDEX=$J/keyboard/emoji/EmojiSearchIndex.kt
BARV=$J/keyboard/emoji/EmojiSearchBarView.kt
IME=$J/latin/LatinIME.java
LOGIC=$J/latin/inputlogic/InputLogic.java
DATA=$K/src/main/assets/emoji-search/search_en.tsv
FILES=("$PANEL" "$INDEX" "$BARV" "$IME" "$LOGIC" "$DATA")
for f in "${FILES[@]}"; do [ -f "$ROOT/$f" ] || { echo "FAIL   missing input: $f"; exit 1; }; done

ROOT="$ROOT" PANEL="$PANEL" INDEX="$INDEX" BARV="$BARV" IME="$IME" LOGIC="$LOGIC" DATA="$DATA" K="$K" python3 - <<'PY'
import os, re, sys
R = os.environ["ROOT"]
rd = lambda k: open(os.path.join(R, os.environ[k]), encoding="utf-8").read()
panel, index, barv, ime, logic, data = (rd(k) for k in ("PANEL", "INDEX", "BARV", "IME", "LOGIC", "DATA"))
fails = 0
def check(name, ok, why=""):
    global fails
    print(("ok     " if ok else "FAIL   ") + name + ("" if ok else "  -- " + why))
    fails += 0 if ok else 1

# S1
check("S1 the emoji page never opens the top bar",
      "EmojiSearchBarView" not in re.sub(r"//.*", "", panel) and "toggleEmojiSearchBar" not in panel, "panel references the bar")
m = re.search(r"case KeyCode\.EMOJI_SEARCH:(.*?)break;", logic, re.S)
check("S1 EMOJI_SEARCH on the emoji page begins the inline search",
      bool(m) and "isShowingEmojiPalettes()" in m.group(1) and "beginSearch()" in m.group(1), "InputLogic branch")
# S2
body = panel[panel.index("override fun Body()"):]
i_box = body.find("SearchBox()"); i_res = body.find("SearchResults("); i_pager = body.find("HorizontalPager(", i_box)
check("S2 results replace the pager right under the one search box",
      0 <= i_box < i_res < i_pager and "if (searching)" in body[i_box:i_res], "order SearchBox, SearchResults, pager")
check("S2 one SearchBox, no second search view", panel.count("private fun SearchBox()") == 1 and panel.count("SearchBox()") == 2, "SearchBox count")
# S3
sb = panel[panel.index("private fun SearchBox()"):panel.index("private fun SearchResults")]
check("S3 the close mark calls endSearch()", re.search(r"\\u2715.*?clickable \{ endSearch\(\) \}", sb, re.S) is not None, "close mark")
es = panel[panel.index("fun endSearch()"):]; es = es[:es.index("\n    }\n")]
check("S3 endSearch restores the category strip and closes nothing else",
      "setEmojiCategoryStripShown(true)" in es and "searching = false" in es and not re.search(r"onCodeInput|requestHide|KeyCode\.|IME_HIDE", es), "endSearch body")
# S4
src = re.sub(r"/\*.*?\*/", "", index, flags=re.S); src = re.sub(r"//.*", "", src)
check("S4 the index has no sticker or GIF source", not re.search(r"Sticker|Gif|MediaItem|MediaRuntime", src), "index mentions media")
rs = panel[panel.index("private fun runSearch()"):]; rs = rs[:rs.index("\n    }\n")]
check("S4 the panel search reads EmojiSearchIndex only", "EmojiSearchIndex.search(" in rs and not re.search(r"Sticker|Gif|mediaPanel", rs), "runSearch")
rows = [l for l in data.splitlines() if l.count("\t") == 2]
check("S4 the bundled data answers red heart", len(rows) > 1500 and any(l.split("\t")[1] == "red heart" for l in rows), f"{len(rows)} rows")
# S5
route = re.search(r"getEmojiPalettesView\(\)\.getSearching\(\)(.*?)\n        \}\n", ime, re.S)
check("S5 LatinIME routes typing into the panel field",
      bool(route) and "backspace()" in route.group(1) and "appendCodePoint(" in route.group(1), "LatinIME routing")
# S6
cats = "ACTIVITIES ANIMALS_AND_NATURE EMOTICONS FLAGS FOOD_AND_DRINK OBJECTS PEOPLE_AND_BODY SMILEYS_AND_EMOTION SYMBOLS TRAVEL_AND_PLACES".split()
miss = [c for c in cats if not os.path.isfile(os.path.join(R, os.environ["K"], "src/main/assets/emoji", c + ".txt"))]
check("S6 every emoji category file still exists", not miss, str(miss))
for tok in ["HorizontalPager(", "PageIndicator()", "TypeTabRow()", "MediaType.STICKER", "MediaType.GIF", "onPinEmoji", "addRecentKey", "popups", "EmojiMerge.pinsOnLongPress", "setEmojiCategoryStripShown"]:
    check("S6 panel keeps " + tok, tok in panel, "removed")
check("S6 the legacy bar still has its sticker search", "private fun searchStickers" in barv and "private fun searchGifs" in barv, "bar stripped")
sys.exit(1 if fails else 0)
PY
rc=$?
[ "$rc" -eq 0 ] || { echo "test-emoji-inline-search: the real tree is RED"; exit 1; }
[ "${EIS_NO_MUTATIONS:-0}" = "1" ] && exit 0

MUT_FAIL=0
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mutate() {   # mutate <label> <file> <python edit of s> <check prefix that must go red>
    rm -rf "$WORK/t"; mkdir -p "$WORK/t"
    (cd "$ROOT" && cp --parents -t "$WORK/t" "${FILES[@]}"; mkdir -p "$WORK/t/$K/src/main/assets/emoji"; cp "$K"/src/main/assets/emoji/*.txt "$WORK/t/$K/src/main/assets/emoji/")
    local before; before="$(cat "$WORK/t/$2")"
    python3 -c "import re,sys; p=sys.argv[1]; s=open(p,encoding='utf-8').read(); $3; open(p,'w',encoding='utf-8').write(s)" "$WORK/t/$2"
    if [ "$before" = "$(cat "$WORK/t/$2")" ]; then echo "FAIL   mutation '$1' did not land"; MUT_FAIL=$((MUT_FAIL + 1)); return; fi
    local out; out="$(CLOUD_ANDROID_ROOT="$WORK/t" EIS_NO_MUTATIONS=1 bash "$SELF" 2>&1)"
    if grep -q "^FAIL   $4" <<<"$out"; then echo "ok     mutation '$1' turns $4 red"
    else echo "FAIL   mutation '$1' left $4 green"; MUT_FAIL=$((MUT_FAIL + 1)); fi
}
echo "== mutations =="
mutate "the page opens the top bar again" "$PANEL" "s=s.replace('.clickable { beginSearch() }','.clickable { EmojiSearchBarView(context) }',1)" "S1 the emoji page never opens"
mutate "EMOJI_SEARCH always toggles the bar" "$LOGIC" "s=s.replace('beginSearch();','toggleEmojiSearchBar();',1)" "S1 EMOJI_SEARCH"
mutate "results above the box" "$PANEL" "s=s.replace('                SearchBox()\n                if (searching) {','                if (searching) { SearchResults(0.dp) }\n                SearchBox()\n                if (searching) {',1)" "S2 results replace"
mutate "close leaves through ALPHA" "$PANEL" "s=s.replace('    fun endSearch() {\n        if (!searching) return','    fun endSearch() {\n        if (!searching) return\n        keyboardActionListener.onCodeInput(KeyCode.ALPHA, 0, 0, false)',1)" "S3 endSearch"
mutate "close mark does nothing" "$PANEL" "s=s.replace('clickable { endSearch() }','clickable { }',1)" "S3 the close mark"
mutate "the search reads stickers" "$PANEL" "s=s.replace('results = EmojiSearchIndex.search(','results = StickerRepo.packs(context).map { it.name } + EmojiSearchIndex.search(',1)" "S4 the panel search"
mutate "the index gains a sticker source" "$INDEX" "s=s.replace('object EmojiSearchIndex {','object EmojiSearchIndex {\n    fun stickers() = StickerRepo.packs()',1)" "S4 the index"
mutate "typing goes to the app again" "$IME" "s=s.replace('getEmojiPalettesView().getSearching()','getEmojiPalettesView().isShown()',1).replace('mKeyboardSwitcher.getEmojiPalettesView().appendCodePoint(searchCp)','mKeyboardSwitcher.getEmojiPalettesView().hashCode()',1)" "S5"
mutate "pager removed" "$PANEL" "s=s.replace('HorizontalPager(\n                        pagerState,','Pager2(\n                        pagerState,',1)" "S6 panel keeps HorizontalPager"
mutate "sticker tab dropped" "$PANEL" "s=s.replace('TypeTab(MediaType.STICKER','TypeTab(MediaType.EMOJI',1)" "S6 panel keeps MediaType.STICKER"
[ "$MUT_FAIL" -eq 0 ] || { echo "test-emoji-inline-search: $MUT_FAIL mutation(s) not caught"; exit 1; }
echo
echo "test-emoji-inline-search: OK (real tree green, every mutation red)"
