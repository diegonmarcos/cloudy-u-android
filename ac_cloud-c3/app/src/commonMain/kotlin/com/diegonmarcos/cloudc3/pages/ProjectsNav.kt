package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.bottomnav.NavPage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2047 the declaration of every Projects page as written in build.json (the generated tree of data/gen_projects_nav.py): NavPage keeps
 * id, label and icon; the rest (`kind`, `project`, `nav_view`, `names`, `link`, `readme`, `stack`, `group`) is read here, by page id.
 * Pure over a sections JSON so the JVM suite runs it on the repository's own build.json.
 */
object ProjectsNav {
    private var cache: Map<String, JsonObject>? = null

    /** Every page object of [sections] (a JSON array of sections), by id, depth first. */
    fun index(sections: JsonArray): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        fun walk(pages: JsonArray?) { pages.orEmpty().mapNotNull { it as? JsonObject }.forEach { p -> str(p, "id").takeIf { it.isNotBlank() }?.let { if (it !in out) out[it] = p }; walk(p["pages"] as? JsonArray) } }
        sections.mapNotNull { it as? JsonObject }.forEach { walk(it["pages"] as? JsonArray) }
        return out
    }

    private fun live(): Map<String, JsonObject> = cache ?: runCatching {
        index(Declarations.uiSectionsJson as JsonArray)
    }.getOrDefault(emptyMap()).also { cache = it }

    fun attrs(id: String): JsonObject? = live()[id]

    fun str(o: JsonObject?, k: String): String = (o?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun strs(o: JsonObject?, k: String): List<String> = (o?.get(k) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    fun obj(o: JsonObject?, k: String): JsonObject? = o?.get(k) as? JsonObject

    /** The body a page's `kind` names; the same table the JVM suite holds against every generated page. */
    // a space-separated list, not a setOf of literals: "home" and "topology" are page kinds here AND tab ids (test-c3-shell T3 reads a literal list of tab ids as a second tab order)
    val KINDS: Set<String> = ("home repos projects_table readme decl topology project_table svc_docs svc_table svc_graphic link " +
        "mail_tables mail_inbound mail_outbound no_services").split(" ").toSet()

    /** The container names a service page selects: its data/ops_maps.json nav_views entry, else its declared names. */
    fun names(o: JsonObject?, navNames: (String) -> Set<String>): Set<String> =
        str(o, "nav_view").takeIf { it.isNotBlank() }?.let(navNames) ?: strs(o, "names").toSet()
}

/**
 * #2182 ONE icon source for a project: its Docs page (the Cloud Me > Proj chip, label with its emoji, drawn emoji only). The Apps by Proj rows (a category
 * page, a project page) draw THAT chip, never a glyph of their own: [chip] copies the Docs page's label, icon and emoji_only onto the Apps page. Pure.
 */
object ProjectIcons {
    private fun plain(label: String) = Regex("^[^\\p{L}\\p{N}]+").replace(label, "").trim().ifEmpty { label }

    /** The Docs page that stands for [page]: a project page (pj-*) for the Docs leaf whose `project` it is; a category page (cat-*) for the Docs group of that name. */
    fun docsOf(page: NavPage, docs: List<NavPage>, projectOf: (String) -> String): NavPage? = when {
        page.id.startsWith("cat-") -> docs.firstOrNull { it.pages.isNotEmpty() && plain(it.label) == plain(page.label) }
        else -> docs.flatMap { listOf(it) + it.pages }.firstOrNull { projectOf(it.id).isNotBlank() && projectOf(it.id) == page.id }
    }

    /** [page] (and the pages below it) drawn with its Docs page's label, icon and emoji_only; a page with no Docs page is returned as it is. */
    fun chip(page: NavPage, docs: List<NavPage>, projectOf: (String) -> String): NavPage {
        val d = docsOf(page, docs, projectOf)
        val own = if (d == null) page else page.copy(label = d.label, icon = d.icon, emojiOnly = d.emojiOnly)
        return own.copy(pages = page.pages.map { chip(it, docs, projectOf) })
    }

    /** The live declaration's chip (ProjectsFragment). */
    fun chip(page: NavPage): NavPage = chip(page, Declarations.projectsDocsPages) { ProjectsNav.str(ProjectsNav.attrs(it), "project") }
}
