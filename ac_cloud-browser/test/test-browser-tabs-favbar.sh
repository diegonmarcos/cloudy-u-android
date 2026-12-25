#!/bin/sh
# #2372 favourites bar, default tab, tab long-press Pin / Close / Move: the host wiring, and every per-tab action kept.
# Behaviour is BrowserTabsFavBarTest (JVM); here what only the fragment holds. Each mutation must turn a check red.
set -eu
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
export ROOT
cd "$(dirname "$0")"
python3 - <<'PYEOF'
import sys
sys.path.insert(0, ".")
from browser_tester import LIB, kotlin, build_json, main

HOST = LIB + "/BrowserHostFragment.kt"
GRID = LIB + "/BrowserTabGrid.kt"
BJ = "ac_cloud-browser/build.json"

def check(root, ok):
    src = kotlin(root, LIB)
    host, grid = src[HOST], src[GRID]
    b = build_json(root)["ui"]["browser"]
    ok(b["default_tab_url"] == "https://search.diegonmarcos.com", "D1 the default tab is declared")
    ok([f["url"] for f in b["favourites_bar"]] == ["https://search.diegonmarcos.com", "https://duckduckgo.com", "https://www.qwant.com", "https://www.google.com"],
       "F1 the four favourites are declared")
    ok("search.diegonmarcos.com" not in "".join(src.values()), "F2 no favourite or default url is hardcoded in the library")
    ok("if (config.defaultTabUrl.isNotBlank()) return openEntry(\"\", private_, joinTabKey)" in host, "D2 every new tab opens the default tab")
    ok("if (joinTabKey == null && raw.isNotBlank()) return openUrlInTab(url, private_)" in host, "D3 an empty new tab is always a new one")
    ok("DefaultTab.openOnStart(firstStart, lastTab != null, config.defaultTabUrl)) openEntry(\"\")" in host
       and host.find("val firstStart = !prefs.seeded()") < host.find("prefs.seedOnce("), "D4 a fresh install starts on it")
    body = host[host.find("private fun DetailBody("):]
    ok(-1 < body.find("BrowserFavBar(") < body.find("BrowserTabStrip("), "F3 the bar sits between the URL bar and the tabs")
    ok("webView?.loadResolved(item.url)" in host, "F4 a tap opens in the current tab")
    for label in ('"Open in new tab"', '"Remove"', '"Move"'):
        ok(label in host, "F5 the favourite's menu has %s" % label)
    ok('"favbar_add" ->' in host and any(i["id"] == "favbar_add" for i in b["menu"]["items"]), "F6 Add to favourites bar is in the page menu")
    ok("onLongPress = { t -> showTabMenu(t, fromStrip = true) }" in host, "T1 a long-press on a tab opens its menu")
    for label in ('"Pin it"', 'SheetRow("close", "Close")', 'SheetRow("move", "Move it")', '"move" -> movingTab = tab.key'):
        ok(label in host, "T2 the menu has %s" % label)
    ok("prefs.reorder(BrowserStripRules.reordered(prefs.all().map { it.key }, stripKeys))" in host, "T3 a drop is persisted")
    ok("movingTab != null || movingFav != null -> { movingTab = null; movingFav = null }" in host, "T4 Back cancels the move")
    # parity: every per-tab action there was before
    for a in ('"pin" -> { prefs.setPinnedById(tab.key, !tab.pinned); redraw() }', '"group" -> promptForGroup(tab, redraw)',
              '"ungroup" -> { prefs.setGroupById(tab.key, ""); redraw() }', 'closeTab(tab)', 'if (tab.pinned) "Unpin tab" else "Pin tab"',
              'SheetRow("close", "Close tab")', "onSwipeClose = { tab -> swipeClose(tab) }", "onPin = {", "onMenu = { tab -> showTabMenu(tab) }",
              "onReorder = { urls -> prefs.reorder(urls) }", "prefs.dropOnTab(", "prefs.dropOnGroup(", "onSelect = {", "onNew = {", "onTools = {"):
        ok(a in host, "P1 the tab action is kept: %s" % a)
    ok("detectDragGesturesAfterLongPress" in grid, "P2 the grid's long-press drag is kept")

main("test-browser-tabs-favbar", check, [
    ("the default tab changes", BJ, '"default_tab_url": "https://search.diegonmarcos.com"', '"default_tab_url": "https://example.org"', "D1"),
    ("a favourite is dropped", BJ, '{"title": "Qwant", "url": "https://www.qwant.com"},', "", "F1"),
    ("a new tab asks again", HOST, 'return openEntry("", private_, joinTabKey)', "Unit", "D2"),
    ("a fresh start lands on the grid", HOST, 'openEntry("") else showGrid()', "showGrid() else showGrid()", "D4"),
    ("the bar is not drawn", HOST, "BrowserFavBar(favBar,", "Spacer(favBar,", "F3"),
    ("Move it is gone", HOST, 'SheetRow("move", "Move it")', "null", "T2"),
    ("a drop is not saved", HOST, "prefs.reorder(BrowserStripRules", "Unit.also(BrowserStripRules", "T3"),
    ("Back leaves the page while moving", HOST, "movingTab != null || movingFav != null ->", "false ->", "T4"),
    ("ungroup is gone", HOST, 'prefs.setGroupById(tab.key, ""); redraw()', "redraw()", "P1"),
])
PYEOF
