package com.diegonmarcos.superapp.appstore

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2490 the documents the Store's shared pages read, at run time: nothing of the fleet is baked into them. */
enum class StoreDoc(val id: String) {
    FLEET("fleet"), LIB_CONSUMERS("lib-consumers"), CATALOGUE("catalogue"), IPC("ipc"), IDENTITY("identity"),
    DECLARED_APPS("declared-apps"), RELEASE("release"), RUNS("runs"), COMMITS("commits"), WEB_APPS("web-apps"),
}

/** The platform's way to a document: its text, or null with the reason it could not be read. */
interface StoreDocuments {
    suspend fun read(doc: StoreDoc): StoreRead
}

data class StoreRead(val text: String?, val why: String = "")

/** One published file of the fleet's rolling release. */
data class ReleaseAsset(val name: String, val url: String, val size: Long, val updated: String)

/** The rows of a public GitHub answer and of the declarations the Store's pages list. */
object StoreFacts {
    data class Fact(val title: String, val subtitle: String, val url: String = "", val fields: List<Pair<String, String>> = emptyList())

    private fun root(text: String): JsonObject? = jsonDocument(text)

    /** The declared web builds (ac_cloud-c3/data/webapps_declared.json): each app folder's published address. */
    fun webUrls(text: String): Map<String, String> = root(text)?.objects("wasm").orEmpty().mapNotNull { r ->
        val url = r.strings("urls").firstOrNull() ?: return@mapNotNull null
        r.str("path").takeIf { it.isNotEmpty() }?.let { it to "https://" + url.substringAfter("://") }
    }.toMap()

    /** The declared web address of [app]: the row of the folder its source link names. */
    fun webUrlOf(app: FleetManifest.App, urls: Map<String, String>): String = urls[app.repoUrl.substringAfter("/tree/main/", "")].orEmpty()

    fun releaseAssets(text: String): List<ReleaseAsset> = root(text)?.objects("assets").orEmpty().map {
        ReleaseAsset(it.str("name"), it.str("browser_download_url"), it.num("size"), it.str("updated_at").take(10))
    }

    /** The files of [app] in the release: every ABI and web build it declares, each with its sidecars. */
    fun assetsOf(app: FleetManifest.App, all: List<ReleaseAsset>): List<ReleaseAsset> {
        val names = (app.assets.values + app.webAssets.values + app.asset).filter { it.isNotEmpty() }.toSet()
        return all.filter { a -> a.name in names || names.any { a.name.startsWith("$it.") } }.sortedBy { it.name }
    }

    /** Every field of one manifest row, in the order the detail page draws them; an empty one is left out. */
    fun detail(app: FleetManifest.App): List<Pair<String, String>> = listOf(
        "Id" to app.id,
        "Name" to app.displayName,
        "Label" to app.label,
        "Package" to app.pkg,
        "Also installed as" to app.altId.orEmpty(),
        "Kind" to app.kind,
        "Group" to app.group,
        "Version" to app.versionName.orEmpty(),
        "Version code" to if (app.versionCode > 0) app.versionCode.toString() else "",
        "Image" to listOf(app.registry, app.namespace, app.image).filter { it.isNotEmpty() }.joinToString("/") + ":" + app.tag,
        "Asset" to app.asset,
        "Per ABI" to app.assets.entries.joinToString("\n") { "${it.key}: ${it.value}" },
        "Web builds" to app.webAssets.entries.joinToString("\n") { "${it.key}: ${it.value}" },
        "Release" to app.releaseUrl,
        "Source" to app.repoUrl,
        "Packages page" to app.ghcrPage,
        "Blocked" to if (app.blocked) "not published" else "",
        "Engines" to app.engines.joinToString("\n") { "${it.binding} -> ${it.fleet} (${it.action}, contract ${it.minContract})" },
        "Libs compiled in" to app.libs.joinToString(", "),
    ).filter { it.second.isNotEmpty() }

    /** The apps the SuperApp declares beside the fleet (build.json::ui.external_apps). */
    fun declaredApps(text: String): List<Fact> = root(text)?.obj("ui")?.objects("external_apps").orEmpty().map {
        val apk = it.str("install_apk_url")
        Fact(it.str("id"), it.str("hub_package"), apk, listOf("Folder" to it.str("folder"), "Package" to it.str("install_package"), "APK" to apk))
    }

    fun runs(text: String): List<Fact> = root(text)?.objects("workflow_runs").orEmpty().map {
        val state = it.str("conclusion").ifEmpty { it.str("status") }
        Fact(it.str("name"), "$state · ${it.str("head_sha").take(8)} · ${it.str("created_at")}", it.str("html_url"))
    }

    fun commits(text: String): List<Fact> {
        val list = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonArray }.getOrNull()
        return list.orEmpty().filterIsInstance<JsonObject>().map {
            val c = it.obj("commit")
            Fact(c?.str("message").orEmpty().substringBefore('\n'), "${it.str("sha").take(8)} · ${c?.obj("author")?.str("date").orEmpty()}", it.str("html_url"))
        }
    }

    /** The fleet's IPC registry: each member app, its package and what it offers. */
    fun members(text: String): List<Fact> = root(text)?.objects("members").orEmpty().map { m ->
        val offers = m.objects("endpoints")
        Fact(
            m.str("label").ifEmpty { m.str("id") }, "${m.str("pkg")} · ${offers.size} endpoints", "",
            listOf("Id" to m.str("id"), "Kind" to m.str("kind"), "Directory" to m.str("dir"), "Libs" to m.strings("libs").joinToString(", ")),
        )
    }

    /** The endpoints of the registry whose kind is one of [kinds], with their owner. */
    fun endpoints(text: String, kinds: Set<String>): List<Fact> = root(text)?.objects("members").orEmpty().flatMap { m ->
        m.objects("endpoints").filter { it.str("kind") in kinds }.map { e -> fact(e, m.str("label").ifEmpty { m.str("id") }) }
    }

    /** The endpoint kinds the registry holds. */
    fun kinds(text: String): List<String> = root(text)?.objects("members").orEmpty().flatMap { m -> m.objects("endpoints").map { it.str("kind") } }.distinct().sorted()

    /** The registry's door: the permission, the provider and the gateway, then each shared lib's endpoints. */
    fun door(text: String): List<Fact> {
        val r = root(text) ?: return emptyList()
        val head = listOf("permission", "door", "gateway").mapNotNull { key ->
            r.obj(key)?.let { o -> Fact(key, o.values.joinToString(" · ") { it.text() }, "", o.keys.map { k -> k to o.str(k) }) }
        }
        val shared = r.obj("shared")?.let { s -> s.keys.map { lib -> Fact(lib, "${s.arr(lib).size} shared endpoints", "", s.objects(lib).map { it.str("name") to it.str("method") }) } }
        return head + shared.orEmpty()
    }

    fun identities(text: String): List<Fact> = root(text)?.objects("groups").orEmpty().map { g ->
        val members = g.strings("members")
        Fact(
            g.str("label").ifEmpty { g.str("id") }, "${members.size} apps", "",
            listOf("Shared user id" to shown(g["shared_user_id"]), "Members" to members.joinToString(", "), "Migration" to shown(g["migration"])),
        )
    }

    private fun shown(e: JsonElement?): String = when (e) {
        is JsonObject -> e.entries.filter { !it.key.startsWith("_") }.joinToString(", ") { "${it.key} ${it.value.text()}" }
        is JsonPrimitive -> e.text()
        else -> e.text()
    }

    private fun fact(e: JsonObject, owner: String) = Fact(
        e.str("name").ifEmpty { e.str("id") }, "$owner · ${e.str("kind")}", "",
        e.keys.filter { it != "name" }.map { it to e.str(it) },
    )
}
