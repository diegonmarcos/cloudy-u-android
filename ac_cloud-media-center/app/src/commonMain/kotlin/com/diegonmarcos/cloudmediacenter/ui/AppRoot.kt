package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudmediacenter.Catalog
import com.diegonmarcos.cloudmediacenter.Group
import com.diegonmarcos.cloudmediacenter.MediaState
import com.diegonmarcos.cloudmediacenter.unavailable

/** Phase 1 shell over the declaration: the address, the favourites pill and page buttons, the engine switch, the seven tabs. */
@Composable
fun AppRoot(catalog: Catalog, web: Boolean) {
    var state by remember { mutableStateOf(MediaState.start(catalog)) }
    val tab = catalog.tab(state.tab)
    val page = tab.pages.firstOrNull { it.id == state.page() }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Text(state.address(catalog), Modifier.padding(12.dp))
                Strip {
                    Choice(tab.favourites.label, page == null) { state = state.openPage(MediaState.FAVOURITES) }
                    tab.pages.forEach { p -> Choice(p.label, p.id == page?.id) { state = state.openPage(p.id) } }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    if (page == null) {
                        tab.favourites.rows.forEach { row ->
                            Text(row.label, style = MaterialTheme.typography.titleMedium)
                            row.items.forEach { Text(it) }
                        }
                    } else {
                        if (page.id == "player" || page.id == "stores" || page.id == "pinterest") {
                            Strip { catalog.engines.forEach { e -> Choice(e.label, e.id == state.engine()) { state = state.useEngine(e.id) } } }
                        }
                        val engine = catalog.engines.firstOrNull { it.id == state.engine() }
                        val groups = if (page.groups.isEmpty() || engine == null || engine.id == MediaState.WEB) page.groups else engine.groups
                        Sources(groups, web)
                        page.engines.forEach { Text(it.name) }
                    }
                }
                Strip { catalog.tabs.forEach { t -> Choice(t.label, t.id == tab.id) { state = state.open(t.id) } } }
            }
        }
    }
}

@Composable
private fun Strip(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        content()
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Text(label, Modifier.clickable(onClick = onClick).padding(8.dp), color = color)
}

@Composable
private fun Sources(groups: List<Group>, web: Boolean) {
    groups.forEach { group ->
        Text(group.label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        group.sources.forEach { source ->
            val why = unavailable(source, web)
            Text(if (why == null) source.name else "${source.name} ($why)")
        }
    }
}
