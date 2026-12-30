package com.diegonmarcos.cloudbrowser.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudbrowser.sites.WebyFolder
import com.diegonmarcos.cloudbrowser.sites.objects
import com.diegonmarcos.cloudbrowser.sites.text
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.WebPane
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The page: the tab's toolbar, the favourites bar and the framed site. A site that refuses frames says so instead of a blank pane. */
@Composable
internal fun PagePane(state: BrowserState, openOutside: (String) -> Unit, menu: (String) -> List<Link>) {
    val tab = state.tab ?: return
    Column(Modifier.fillMaxSize()) {
        ChipRow {
            Chip("Back", enabled = tab.back.isNotEmpty()) { state.back() }
            Chip("Forward", enabled = tab.forward.isNotEmpty()) { state.forward() }
            Chip("Reload") { state.reload() }
            Chip(if (state.bookmarks.any { it.url == tab.url }) "Bookmarked" else "Bookmark", tag = "bookmark") { state.toggleBookmark(tab.url) }
            Chip("Open in new tab", tag = "open_outside") { openOutside(tab.url) }
        }
        ChipRow {
            for (entry in state.decl.favouritesBar) {
                var open by remember { mutableStateOf(false) }
                val url = entry["url"].text()
                Box {
                    Chip(entry["title"].text()) { if (url.isNotEmpty()) state.open(url) else open = true }
                    DropdownMenu(open, { open = false }) {
                        val rows = entry["items"].objects().map { Link(it["title"].text(), it["url"].text()) }.ifEmpty { menu(entry["menu"].text()) }
                        for (row in rows) DropdownMenuItem(text = { Text(row.title) }, onClick = { open = false; state.open(row.url) })
                    }
                }
            }
        }
        if (state.decl.refusesFrames(tab.url)) {
            Column(Modifier.fillMaxSize().padding(24.dp).testTag("frame_refused"), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("${hostOf(tab.url)} does not allow being shown inside another page.", color = LocalKitPalette.current.textPrimary, textAlign = TextAlign.Center)
                Text(tab.url, color = LocalKitPalette.current.textSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
                Chip("Open in new tab") { openOutside(tab.url) }
            }
        } else {
            Text("Page stays empty? The site refuses frames: use Open in new tab.", color = LocalKitPalette.current.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp))
            key(state.current, tab.reloads) { WebPane(tab.url, Modifier.fillMaxWidth().weight(1f)) }
        }
    }
}

/** The address page the URL bar opens: type, or pick from bookmarks and history. */
@Composable
internal fun AddressPage(state: BrowserState, done: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Entry("Address or search (${state.engine?.label.orEmpty()})", state.tab?.url.orEmpty(), "address") { text -> resolveInput(text, state.engine)?.let(done) }
        Listing("address:list") {
            heading("Bookmarks")
            items(state.bookmarks.toList()) { Line(it.title, it.url) { done(it.url) } }
            heading("History")
            items(state.history.map { it.url }.distinct().take(50)) { Line(hostOf(it), it) { done(it) } }
        }
    }
}

@Composable
internal fun TabsPage(state: BrowserState, done: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ChipRow {
            Chip("New tab", tag = "new_tab") { state.newTab(); done() }
            Chip("New private tab") { state.newTab(private = true); done() }
            Chip("Close all") { state.closeAll() }
        }
        Listing("tabs") {
            items(state.tabs.size) { i ->
                val t = state.tabs[i]
                Line((if (i == state.current) "> " else "") + hostOf(t.url) + if (t.private) " (private)" else "", t.url, "Close", { state.close(i) }) { state.select(i); done() }
            }
        }
    }
}

@Composable
internal fun FavouritesPage(state: BrowserState, open: (String) -> Unit) {
    Listing("favourites") {
        heading("Mine")
        if (state.bookmarks.isEmpty()) item { Line("No bookmarks yet", "Bookmark on a page adds it here") }
        items(state.bookmarks.toList()) { Line(it.title, it.url, "Remove", { state.toggleBookmark(it.url) }) { open(it.url) } }
        for ((group, links) in state.decl.favourites.groupBy { it.group }) {
            heading(group)
            items(links) { Line(it.title, it.url) { open(it.url) } }
        }
    }
}

/** The AI button's page: a question or a search, sent to a declared engine. The agent that reads and acts on the page needs the phone's key engine. */
@Composable
internal fun SearchPage(state: BrowserState, open: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ChipRow { for (e in state.decl.engines) Chip(e.label, selected = e.id == state.engine?.id) { state.chooseEngine(e.id) } }
        Entry("Ask or search", "", "ai_query") { text -> resolveInput(text, state.engine)?.let(open) }
        Line("Page agent", "Summarise, translate and act on a page use the model key held by the installed app: they run on the phone.")
    }
}

/** Weby: the SuperApp's phone folders as web links; an app with no web address is listed and inert. */
@Composable
internal fun WebyWebPage(folders: List<WebyFolder>, open: (String) -> Unit) {
    var shown by remember { mutableStateOf<String?>(null) }
    val flat = folders.flatMap { f -> listOf(f.title to f) + f.folders.map { "${f.title} › ${it.title}" to it } }
    Listing("weby") {
        for ((path, folder) in flat) {
            item { Line(path, "${folder.tiles.count { it.url != null }} of ${folder.tiles.size} have a web address") { shown = if (shown == path) null else path } }
            if (shown == path) items(folder.tiles) { tile ->
                val url = tile.url
                Line("    ${tile.label}", url ?: "No web address", onClick = url?.let { u -> { open(u) } })
            }
        }
    }
}

@Composable
internal fun HistoryPage(state: BrowserState, open: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ChipRow { Chip("Clear history") { state.clearHistory() } }
        Listing("history") {
            if (state.history.isEmpty()) item { Line("No history yet") }
            for ((day, visits) in state.history.groupBy { FleetClock.ymdHms(it.atMs).substringBefore(' ') }) {
                heading(day)
                items(visits) { Line(hostOf(it.url), "${FleetClock.hm(it.atMs)}  ${it.url}") { open(it.url) } }
            }
        }
    }
}

@Composable
internal fun VisitedPage(state: BrowserState, open: (String) -> Unit) {
    Listing("visited") {
        items(state.history.groupBy { hostOf(it.url) }.toList().sortedByDescending { it.second.size }) { (host, visits) ->
            Line(host, "${visits.size} visit(s), last ${FleetClock.ymdHms(visits.maxOf { it.atMs })}") { open(visits.first().url) }
        }
    }
}
