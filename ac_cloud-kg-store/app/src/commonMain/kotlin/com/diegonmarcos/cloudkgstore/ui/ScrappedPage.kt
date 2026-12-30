package com.diegonmarcos.cloudkgstore.ui

import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeGrid
import com.diegonmarcos.cloudkgstore.str
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudkgstore.KgHost

object NativeTags {
    const val SCRAPPED = "scrapped_list"
    const val ME_STATE = "me_state"
    const val ME_TOKEN = "me_token"
    const val ME_CONNECT = "me_connect"
    const val ME_PULL = "me_pull"
    const val ME_FRAME = "me_frame"
    const val ME_PAGE = "me_page"
    fun card(id: String) = "scrapped:$id"
    fun home(id: String) = "home:$id"
}

/** Scrapped: one card per service of the shared Headless Browsers declaration (title, tagline, stack, note, API/MCP link). */
@Composable
fun ScrappedPage(host: KgHost) {
    // The list is the kg dataset's (#1547). A phone still holding the copy from before the list was added gets it at Cloud
    // Store's next sync: keep asking (off the main thread) until it is there, so the page fills in without a restart.
    var rows by remember { mutableStateOf(host.kg.headless) }
    LaunchedEffect(Unit) { while (rows.isEmpty()) { kotlinx.coroutines.delay(3_000); rows = host.reload().headless } }
    if (rows.isEmpty()) { KgNote(str("scrapped_none")); return }
    LazyColumn(Modifier.fillMaxSize().testTag(NativeTags.SCRAPPED)) {
        item { KgHeading(str("scrapped_heading")) }
        items(rows, key = { it.id }) { s ->
            Column(Modifier.fillMaxWidth().testTag(NativeTags.card(s.id))) {
                KgRow(s.title, s.tagline, s.service.takeIf { it.isNotBlank() }?.let { str("scrapped_service", it) }.orEmpty())
                for ((k, v) in s.stack) Text("• ${k.replaceFirstChar { it.uppercase() }}: $v", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp))
                if (s.note.isNotBlank()) Text(s.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                s.link?.let { l -> KgRow(str("scrapped_link", l.label), l.url, l.detail, onClick = { host.open(l.url) }) }
            }
        }
    }
}

/** Home: the fleet's generated grid of every declared page (#2499), then one row per section of the bottom nav, each opening it. */
@Composable
fun HomePage(sections: List<NavSection>, entries: List<Pair<String, String>>, onTile: (section: String, page: String) -> Unit, onOpen: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { FleetHomeGrid(sections, dark = true, Modifier.padding(horizontal = 12.dp)) { onTile(it.section, it.page) } }
        item { KgHeading(str("home_heading")) }
        items(entries, key = { it.first }) { (id, label) ->
            KgRow(label, onClick = { onOpen(id) })
        }
    }
}
