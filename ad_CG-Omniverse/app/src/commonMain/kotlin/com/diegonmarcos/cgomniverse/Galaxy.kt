package com.diegonmarcos.cgomniverse

import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #2501 one world of the galaxy list: [group] is [GalaxyList.GALAXYS] (our sites) or [GalaxyList.FAVS] (other authors' sites).
 * [source] "bundle" = our built site published as a release zip ([bundle], [sha256]) and served from the device; "origin" = an
 * offline copy the device downloads from [url] itself (never republished), with its [credit].
 */
data class GalaxyWorld(
    val id: String,
    val name: String,
    val group: String,
    val url: String,
    val source: String,
    val bundle: String = "",
    val sha256: String = "",
    val credit: String = "",
    val framable: Boolean = true,
) {
    val isBundle: Boolean get() = source == GalaxyList.BUNDLE && bundle.startsWith("https://") && sha256.startsWith("https://")
}

/** Where one list is published: a file of a repo under the declared repo base. */
data class GalaxyIndex(val repo: String, val path: String)

/**
 * The galaxy list is DATA read at run time (the APK carries none): the fleet dataset [DATASET] names the lists, each a worlds.json
 * its repo's Ship generates from its declarations; without the dataset (no Cloud Account, the web page) the one declared in
 * build.json::ui.stacks is read. The last list read is cached. Pure, so the JVM suite and its mutants cover it.
 */
object GalaxyList {
    const val DATASET = "fleet/cg-worlds"
    const val GALAXYS = "galaxys"
    const val FAVS = "favs"
    const val BUNDLE = "bundle"
    const val ORIGIN = "origin"

    private val ID = Regex("[a-z0-9][a-z0-9-]{0,63}")
    private val REPO = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    private val PATH = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,199}")

    /** The worlds of one published list; a row with an id that is no slug (it names a folder), a non-https address or an unknown group is dropped. */
    fun parse(json: String?): List<GalaxyWorld> {
        val arr = json?.let { parseObject(it) }?.array("worlds") ?: return emptyList()
        return arr.filterIsInstance<JsonObject>().map {
            GalaxyWorld(
                id = it.str("id"), name = it.str("name"), group = it.str("group"), url = it.str("url"), source = it.str("source"),
                bundle = it.str("bundle"), sha256 = it.str("sha256"), credit = it.str("credit"),
                framable = !it.has("framable") || it.bool("framable"),
            )
        }.filter { ID.matches(it.id) && it.url.startsWith("https://") && (it.group == GALAXYS || it.group == FAVS) }.distinctBy { it.id }
    }

    /** The cache's text: [parse] reads it back to the same list, every field kept. */
    fun encode(list: List<GalaxyWorld>): String = buildJsonObject {
        put("schemaVersion", 1)
        put("worlds", buildJsonArray {
            list.forEach { w ->
                add(buildJsonObject {
                    put("id", w.id); put("name", w.name); put("group", w.group); put("url", w.url); put("source", w.source)
                    put("bundle", w.bundle); put("sha256", w.sha256); put("credit", w.credit); put("framable", w.framable)
                })
            }
        })
    }.toString()

    private fun index(repo: String, path: String): GalaxyIndex? =
        if (REPO.matches(repo) && PATH.matches(path) && ".." !in path) GalaxyIndex(repo, path) else null

    /** The lists the fleet dataset names; empty when there is no dataset. */
    fun indexes(dataset: String?): List<GalaxyIndex> =
        dataset?.let { parseObject(it) }?.array("indexes")?.filterIsInstance<JsonObject>()?.mapNotNull { index(it.str("repo"), it.str("path")) }.orEmpty()

    /** The list build.json declares on the Galaxy page's entry (repo + path). */
    fun declared(entries: List<Entry>): List<GalaxyIndex> = entries.filter { it.kind == Pages.KIND_GALAXY }.mapNotNull { index(it.repo, it.path) }

    fun address(targets: String, i: GalaxyIndex): String? {
        val base = (parseObject(targets)?.get("repo_base") as? JsonPrimitive)?.content.orEmpty()
        return if (base.startsWith("https://")) base.trimEnd('/') + "/" + i.repo + "/raw/main/" + i.path else null
    }

    /** Every world a tab may hold: the Store's, then the galaxy worlds the Store does not have. */
    fun catalogue(store: List<World>, list: List<GalaxyWorld>): List<World> {
        val have = store.map { it.id }.toSet()
        return store + list.filter { it.id !in have }.map {
            World(id = it.id, name = it.name, url = it.url, type = "Website", dimension = "3D", framework = "", stack = emptyList(), vr = false, description = "", framable = it.framable)
        }
    }
}

/**
 * #2510 the Galaxy card's rows. build.json declares the rows (and a tab each always has); the worlds are the runtime list (the APK
 * bakes none): a row is its group's worlds in list order, then the declared tabs the list does not name.
 */
object GalaxyRows {
    fun section(declared: NavSection, list: List<GalaxyWorld>): NavSection {
        val known = declared.pages.associateBy { it.id }
        val listed = list.map { it.id }.toSet()
        val groups = declared.groups.map { g ->
            g.copy(pages = list.filter { it.group == g.id }.map { known[it.id] ?: NavPage(it.id, it.name, declared.icon) } + g.pages.filter { it.id !in listed })
        }
        return declared.copy(pages = groups.flatMap { it.pages }, groups = groups)
    }
}
