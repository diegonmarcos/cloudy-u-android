package com.diegonmarcos.cloudbrowser.web

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudbrowser.sites.text

/** The browser's own Configs tabs on the web: what a page can set is set here, what the phone holds is named with its reason. */
@Composable
internal fun ConfigsWebPage(page: String?, state: BrowserState, open: (String) -> Unit) {
    when (page) {
        "sites" -> VisitedPage(state, open)
        "permissions" -> Listing("configs:permissions") {
            heading("Site permissions")
            items(state.decl.permissions) { Line(it["label"].text(), "Phone default: ${it["default"].text()}. Here the browser you are using asks, and keeps your answer.") }
        }
        "browsing" -> Column(Modifier.fillMaxSize()) {
            ChipRow { for (e in state.decl.engines) Chip(e.label, selected = e.id == state.engine?.id) { state.chooseEngine(e.id) } }
            Entry("Homepage (empty: ${state.decl.defaultTabUrl})", state.homepage, "homepage") { state.chooseHomepage(it) }
            ChipRow {
                Chip("Clear history") { state.clearHistory() }
                Chip("Close all tabs") { state.closeAll() }
            }
            Listing("configs:browsing") {
                heading("Settings held by the installed app")
                items(state.decl.settings.filter { it["key"].text() !in setOf("search_engine_id", "homepage") }) { Line(it["label"].text(), it["doc"].text()) }
            }
        }
        "autocomplete" -> Listing("configs:autocomplete") {
            item { Line("Profiles, passwords and cards", "Kept encrypted on the phone and filled by the installed app. A web page cannot fill a framed site; your browser's own autofill applies there.") }
        }
        "headless" -> Listing("configs:headless") {
            item { Line("Headless Browser", "The off-screen sessions for agents run inside the installed app.") }
        }
        "gpu" -> Listing("configs:gpu") {
            item { Line("GPU", "Framed pages draw with the GPU settings of the browser you are using; the refresh-rate switch belongs to the installed app.") }
        }
        else -> Listing("configs:none") { item { Line(page.orEmpty(), "This page is the installed app's.") } }
    }
}
