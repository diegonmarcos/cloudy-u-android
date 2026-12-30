package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONArray
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import kotlin.io.encoding.Base64

/** The values app/build.gradle bakes from build.json and the fleet declaration, one field per baked constant. */
class FinBaked(
    val sectionsB64: String,
    val bottomNav: String,
    val defaultSection: String,
    val stacksB64: String,
    val redirectsB64: String,
    val targetsB64: String,
    val navUiB64: String,
    val fleetMeshB64: String,
    val gitShortSha: String,
    val versionName: String,
)

/** Android reads them from BuildConfig; the web page from the documents its build bakes beside it. */
expect fun platformBaked(): FinBaked

/**
 * The declarations app/build.gradle bakes from build.json::ui, decoded once. [nav] is libs:bottomnav's NavDecl (bottom_nav,
 * sections, default_section): the bottom bar, the title and the first row all come from it, Kotlin names no section label.
 * [stacks] is ui.stacks (the entries of each section's page) and [targets] the declared sources those entries name, resolved at
 * build time from the SuperApp's own declarations (linktree.json, ui.app_urls), so no address is typed here or in build.json.
 */
object Decl {
    val baked: FinBaked by lazy { platformBaked() }

    val nav: NavDecl by lazy {
        NavDecl.fromBuildConfig(baked.sectionsB64, baked.bottomNav, baked.defaultSection)
    }

    val stacks: String by lazy { decode(baked.stacksB64) }
    val targets: String by lazy { decode(baked.targetsB64) }
    /** #1399 ui.redirects: removed dashboards and the (tab, sub-page) their deep links open. */
    val redirects: String by lazy { decode(baked.redirectsB64) }

    /** #1399 the declared sub-pages of [sectionId] (ui.sections[].pages: Home first) as (id, label, icon). */
    fun pages(sectionId: String): List<Triple<String, String, String>> = nav.section(sectionId)?.pages.orEmpty().map { Triple(it.id, it.label, it.icon) }

    /** #2465 ui.rows: PM's rows (the former FI, EQ, HG and PM sections), baked on the section it names (app/build.gradle). */
    val rows: NavRows by lazy {
        val sections = JSONArray(decode(baked.sectionsB64))
        NavRows.parse((0 until sections.length()).firstNotNullOfOrNull { sections.getJSONObject(it).optJSONObject("section_rows") }?.toString().orEmpty())
    }

    /**
     * The sections as the shell draws them: the rows' host takes its rows' pages, one labelled group per row (horizontal_two_rows); a row section
     * other than the host is not drawn by itself.
     */
    val barNav: NavDecl by lazy { NavDecl(nav.bottomNav, BarSections.shown(nav, rows), nav.defaultSection, nav.style, nav.paging) }

    fun shownSection(id: String): NavSection? = barNav.section(id)

    /** The declared section of [pageId] asked of [section] (a row of PM answers its own id). */
    fun owner(section: String, pageId: String): String = rows.owner(section, pageId) { id -> pages(id).map { it.first } }

    /** The private mesh's base addresses (fleet endpoint id to address), baked by app/build.gradle from the fleet declaration: nothing is typed here. */
    val fleetMesh: Map<String, String> by lazy { Mesh.parse(decode(baked.fleetMeshB64)) }

    /** The one section Kotlin dispatches on: the gear on the first row opens it (declared in ui.sections, not on the bottom bar). */
    const val SECTION_ABOUT = "about"

    /** The hidden Config section the gear on the first row opens: Sources (the catalog and the user's keys) and About. */
    const val SECTION_CONFIG = "config"

    /** #2465 the Home section: the icon grid of every menu ([ui.StartPage]). */
    const val SECTION_START = "start"

    internal fun decode(b64: String): String =
        Base64.Default.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(b64.filterNot { it.isWhitespace() }).decodeToString()
}
