package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2250 the two declarations NavDecl does not carry, read from build.json::ui.sections, so Home and the Infra tab draw the same hierarchy:
 *  `parents` of a section: the horizontal parents above its rows, each holding row groups of the section (`groups`) or a whole section off the bar (`hosts`);
 *  `hosts` of a section: a row of an off-bar section drawn by one of its pages (`{page, section, group}`: Obsv > Health > Apps by Proj).
 * Pure, so the JVM suite runs it on the repository's own build.json; no id is spelled here.
 */
object NavHierarchy {
    /** One horizontal parent of [section]: its rows [groups], or the section [hosts] it draws whole ("" = none). */
    data class Parent(val section: String, val id: String, val label: String, val icon: String, val groups: List<String>, val hosts: String)
    /** The row [group] of section [section], drawn by the page [page] of [host]. */
    data class Hosted(val host: String, val page: String, val section: String, val group: String)
    data class Decl(val parents: List<Parent> = emptyList(), val hosted: List<Hosted> = emptyList()) {
        fun parentsOf(section: String) = parents.filter { it.section == section }
        /** Sections that are no parent of their own: hosted whole or row by row. */
        val inside: Set<String> get() = (parents.map { it.hosts }.filter { it.isNotBlank() } + hosted.map { it.section }).toSet()
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty()

    fun parse(sectionsJson: String): Decl {
        val secs = runCatching { Json.parseToJsonElement(sectionsJson) }.getOrNull() as? JsonArray ?: return Decl()
        val objs = secs.mapNotNull { it as? JsonObject }
        return Decl(
            objs.flatMap { s -> s.list("parents").mapNotNull { it as? JsonObject }.map { p -> Parent(s.s("id"), p.s("id"), p.s("label"), p.s("icon"), p.list("groups").mapNotNull { (it as? JsonPrimitive)?.content }, p.s("hosts")) } },
            objs.flatMap { s -> s.list("hosts").mapNotNull { it as? JsonObject }.map { h -> Hosted(s.s("id"), h.s("page"), h.s("section"), h.s("group")) } },
        )
    }

    /**
     * The sections as the side drawer and the title dropdown list them: a section a parent draws whole is no section of its own, and a section with parents lists
     * them as its pages, each holding the pages of its rows and of the section it hosts (Infra > Bare | Services | Diagrams > the Topology pages).
     */
    fun tree(nav: NavDecl, d: Decl): List<NavSection> {
        val whole = d.parents.map { it.hosts }.filter { it.isNotBlank() }.toSet()
        return nav.sections.filter { it.id !in whole }.map { s ->
            val rows = d.parentsOf(s.id).map { p ->
                NavPage(p.id, p.label, p.icon, pages = p.groups.flatMap { g -> s.groups.firstOrNull { it.id == g }?.pages.orEmpty() } + nav.section(p.hosts)?.pages.orEmpty())
            }
            val held = rows.flatMap { it.pages }.map { it.id }.toSet()
            if (rows.isEmpty()) s else s.copy(pages = rows + s.pages.filter { it.id !in held }, groups = emptyList(), rows = SecondRowMode.OneRow)
        }
    }

    /** A place in a section that a parent draws whole opens in that parent's section: on the parent itself when no page is named. */
    fun place(d: Decl, t: C3Nav.Target): C3Nav.Target =
        d.parents.firstOrNull { it.hosts == t.section }?.let { C3Nav.Target(it.section, t.page ?: it.id) } ?: t
}
