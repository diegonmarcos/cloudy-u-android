package com.diegonmarcos.cloudbrowser.sites

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One site tile. [url] null = the declaration knows no web address for it: the tile is drawn greyed and does nothing. */
data class WebyTile(val id: String, val label: String, val url: String?, val pkg: String? = null, val icon: String? = null, val detail: String? = null)

/** A launcher folder: tiles, then sub-folders. */
data class WebyFolder(val title: String, val tiles: List<WebyTile>, val folders: List<WebyFolder> = emptyList())

internal fun JsonElement?.text(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
internal fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
internal fun JsonElement?.obj(): JsonObject = (this as? JsonObject) ?: JsonObject(emptyMap())
internal fun JsonElement?.objects(): List<JsonObject> = list().filterIsInstance<JsonObject>()

/**
 * #1493 Weby, pure (JVM-tested in WebyTest). The seed is DERIVED from the Cloud SuperApp phone-apps declaration
 * (build.json ui.sections[phone].phone_app_groups: groups, their packages and their folders) joined, by package, with the
 * web address each app has in data/phone-webapps.json (#1466). Group = folder, a group's folder = a sub-folder, in the
 * declared order; nothing is typed here.
 */
object WebySeed {
    /** [decl] = {groups: phone_app_groups, webapps: phone-webapps.json's groups}. */
    fun derive(decl: JsonObject): List<WebyFolder> {
        val web = HashMap<String, Pair<String, String?>>()
        for (g in decl["webapps"].objects()) for (a in g["apps"].objects()) {
            val pkg = a["pkg"].text()
            if (pkg !in web) web[pkg] = a["label"].text() to a["url"].text().takeIf { it.isNotBlank() && it != "null" }
        }
        fun tiles(arr: JsonElement?): List<WebyTile> = arr.list().mapNotNull { p ->
            val pkg = if (p is JsonObject) p["pkg"].text() else p.text()
            if (pkg.isBlank()) return@mapNotNull null
            val label = (p as? JsonObject)?.get("label").text().takeIf { it.isNotBlank() } ?: web[pkg]?.first ?: pkg
            WebyTile(pkg, label, web[pkg]?.second, pkg)
        }
        return decl["groups"].objects().map { g ->
            WebyFolder(g["title"].text(), tiles(g["packages"]), g["folders"].objects().map { WebyFolder(it["label"].text(), tiles(it["packages"])) })
        }
    }
}
