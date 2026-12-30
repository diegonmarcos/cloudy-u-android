package app.sterna.web

import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** #2490 build.json::ui as the web page reads it from its baked documents (ui.sections, ui.bottom_nav, ui.default_section). */
internal data class WebNav(val sections: List<NavSection>, val bar: List<String>, val default: String, val rowLabels: Map<String, String>) {
    fun sectionOf(pageId: String): NavSection =
        sections.firstOrNull { s -> s.pages.any { it.id == pageId } } ?: sections.first { it.id == default }

    fun section(id: String): NavSection = sections.first { it.id == id }

    companion object {
        fun parse(sectionsJson: String, bar: String, default: String): WebNav {
            val raw = Json.parseToJsonElement(sectionsJson).jsonArray.map { it.jsonObject }
            fun JsonObject.str(k: String): String = (get(k) as? JsonPrimitive)?.content.orEmpty()
            val sections = raw.map { s ->
                val pages = s.getValue("pages").jsonArray.map { it.jsonObject }
                    .map { NavPage(it.str("id"), it.str("label"), it.str("icon"), action = it.str("action")) }
                val groups = (s["groups"]?.jsonArray).orEmpty().map { it.jsonObject }.map { g ->
                    val ids = g.getValue("pages").jsonArray.map { (it as JsonPrimitive).content }
                    NavGroup(g.str("id"), g.str("label"), ids.mapNotNull { id -> pages.firstOrNull { it.id == id } })
                }
                NavSection(s.str("id"), s.str("label"), s.str("icon"), pages = pages, groups = groups)
            }
            val labels = raw.flatMap { (it["row_labels"] as? JsonObject)?.entries.orEmpty() }
                .associate { it.key to (it.value as JsonPrimitive).content }
            // a list document is JSON when build.json holds a list; the bar is a list of ids
            val ids = Json.parseToJsonElement(bar).jsonArray.map { (it as JsonPrimitive).content }
            return WebNav(sections, ids, default, labels)
        }
    }
}
