package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.homegrid.HomeGroup
import com.diegonmarcos.superapp.homegrid.HomeSection
import com.diegonmarcos.superapp.homegrid.HomeTile

/** #2465 what the bar draws of the declaration (PM's rows) and what Home lists. Pure over the declaration, so the JVM suite runs it on build.json. */
object BarSections {
    /**
     * The sections as the shell draws them: the rows' host takes its rows' pages, one labelled group per row (horizontal_two_rows); a row section
     * other than the host is not drawn by itself.
     */
    fun shown(nav: NavDecl, rows: NavRows): List<NavSection> = nav.sections.filter { rows.host(it.id) == it.id }.map { s ->
        if (s.id != rows.into) s
        else {
            val groups = rows.rows.map { r -> NavGroup(r.section, r.label, nav.section(r.section)?.pages.orEmpty(), nav.section(r.section)?.icon.orEmpty()) }
            s.copy(pages = groups.flatMap { it.pages }, groups = groups, rows = SecondRowMode.ManyRows)
        }
    }

    /**
     * Home's grid: a section per bar section in bar order (Home itself excepted; PM's rows each their own, "PM · Equity"), then App (About and
     * Config, which are off the bar). Inside one, a row per stack section title (else the section's label); a tile per declared sub-page.
     */
    fun home(nav: NavDecl, stacks: String, rows: NavRows): List<HomeSection> {
        val bar = nav.bottomNav.filter { it != Decl.SECTION_START }.flatMap { id ->
            val label = nav.section(id)?.label.orEmpty()
            if (id == rows.into) rows.rows.map { it.section to label + " \u00B7 " + it.label } else listOf(id to label)
        }
        val app = listOf(Decl.SECTION_ABOUT, Decl.SECTION_CONFIG).mapNotNull { nav.section(it) }.map { HomeTile(it.id, it.id, it.label, it.icon) }
        return bar.mapNotNull { (id, title) -> section(nav, stacks, id, title) } + HomeSection("app", "APP", listOf(HomeGroup("App", app)))
    }

    private fun section(nav: NavDecl, stacks: String, id: String, title: String): HomeSection? {
        val s = nav.section(id) ?: return null
        val titleOf = HashMap<String, String>()
        var current = ""
        for (e in Pages.entries(stacks, id)) {
            if (e.kind == Pages.KIND_SECTION_TITLE) current = e.title else titleOf[Pages.pageIdOf(e)] = current
        }
        val groups = s.pages.groupBy { titleOf[it.id].orEmpty().ifEmpty { s.label } }
            .map { (group, pages) -> HomeGroup(group, pages.map { HomeTile(id, it.id, it.label, it.icon) }) }
        return HomeSection(id, title.uppercase(java.util.Locale.ROOT), groups)
    }
}
