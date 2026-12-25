package com.diegonmarcos.cloudbrowser.sites

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

// #2368 the pure models of the Cloudy tabs (JVM-tested in CloudyTabsTest). Each answers launcher folders for Weby's page.

private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }
private fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).map { this!!.optString(it) }
private fun parsed(json: String?): JSONObject? = runCatching { JSONObject(json ?: return null) }.getOrNull()

/**
 * Lnktree: every page of Cloud Me's Lnktree, Prof and Pers sections. [decl] = ui.cloudy.lnktree as app/build.gradle baked it from
 * ac_cloud-me: sections (groups and the page tree), pages ("section/id" -> the page file's link and QR items), links (me-links id ->
 * address), area_labels. One folder per category = section, the section's group, then each container page. A page with no web address
 * carries [CLOUD_ME] + its `page:` route, so no row is dropped.
 */
object CloudyLnktree {
    const val CLOUD_ME = "cloudme:"
    private const val OTHER = "Other"

    fun derive(decl: JSONObject): List<WebyFolder> {
        val pages = decl.optJSONObject("pages") ?: JSONObject()
        val links = decl.optJSONObject("links") ?: JSONObject()
        val areas = decl.optJSONObject("area_labels") ?: JSONObject()
        val out = LinkedHashMap<String, MutableList<WebyTile>>()

        fun walk(sid: String, path: String, p: JSONObject) {
            val id = p.optString("id")
            val label = p.optString("label").ifBlank { areas.optString(id).ifBlank { id } }
            val subs = p.optJSONArray("pages").objects()
            if (subs.isNotEmpty()) { subs.forEach { walk(sid, "$path › $label", it) }; return }
            val file = pages.optJSONObject("$sid/$id")
            val icon = p.optString("icon").takeIf { it.isNotBlank() }
            val route = "page:$sid/$id"
            fun add(key: String, name: String, url: String) {
                out.getOrPut(path) { ArrayList() }.add(WebyTile(key, name, url.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: (CLOUD_ME + route), null, icon))
            }
            val items = file?.optJSONArray("items").objects()
            if (items.isEmpty()) add("$sid/$id", label, file?.optString("link").orEmpty())
            else items.forEach { i -> add("$sid/$id/${i.optString("link")}", i.optString("label"), links.optString(i.optString("link"))) }
        }

        for (s in decl.optJSONArray("sections").objects()) {
            val sid = s.optString("id")
            val top = s.optJSONArray("pages").objects().associateBy { it.optString("id") }
            val left = LinkedHashSet(top.keys)
            for (g in s.optJSONArray("groups").objects()) {
                for (id in g.optJSONArray("pages").strings()) top[id]?.let { left.remove(id); walk(sid, "${s.optString("label")} › ${g.optString("label")}", it) }
            }
            left.forEach { walk(sid, "${s.optString("label")} › $OTHER", top.getValue(it)) }
        }
        return out.map { (t, l) -> WebyFolder(t, l) }
    }
}

/**
 * WebApps: the page SuperApp > Cloud > WebApps embeds (its SvelteKit data: the same groups, names, icons and links). [rows] = the Cloud
 * Store categories with app-links addresses (what this tab listed before): a member with no published web build is listed as
 * [NOT_PUBLISHED], and every service address it had stays under [SERVICES]. With no page read yet, [rows] is the tab.
 */
object CloudyWebSite {
    const val NOT_PUBLISHED = "Not published"
    const val SERVICES = "Web services"

    /** SvelteKit's `__data.json` flattening (devalue): every value is an index into one table; -1.. are undefined and friends. */
    private fun value(table: JSONArray, i: Int, depth: Int = 0): Any? {
        if (i < 0 || i >= table.length() || depth > 32) return null
        return when (val v = table.get(i)) {
            is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, value(table, v.optInt(k, -1), depth + 1)) } }
            is JSONArray -> JSONArray().also { a -> for (k in 0 until v.length()) a.put(value(table, v.optInt(k, -1), depth + 1)) }
            JSONObject.NULL -> null
            else -> v
        }
    }

    /** The page's groups ({title, tiles:[{id,label,icon,href,grey}]}), empty when the data cannot be read. */
    fun groups(json: String?): List<JSONObject> {
        val nodes = parsed(json)?.optJSONArray("nodes").objects()
        for (n in nodes) {
            val table = n.optJSONArray("data") ?: continue
            val root = runCatching { value(table, 0) as? JSONObject }.getOrNull() ?: continue
            val g = root.optJSONObject("view")?.optJSONObject("body")?.optJSONArray("groups") ?: continue
            return g.objects()
        }
        return emptyList()
    }

    fun folders(siteJson: String?, decl: JSONObject, rows: List<WebyFolder>): List<WebyFolder> {
        val groups = groups(siteJson)
        if (groups.isEmpty()) return rows
        val base = decl.optString("site_data_url")
        val published = HashSet<String>()
        val site = groups.map { g ->
            WebyFolder(g.optString("title"), g.optJSONArray("tiles").objects().map { x ->
                val href = x.optString("href").takeIf { it.isNotBlank() && !x.optBoolean("grey") }
                val url = href?.let { h -> runCatching { URI(base).resolve(h).toString() }.getOrDefault(h) }
                url?.substringAfter("/cloud-web/apps/", "")?.substringBefore('/')?.takeIf { it.isNotBlank() }?.let { published += it }
                WebyTile(x.optString("id"), x.optString("label"), url, null, x.optString("icon").takeIf { it.isNotBlank() })
            })
        }
        val members = decl.optJSONArray("categories").objects().flatMap { it.optJSONArray("members").objects() }
        val missing = members.filter { it.optString("id") !in published && it.optString("link_id") !in published }
            .map { WebyTile(it.optString("id"), it.optString("label"), null, null, it.optString("icon").takeIf { i -> i.isNotBlank() }) }
        val services = rows.map { f -> WebyFolder("$SERVICES › ${f.title}", f.tiles.filter { it.url != null }) }.filter { it.tiles.isNotEmpty() }
        return site + listOfNotNull(missing.takeIf { it.isNotEmpty() }?.let { WebyFolder(NOT_PUBLISHED, it) }) + services
    }
}

/**
 * GH Pages: every published site. [decl] = ui.cloudy.gh_site: base, extra (folders no other source lists), folder_repo, topology_labels
 * and categories (repo -> project and family, baked from the repos registry). Sources, first name wins, one tile per address: the
 * topology's projects, repos-pages.json (overlay folders and own Pages), extra, [listed] (pages.json and the declared repos' Pages, [Cloudy.merge]).
 */
object CloudyGhPages {
    private const val OTHER = "Other"

    fun folders(decl: JSONObject, topologyJson: String?, reposPagesJson: String?, listed: List<CloudyEntry>, catalogueJson: String? = null): List<WebyFolder> {
        val base = decl.optString("base").trimEnd('/')
        val repos = parsed(reposPagesJson)?.optJSONArray("repos").objects()
        fun folderOf(url: String) = if (url.startsWith(base)) url.removePrefix(base).trim('/') else null
        val owner = HashMap<String, String>()
        repos.forEach { r ->
            r.optJSONArray("overlay_pages").objects().forEach { owner[it.optString("folder")] = r.optString("name") }
            r.optString("pages_url").takeIf { it.startsWith("http") }?.let { u -> folderOf(u)?.let { owner[it] = r.optString("name") } }
        }
        val declared = decl.optJSONObject("folder_repo") ?: JSONObject()
        val categories = decl.optJSONObject("categories") ?: JSONObject()
        val labels = decl.optJSONObject("topology_labels") ?: JSONObject()
        val sites = LinkedHashMap<String, Pair<String, WebyTile>>()
        fun add(url: String, name: String, repo: String? = null, topologyCategory: String = "", known: String = "") {
            val key = url.trimEnd('/')
            if (!url.startsWith("http") || key in sites) return
            val folder = folderOf(url)
            val r = folder?.let { declared.optString(it).ifBlank { owner[it].orEmpty() } }.orEmpty().ifBlank { repo.orEmpty() }
            val category = known.ifBlank { categories.optString(r) }.ifBlank { labels.optString(topologyCategory).ifBlank { topologyCategory.ifBlank { OTHER } } }
            sites[key] = category to WebyTile(key, name, url, detail = url.substringAfter("://").trimEnd('/'))
        }
        // #2402 the generated catalogue of the public Pages sites comes first (its title and category win): the copy fetched last, else
        // the one baked into this build. The other sources only add what it does not hold yet.
        (parsed(catalogueJson)?.optJSONArray("sites")?.takeIf { it.length() > 0 } ?: decl.optJSONArray("catalogue")).objects().forEach {
            add(it.optString("url"), it.optString("name"), it.optString("repo"), known = it.optString("category"))
        }
        Cloudy.sitePages(topologyJson, "$base/").forEach { (category, l) -> l.forEach { add(it.url, it.title, topologyCategory = category) } }
        repos.forEach { r ->
            r.optJSONArray("overlay_pages").objects().forEach { add(it.optString("url"), it.optString("folder"), r.optString("name")) }
            add(r.optString("pages_url"), r.optString("name"), r.optString("name"))
        }
        decl.optJSONArray("extra").objects().forEach { e ->
            val f = e.optString("folder")
            add(if (f.isBlank()) "$base/" else "$base/$f/", e.optString("name"))
        }
        listed.forEach { add(it.url, it.title, it.title) }
        return sites.values.groupBy({ it.first }, { it.second }).map { (c, l) -> WebyFolder(c, l.sortedBy { it.label.lowercase() }) }.sortedBy { it.title.lowercase() }
    }
}

/** C3: the fleet's routes (ac_cloud-c3 data/routes.json) as one side's addresses, by service category. */
object CloudyC3 {
    const val PUBLIC = "public"
    const val PRIVATE = "private"

    fun folders(routes: JSONArray?, private_: Boolean, privateScheme: String, publicScheme: String): List<WebyFolder> =
        Cloudy.c3Groups(routes, privateScheme, publicScheme).mapNotNull { g ->
            val tiles = g.containers.mapNotNull { c ->
                val url = (if (private_) c.privateUrl else c.publicUrl) ?: return@mapNotNull null
                WebyTile(c.name, c.name, url, detail = url.substringAfter("://"))
            }
            WebyFolder(g.category, tiles).takeIf { tiles.isNotEmpty() }
        }
}

/** Where a `cloud-browser://cloudy/...` link leads: a Cloudy page id (null = the first tab) and C3's side. */
data class CloudyTarget(val page: String?, val c3Tab: String? = null)

/** `cloud-browser://cloudy/<tab>[/<side>]`. The tab ids and their spellings before #2368 all resolve. */
object CloudyLink {
    private val PAGES = mapOf(
        "lnktree" to "lnktree", "linktree" to "lnktree", "webapps" to "webapps", "gh_pages" to "gh_pages", "gh-pages" to "gh_pages", "ghpages" to "gh_pages",
        "c3" to "c3_urls", "c3_urls" to "c3_urls", "private_urls" to "c3_urls", "public_urls" to "c3_urls", "local" to "local",
    )

    fun parse(link: String?): CloudyTarget? {
        if (link == null || !link.startsWith("cloud-browser://cloudy")) return null
        val parts = link.removePrefix("cloud-browser://cloudy").substringBefore('?').substringBefore('#').split('/').filter { it.isNotBlank() }.map { it.lowercase() }
        val tab = parts.firstOrNull() ?: return CloudyTarget(null)
        val side = when {
            tab == "private_urls" -> CloudyC3.PRIVATE
            tab == "public_urls" -> CloudyC3.PUBLIC
            else -> parts.getOrNull(1)?.takeIf { it == CloudyC3.PRIVATE || it == CloudyC3.PUBLIC }
        }
        return PAGES[tab]?.let { CloudyTarget(it, side) } ?: CloudyTarget(null)
    }
}
