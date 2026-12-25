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
from browser_tester import LIB, APP, kotlin, build_json, main

HOST = LIB + "/BrowserHostFragment.kt"
GRID = LIB + "/BrowserTabGrid.kt"
BJ = "ac_cloud-browser/build.json"
UI = "ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/sites/SitesUi.kt"
MAIN = "ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/MainActivity.kt"

def check(root, ok):
    src = kotlin(root, LIB)
    app = kotlin(root, APP)
    ui, shell = app[UI], app[MAIN]
    ok(ui.count("rows = true") == 5, "L1 every Cloudy tab draws titled levels and scrolling rows", str(ui.count("rows = true")))
    ok("const val ROW_ICONS = 7" in ui and "preferSite = true" in ui, "L2 seven in view, favicons first")
    tabs, android = app[APP + "/sites/CloudyTabs.kt"], app[APP + "/sites/SitesAndroid.kt"]
    ok('decl.optJSONArray("catalogue")).objects().forEach' in tabs and tabs.find('optJSONArray("catalogue")') < tabs.find("Cloudy.sitePages(topologyJson"), "G1 GH Pages draws the catalogue first, fetched else baked")
    ok("fetch(url: String, timeoutMs: Int, key: String): String? = twice {" in android, "G2 a list fetch is retried once")
    ok('SourceStates(listOf("src_catalogue"' in ui and 'SourceStates(listOf("src_links"' in ui, "G3 each runtime source says loading or not reachable")
    ok("BrowserHostHooks.favicon =" in shell and "BrowserHostHooks.favMenu =" in shell, "F7 the app supplies the favicon service and the dropdowns")
    host, grid = src[HOST], src[GRID]
    b = build_json(root)["ui"]["browser"]
    ok(b["default_tab_url"] == "https://search.diegonmarcos.com", "D1 the default tab is declared")
    bar = b["favourites_bar"]
    ok([f["title"] for f in bar] == ["Cloud Search", "Cloud WebApps", "Linktree", "Search", "Weby", "Cloudy"], "F1 the favourites in their order")
    ok([i["title"] for i in bar[3]["items"]] == ["DuckDuckGo", "Qwant", "Google"] if len(bar) > 3 and "items" in bar[3] else False, "F1 the Search dropdown keeps the three engines")
    ok("search.diegonmarcos.com" not in "".join(src.values()), "F2 no favourite or default url is hardcoded in the library")
    ok("if (config.defaultTabUrl.isNotBlank()) return openEntry(\"\", private_, joinTabKey)" in host, "D2 every new tab opens the default tab")
    ok("if (joinTabKey == null && raw.isNotBlank()) return openUrlInTab(url, private_)" in host, "D3 an empty new tab is always a new one")
    ok("DefaultTab.openOnStart(uncleanStart, lastTab != null, config.defaultTabUrl))" in host
       and "openUrlInTab(DefaultTab.url(browserSettings.string(\"homepage\"), config.defaultTabUrl)) else showGrid()" in host, "D4 a start with no page to reopen shows it, not the grid")
    ok([s for s in b["settings"] if s["key"] == "restore_tabs_on_start"][0]["default"] is True, "D5 the app opens on the last tab")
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
    ("the app opens on Tabs again", BJ, '"default": true,\n          "label": "Reopen last tab on launch"', '"default": false,\n          "label": "Reopen last tab on launch"', "D5"),
    ("a Cloudy tab goes back to a wrapping grid", UI, "WebyPage(decl, fixed = folders, rows = true)", "WebyPage(decl, fixed = folders)", "L1"),
    ("the catalogue is not read", APP + "/sites/CloudyTabs.kt", 'decl.optJSONArray("catalogue")).objects().forEach', 'decl.optJSONArray("catalogue")).objects().none', "G1"),
    ("no retry", APP + "/sites/SitesAndroid.kt", "key: String): String? = twice {", "key: String): String? = run {", "G2"),
    ("a failing source is silent", UI, 'SourceStates(listOf("src_catalogue"', 'Spacer(listOf("src_catalogue"', "G3"),
    ("the favicon service is not installed", MAIN, "BrowserHostHooks.favicon =", "BrowserHostHooks.favicon.also", "F7"),
    ("a new tab asks again", HOST, 'return openEntry("", private_, joinTabKey)', "Unit", "D2"),
    ("a fresh start lands on the grid", HOST, "config.defaultTabUrl)) else showGrid()", "config.defaultTabUrl)) else Unit", "D4"),
    ("the bar is not drawn", HOST, "BrowserFavBar(favBar,", "Spacer(favBar,", "F3"),
    ("Move it is gone", HOST, 'SheetRow("move", "Move it")', "null", "T2"),
    ("a drop is not saved", HOST, "prefs.reorder(BrowserStripRules", "Unit.also(BrowserStripRules", "T3"),
    ("Back leaves the page while moving", HOST, "movingTab != null || movingFav != null ->", "false ->", "T4"),
    ("ungroup is gone", HOST, 'prefs.setGroupById(tab.key, ""); redraw()', "redraw()", "P1"),
])
PYEOF
