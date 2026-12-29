package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.NavHierarchy
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.homegrid.HomeGridTagSet
import com.diegonmarcos.superapp.homegrid.HomeGroup
import com.diegonmarcos.superapp.homegrid.HomeSection
import com.diegonmarcos.superapp.homegrid.HomeTile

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
    private val lead = Regex("^[^\\p{L}\\p{N}]+")
    fun plain(label: String): String = lead.replace(label, "").trim().ifEmpty { label }
    private fun emojiOf(p: NavPage): String = if (p.emojiOnly) lead.find(p.label)?.value?.trim().orEmpty() else ""

    /** [restyle] draws a page as its strip draws it (Projects: the Docs chip of an Apps page, [ProjectIcons.chip]). */
    fun sections(nav: NavDecl, hierarchy: NavHierarchy.Decl, restyle: (String, NavPage) -> NavPage = { _, p -> p }): List<HomeSection> {
        fun tiles(s: NavSection, pages: List<NavPage>): List<HomeTile> {
            val byId = s.pages.associateBy { it.id }
            return pages.map { byId[it.id] ?: it }.flatMap { top ->
                val t = restyle(s.id, top)
                listOf(tile(s.id, t, plain(t.label))) + t.pages.map { restyle(s.id, it) }.map { c -> tile(s.id, c, plain(t.label) + " > " + plain(c.label)) }
            }
        }
        fun rows(s: NavSection): List<HomeGroup> {
            val parents = hierarchy.parentsOf(s.id)
            if (parents.isNotEmpty()) {
                val held = parents.flatMap { it.groups }.toSet()
                return parents.flatMap { p ->
                    val hosted = nav.section(p.hosts)
                    val own = p.groups.mapNotNull { id -> s.groups.firstOrNull { it.id == id } }.map { HomeGroup(it.label, tiles(s, it.pages), p.label) }
                    own + hosted?.let { h -> rows(h).map { it.copy(parent = p.label) } }.orEmpty()
                } + s.rowGroups().filter { it.id !in held }.map { HomeGroup(it.label, tiles(s, it.pages)) }
            }
            if (s.groups.isNotEmpty()) return s.rowGroups().map { HomeGroup(it.label, tiles(s, it.pages)) }
            return s.pages.flatMap { top ->
                listOf(HomeGroup(plain(top.label), tiles(s, listOf(top)))) + hierarchy.hosted.filter { h -> h.host == s.id && top.pages.any { it.id == h.page } }.mapNotNull { h ->
                    val from = nav.section(h.section) ?: return@mapNotNull null
                    val row = from.groups.firstOrNull { it.id == h.group } ?: return@mapNotNull null
                    HomeGroup(plain(top.label) + " > " + plain(top.pages.first { it.id == h.page }.label), tiles(from, row.pages))
                }
            }
        }
        val off = nav.sections.map { it.id }.filter { it !in nav.bottomNav && it !in hierarchy.inside }
        return (nav.bottomNav + off).filter { it != "home" }.mapNotNull { nav.section(it) }.map { s -> HomeSection(s.id, s.label.uppercase(), rows(s)) }
    }

    private fun tile(section: String, p: NavPage, label: String) = HomeTile(section, p.id, label, p.icon, emojiOf(p))

    /** The live declaration's grid. */
    fun live(): List<HomeSection> = sections(Declarations.nav, Declarations.hierarchy) { sec, p -> if (sec == "projects" || sec == "containers") ProjectIcons.chip(p) else p }

    /** Every page id the grid opens, its own tile or the tile of the page that holds it (depth 2 and down). */
    fun reachable(nav: NavDecl, grid: List<HomeSection>): Set<String> {
        val tiles = grid.flatMap { s -> s.groups.flatMap { g -> g.tiles.map { it.section to it.page } } }.toSet()
        return nav.sections.filter { it.id != "home" }.flatMap { s ->
            fun walk(p: NavPage, held: Boolean): List<String> = (if (held || (s.id to p.id) in tiles) listOf(p.id) else emptyList()) + p.pages.flatMap { walk(it, held || (s.id to p.id) in tiles) }
            s.pages.flatMap { walk(it, false) }
        }.toSet()
    }
}

/** Cloud C3's tags of the shared grid. */
object HomeGridTags : HomeGridTagSet("c3:homegrid")
