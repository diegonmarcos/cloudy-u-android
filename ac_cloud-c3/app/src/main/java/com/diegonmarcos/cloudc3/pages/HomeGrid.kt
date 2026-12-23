package com.diegonmarcos.cloudc3.pages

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
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.NavHierarchy
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #2182 Home: the grouped icon grid of Cloud SuperApp > Cloud > Apps (section title, group title, tiles), over THIS app's declared pages.
 * #2250 the grid IS the declared hierarchy, the one the navbars draw: a section per bar parent in bar order (Home itself excepted), then the sections off the bar;
 * inside a section one group per row the navbar draws there - under its horizontal parent when it declares any ([NavHierarchy]) - and, for a section with no rows,
 * one group per top page (its page and the pages below it). A section drawn inside another (Diagrams, Health's Apps rows) appears there and nowhere else.
 * Pure over the declaration so the JVM suite runs it on the repository's own build.json. A tile per page and per page below it
 * (a page deeper than that is reached by opening its parent, which draws the strip that holds it). A tile is a page's OWN icon, as its strip chip
 * draws it (a page declared emoji_only draws its leading emoji instead, as the chip does), with the name to the RIGHT of it.
 */
object HomeGrid {
    /** One tile: the page [page] of [section]; [icon] its declared icon name, [emoji] its leading emoji when the page is emoji_only (else ""), [label] the name beside it. */
    data class Tile(val section: String, val page: String, val label: String, val icon: String, val emoji: String)
    /** One row; [parent] the label of the horizontal parent it sits under ("" = none). */
    data class Group(val title: String, val tiles: List<Tile>, val parent: String = "")
    data class Section(val id: String, val title: String, val groups: List<Group>)

    private val lead = Regex("^[^\\p{L}\\p{N}]+")
    fun plain(label: String): String = lead.replace(label, "").trim().ifEmpty { label }
    private fun emojiOf(p: NavPage): String = if (p.emojiOnly) lead.find(p.label)?.value?.trim().orEmpty() else ""

    /** [restyle] draws a page as its strip draws it (Projects: the Docs chip of an Apps page, [ProjectIcons.chip]). */
    fun sections(nav: NavDecl, hierarchy: NavHierarchy.Decl, restyle: (String, NavPage) -> NavPage = { _, p -> p }): List<Section> {
        fun tiles(s: NavSection, pages: List<NavPage>): List<Tile> {
            val byId = s.pages.associateBy { it.id }
            return pages.map { byId[it.id] ?: it }.flatMap { top ->
                val t = restyle(s.id, top)
                listOf(tile(s.id, t, plain(t.label))) + t.pages.map { restyle(s.id, it) }.map { c -> tile(s.id, c, plain(t.label) + " > " + plain(c.label)) }
            }
        }
        fun rows(s: NavSection): List<Group> {
            val parents = hierarchy.parentsOf(s.id)
            if (parents.isNotEmpty()) {
                val held = parents.flatMap { it.groups }.toSet()
                return parents.flatMap { p ->
                    val hosted = nav.section(p.hosts)
                    val own = p.groups.mapNotNull { id -> s.groups.firstOrNull { it.id == id } }.map { Group(it.label, tiles(s, it.pages), p.label) }
                    own + hosted?.let { h -> rows(h).map { it.copy(parent = p.label) } }.orEmpty()
                } + s.rowGroups().filter { it.id !in held }.map { Group(it.label, tiles(s, it.pages)) }
            }
            if (s.groups.isNotEmpty()) return s.rowGroups().map { Group(it.label, tiles(s, it.pages)) }
            return s.pages.flatMap { top ->
                listOf(Group(plain(top.label), tiles(s, listOf(top)))) + hierarchy.hosted.filter { h -> h.host == s.id && top.pages.any { it.id == h.page } }.mapNotNull { h ->
                    val from = nav.section(h.section) ?: return@mapNotNull null
                    val row = from.groups.firstOrNull { it.id == h.group } ?: return@mapNotNull null
                    Group(plain(top.label) + " > " + plain(top.pages.first { it.id == h.page }.label), tiles(from, row.pages))
                }
            }
        }
        val off = nav.sections.map { it.id }.filter { it !in nav.bottomNav && it !in hierarchy.inside }
        return (nav.bottomNav + off).filter { it != "home" }.mapNotNull { nav.section(it) }.map { s -> Section(s.id, s.label.uppercase(), rows(s)) }
    }

    private fun tile(section: String, p: NavPage, label: String) = Tile(section, p.id, label, p.icon, emojiOf(p))

    /** The live declaration's grid. */
    fun live(): List<Section> = sections(Declarations.nav, Declarations.hierarchy) { sec, p -> if (sec == "projects" || sec == "containers") ProjectIcons.chip(p) else p }

    /** Every page id the grid opens, its own tile or the tile of the page that holds it (depth 2 and down). */
    fun reachable(nav: NavDecl, grid: List<Section>): Set<String> {
        val tiles = grid.flatMap { s -> s.groups.flatMap { g -> g.tiles.map { it.section to it.page } } }.toSet()
        return nav.sections.filter { it.id != "home" }.flatMap { s ->
            fun walk(p: NavPage, held: Boolean): List<String> = (if (held || (s.id to p.id) in tiles) listOf(p.id) else emptyList()) + p.pages.flatMap { walk(it, held || (s.id to p.id) in tiles) }
            s.pages.flatMap { walk(it, false) }
        }.toSet()
    }
}

object HomeGridTags {
    const val LIST = "c3:homegrid:list"
    fun section(id: String) = "c3:homegrid:section:$id"
    fun parent(section: String, label: String) = "c3:homegrid:parent:$section:$label"
    fun group(section: String, title: String) = "c3:homegrid:group:$section:$title"
    fun row(section: String, title: String) = "c3:homegrid:row:$section:$title"
    fun tile(section: String, page: String) = "c3:homegrid:tile:$section:$page"
    fun icon(section: String, page: String) = "c3:homegrid:icon:$section:$page"
    fun label(section: String, page: String) = "c3:homegrid:label:$section:$page"
}

/** Width of one tile: the icon and its name side by side (a group is one sideways-scrolling row). */
private val TILE_WIDTH = 156.dp

/** The grid on its own page: scrolls by itself. */
@Composable
fun HomeGridScreen(sections: List<HomeGrid.Section>, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) { HomeGridContent(sections, onOpen) }
}

/** The grid as content of a page that scrolls (Home: the down-containers card above it). */
@Composable
fun HomeGridContent(sections: List<HomeGrid.Section>, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().testTag(HomeGridTags.LIST)) {
        for (s in sections) {
            Text(s.title, color = p.accent, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp).testTag(HomeGridTags.section(s.id)))
            var parent = ""
            for (g in s.groups) {
                if (g.parent != parent) {
                    parent = g.parent
                    if (parent.isNotEmpty()) Text(parent, color = p.accent, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag(HomeGridTags.parent(s.id, parent)))
                }
                Text(g.title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 4.dp).testTag(HomeGridTags.group(s.id, g.title)))
                // one single sideways-scrolling line per group (as the SuperApp Phone/Apps tile rows: no wrapping, no second row)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(HomeGridTags.row(s.id, g.title)), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (t in g.tiles) {
                        Row(
                            Modifier.width(TILE_WIDTH).clickable { onOpen(t.page) }.padding(horizontal = 4.dp, vertical = 6.dp).testTag(HomeGridTags.tile(s.id, t.page)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // the page's own icon (the strip chip's glyph); an emoji_only page's chip draws its emoji instead
                            if (t.emoji.isNotEmpty()) Text(t.emoji, fontSize = 20.sp, modifier = Modifier.width(24.dp).testTag(HomeGridTags.icon(s.id, t.page)))
                            else Image(rememberVectorPainter(SecondRowIcons.vector(t.icon)), contentDescription = null, colorFilter = ColorFilter.tint(p.textPrimary),
                                modifier = Modifier.size(24.dp).testTag(HomeGridTags.icon(s.id, t.page)))
                            Text(t.label, color = p.textPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp).testTag(HomeGridTags.label(s.id, t.page)))
                        }
                    }
                }
            }
        }
    }
}
