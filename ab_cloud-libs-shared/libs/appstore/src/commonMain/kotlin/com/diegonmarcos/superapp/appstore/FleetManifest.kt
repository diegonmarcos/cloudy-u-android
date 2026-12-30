package com.diegonmarcos.superapp.appstore

import kotlinx.serialization.json.JsonObject

/**
 * #2490 THE fleet manifest (data/constellation-fleet.json) as the Store reads it on every platform: the apps, the declared groups, the
 * shelves and the reference rows. The phone's install engine keeps its own reader (libs:updater Fleet.parse, over the baked copy);
 * FleetManifestParityTest holds the two to the same answer on the committed file, field by field.
 */
data class FleetManifest(
    val apps: List<App>,
    val groups: List<Group>,
    val libShelves: List<Shelf>,
    val appShelves: List<Shelf>,
    val references: List<Reference>,
) {
    data class Engine(val binding: String, val fleet: String, val action: String, val minContract: Long)

    data class App(
        val id: String, val label: String, val displayName: String, val pkg: String, val altId: String?,
        val registry: String, val namespace: String, val image: String, val tag: String,
        val asset: String, val assets: Map<String, String>, val webAssets: Map<String, String>,
        val releaseUrl: String, val repoUrl: String, val ghcrPage: String,
        val blocked: Boolean, val kind: String, val versionName: String?, val versionCode: Long,
        val libs: List<String>, val engines: List<Engine>, val group: String,
    ) {
        /** The fleet ids of the engines that must be installed beside this app. */
        val engineLibs: List<String> get() = engines.map { it.fleet }.filter { it.isNotEmpty() }.distinct()
    }

    /** [movedTo] names the app that owns the group's members now; the Store lists none of them. */
    data class Group(val id: String, val label: String, val blurb: String, val members: List<String>, val buildTimeLibs: String, val movedTo: String)

    /** A category of the Libs or Apps tables; declaration order is the order drawn. */
    data class Shelf(val id: String, val label: String, val members: List<String>)

    /** A third-party row with nothing of ours to install. */
    data class Reference(val id: String, val label: String, val group: String, val description: String, val installable: Boolean, val version: String)

    /** The apps the Store handles: without the members of a group that moved to another app. */
    val storeApps: List<App>
        get() {
            val moved = groups.filter { it.movedTo.isNotEmpty() }.flatMapTo(HashSet()) { it.members }
            return apps.filter { it.id !in moved }
        }

    /** The groups the Store draws as tabs. */
    val storeGroups: List<Group> get() = groups.filter { it.movedTo.isEmpty() }

    fun app(id: String): App? = apps.firstOrNull { it.id == id }

    companion object {
        val EMPTY = FleetManifest(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        /** Null when [text] is not the manifest: an unreadable file is never an empty fleet. */
        fun parse(text: String): FleetManifest? {
            val root = jsonDocument(text) ?: return null
            val apps = root.objects("apps").mapNotNull { app(it) }
            if (apps.isEmpty()) return null
            fun shelves(key: String) = root.objects(key).map { Shelf(it.str("id"), it.str("label").ifEmpty { it.str("id") }, it.strings("members")) }
            return FleetManifest(
                apps,
                root.objects("groups").map {
                    Group(it.str("id"), it.str("label").ifEmpty { it.str("id") }, it.str("blurb"), it.strings("members"), it.str("build_time_libs"), it.str("moved_to"))
                },
                shelves("lib_categories"),
                shelves("app_categories"),
                root.objects("catalogue").map {
                    Reference(it.str("id"), it.str("label").ifEmpty { it.str("id") }, it.str("group"), it.str("description"), it.flag("installable"), it.str("version"))
                },
            )
        }

        private fun names(o: JsonObject?): Map<String, String> =
            o?.keys?.associateWith { o.str(it) }?.filterValues { it.isNotEmpty() }.orEmpty()

        private fun app(o: JsonObject): App? {
            val id = o.str("id")
            val pkg = o.str("package")
            if (id.isEmpty() || pkg.isEmpty()) return null
            val assets = o.obj("assets")
            return App(
                id = id,
                label = o.str("label").ifEmpty { id },
                displayName = o.str("display_name").ifEmpty { o.str("label").ifEmpty { id } },
                pkg = pkg,
                altId = o.str("alt_id").ifEmpty { null },
                registry = o.str("registry"),
                namespace = o.str("namespace"),
                image = o.str("image"),
                tag = o.str("tag").ifEmpty { "latest" },
                asset = o.str("asset"),
                // per-ABI names are text; the web builds ({kind: name}) are listed beside them
                assets = names(assets).filterKeys { it !in WEB_KINDS },
                webAssets = names(assets).filterKeys { it in WEB_KINDS },
                releaseUrl = o.str("release_url"),
                repoUrl = o.str("repo_url"),
                ghcrPage = o.str("ghcr_page"),
                blocked = o.flag("blocked"),
                kind = o.str("kind").ifEmpty { "app" },
                versionName = o.str("version_name").ifEmpty { null },
                versionCode = o.num("version_code"),
                libs = o.strings("libs"),
                engines = o.objects("engines").map { Engine(it.str("binding"), it.str("fleet"), it.str("action"), it.num("min_contract")) },
                group = o.str("group"),
            )
        }

        private val WEB_KINDS = setOf("wasm", "html_js", "deb")
    }
}
