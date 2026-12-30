package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.GalaxyList
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #2501 the sub-page's list: every world of the group (Galaxys = our sites, Favs = other authors'), with how it is held on the
 * device, its copy's state and, for a favourite, the credit and the link to its origin. A tap opens it in a tab.
 */
@Composable
internal fun GalaxyListing(galaxy: GalaxyTabs, modifier: Modifier) {
    val p = LocalKitPalette.current
    val openInBrowser = rememberBrowser()
    val rows = galaxy.list.filter { it.group == galaxy.page }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).testTag(Tags.GALAXY_LIST),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val state = when (galaxy.status) {
                GalaxyStatus.LOADING -> fleetString("galaxy_list_loading")
                GalaxyStatus.LIVE -> fleetString("galaxy_list_live")
                GalaxyStatus.CACHED -> fleetString("galaxy_list_cached")
                GalaxyStatus.NONE -> fleetString("galaxy_list_none")
            }
            Text(fleetString("galaxy_list_count").fleetFormat(rows.size) + " · " + state, style = MaterialTheme.typography.labelSmall,
                color = p.textSecondary, modifier = Modifier.weight(1f).testTag(Tags.GALAXY_LIST_STATUS))
            IconButton(onClick = galaxy.refresh, modifier = Modifier.testTag(Tags.GALAXY_LIST_REFRESH)) {
                Icon(Icons.Filled.Refresh, fleetString("galaxy_list_refresh"), tint = p.textPrimary)
            }
        }
        rows.forEach { g -> GalaxyRow(g, open = { galaxy.worlds.firstOrNull { it.id == g.id }?.let(galaxy.open) }, origin = { openInBrowser(g.url) }) }
    }
}

@Composable
private fun GalaxyRow(g: GalaxyWorld, open: () -> Unit, origin: () -> Unit) {
    val p = LocalKitPalette.current
    KitCard(Modifier.fillMaxWidth().testTag(Tags.galaxyRow(g.id))) {
        Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 2.dp)) {
            Text(g.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = p.textPrimary)
            Text(g.url.substringAfter("://").trimEnd('/'), style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
            Text(fleetString(if (g.isBundle) "galaxy_source_bundle" else "galaxy_source_origin"),
                style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        }
        if (g.group == GalaxyList.FAVS && g.credit.isNotEmpty()) Text(g.credit, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        Text(fleetString("galaxy_origin").fleetFormat(g.url), style = MaterialTheme.typography.labelSmall, color = p.accent,
            modifier = Modifier.clickable(onClick = origin).padding(vertical = 4.dp).testTag(Tags.galaxyOrigin(g.id)))
        PlatformWorldOffline(g)
    }
}
