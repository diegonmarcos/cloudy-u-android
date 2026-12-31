package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * Galaxy: a browser-style world viewer. The tab strip holds the worlds open now ([Tabs]; a close button per tab, "+" opens the
 * Store to pick one); the selected tab fills the rest of the page ([WorldView]). With no tab open it says how to open one.
 */
@Composable
fun GalaxyPage(galaxy: GalaxyTabs) {
    val tabs = galaxy.state
    val onSelect = galaxy.select
    val onClose = galaxy.close
    val onAdd = galaxy.add
    val p = LocalKitPalette.current
    val open = tabs.open.mapNotNull { id -> galaxy.worlds.firstOrNull { it.id == id } }
    Column(Modifier.fillMaxSize().testTag(Tags.GALAXY)) {
        // #2510 Cloud Me's card: Galaxies | Favs rows, a tab opens its world below; a row's label opens its overview (cards, offline copies)
        galaxy.rows?.let { rows ->
            NavBarTopSecondRows(rows, if (galaxy.listing) null else tabs.selected, onSelect = { galaxy.pick(it.id) }, onReselect = { galaxy.pick(it.id) },
                dark = true, underTopChrome = false, onGroupIndex = { g -> galaxy.showPage(g.id); true })
        }
        // the embedded browser's own tab strip: only while a world is open
        if (open.isNotEmpty()) Row(
            Modifier.fillMaxWidth().background(p.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)
                .testTag(Tags.GALAXY_TABS),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            open.forEach { w ->
                val sel = w.id == tabs.selected
                Row(
                    Modifier.padding(horizontal = 2.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) p.surfaceSelected else p.surface)
                        .then(if (sel) Modifier.border(1.dp, p.accent, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { onSelect(w.id) }.padding(start = 12.dp).testTag(Tags.galaxyTab(w.id)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(w.name, style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) p.textPrimary else p.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp))
                    IconButton(onClick = { onClose(w.id) }, modifier = Modifier.size(36.dp).testTag(Tags.galaxyTabClose(w.id))) {
                        Icon(Icons.Filled.Close, fleetString("galaxy_tab_close").fleetFormat(w.name), tint = p.textSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
            IconButton(onClick = onAdd, modifier = Modifier.testTag(Tags.GALAXY_ADD)) {
                Icon(Icons.Filled.Add, fleetString("galaxy_add"), tint = p.accent)
            }
        }
        val cur = open.firstOrNull { it.id == tabs.selected }
        if (cur == null || galaxy.listing) {
            if (cur == null) Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(fleetString("galaxy_none"), style = MaterialTheme.typography.bodyMedium, color = p.textSecondary,
                    modifier = Modifier.testTag(Tags.GALAXY_EMPTY))
            }
            GalaxyListing(galaxy, Modifier.weight(1f).fillMaxWidth())
        } else {
            // #1701 a Type Model entry opens in the model viewer, every other world in the web view as before
            val model = cur.model
            if (model != null) ModelView(cur, model, Modifier.weight(1f).fillMaxWidth())
            else CompositionLocalProvider(LocalGalaxyHost provides GalaxyHost(galaxy.list.firstOrNull { it.id == cur.id },
                openWorld = { id -> galaxy.worlds.firstOrNull { it.id == id }?.let(galaxy.open) })) {
                PlatformWorldView(cur, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
