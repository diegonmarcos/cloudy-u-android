package com.diegonmarcos.superapp.homegrid

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * libs:home-grid: THE icon-grid Homepage of the fleet (#2182, moved out of Cloud C3 by #2465 so Capital FinTerminal draws the very same component):
 * section title, group title, one sideways-scrolling row of tiles per group, each tile the page's icon with its name beside it. The lib holds no
 * declaration: an app builds the [HomeSection] list from its own and passes it in.
 */
/** One tile: the page [page] of [section]; [icon] its declared icon name, [emoji] its leading emoji when the page is emoji_only (else ""), [label] the name beside it. */
data class HomeTile(val section: String, val page: String, val label: String, val icon: String, val emoji: String = "")

/** One row; [parent] the label of the horizontal parent it sits under ("" = none). */
data class HomeGroup(val title: String, val tiles: List<HomeTile>, val parent: String = "")

data class HomeSection(val id: String, val title: String, val groups: List<HomeGroup>)

/** The grid's test tags under the app's own [prefix]. */
open class HomeGridTagSet(private val prefix: String) {
    val list = "$prefix:list"
    fun section(id: String) = "$prefix:section:$id"
    fun parent(section: String, label: String) = "$prefix:parent:$section:$label"
    fun group(section: String, title: String) = "$prefix:group:$section:$title"
    fun row(section: String, title: String) = "$prefix:row:$section:$title"
    fun tile(section: String, page: String) = "$prefix:tile:$section:$page"
    fun icon(section: String, page: String) = "$prefix:icon:$section:$page"
    fun label(section: String, page: String) = "$prefix:label:$section:$page"
}

/** Width of one tile: the icon and its name side by side (a group is one sideways-scrolling row). */
private val TILE_WIDTH = 156.dp

/** The grid on its own page: scrolls by itself. */
@Composable
fun HomeGridScreen(sections: List<HomeSection>, tags: HomeGridTagSet, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) { HomeGridContent(sections, tags, onOpen) }
}

/** The grid as content of a page that scrolls (Home: the down-containers card above it). */
@Composable
fun HomeGridContent(sections: List<HomeSection>, tags: HomeGridTagSet, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().testTag(tags.list)) {
        for (s in sections) {
            Text(s.title, color = p.accent, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp).testTag(tags.section(s.id)))
            var parent = ""
            for (g in s.groups) {
                if (g.parent != parent) {
                    parent = g.parent
                    if (parent.isNotEmpty()) Text(parent, color = p.accent, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag(tags.parent(s.id, parent)))
                }
                Text(g.title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 4.dp).testTag(tags.group(s.id, g.title)))
                // one single sideways-scrolling line per group (as the SuperApp Phone/Apps tile rows: no wrapping, no second row)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(tags.row(s.id, g.title)), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (t in g.tiles) {
                        Row(
                            Modifier.width(TILE_WIDTH).clickable { onOpen(t.page) }.padding(horizontal = 4.dp, vertical = 6.dp).testTag(tags.tile(s.id, t.page)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // the page's own icon (the strip chip's glyph); an emoji_only page's chip draws its emoji instead
                            if (t.emoji.isNotEmpty()) Text(t.emoji, fontSize = 20.sp, modifier = Modifier.width(24.dp).testTag(tags.icon(s.id, t.page)))
                            else Image(rememberVectorPainter(SecondRowIcons.vector(t.icon)), contentDescription = null, colorFilter = ColorFilter.tint(p.textPrimary),
                                modifier = Modifier.size(24.dp).testTag(tags.icon(s.id, t.page)))
                            Text(t.label, color = p.textPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp).testTag(tags.label(s.id, t.page)))
                        }
                    }
                }
            }
        }
    }
}
