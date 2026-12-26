package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import com.diegonmarcos.cloudc3.cloud.Services
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2012 What the pages of the Network and Services tabs and the in-page sections of the merged Ops Network pages show, as pure
 * functions of data/ops_maps.json `nav_views` (the JVM suite runs the exact code the phone runs). Nothing here names a service:
 * every list is the declaration's.
 */
object NavViews {

    /** One in-page section: [kind] `net` is a NetViewerFragment page id, `vpn` a VpnFragment view. */
    data class Tab(val id: String, val label: String, val kind: String, val icon: String)

    private fun spec(opsMaps: JsonObject, id: String): JsonObject? = (opsMaps["nav_views"] as? JsonObject)?.get(id) as? JsonObject
    private fun strings(o: JsonObject?, k: String): List<String> = (o?.get(k) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** The in-page sections declared for page [id] (empty = the page has none). */
    fun tabs(opsMaps: JsonObject, id: String): List<Tab> = (spec(opsMaps, id)?.get("tabs") as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        Tab(s("id"), s("label").ifBlank { s("id") }, s("kind"), s("icon").ifBlank { "ic_wg" })
    }

    /** The Infra page id a page shows (nav_views.<id>.infra_page), or blank. */
    fun infraPage(opsMaps: JsonObject, id: String): String = (spec(opsMaps, id)?.get("infra_page") as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** The `page:<section>/<page>` target of a link page, or blank. */
    fun link(opsMaps: JsonObject, id: String): String = (spec(opsMaps, id)?.get("link") as? JsonPrimitive)?.contentOrNull.orEmpty()

    /**
     * The container names page [id] shows: public services by auth tier ([pub] = name to auth), explicit names, a name prefix over
     * [all] (every container name), or `public_rest_of` = the public services no listed page claims. Empty = the page declares no rows.
     */
    fun names(opsMaps: JsonObject, id: String, pub: List<Pair<String, String>>, all: List<String>): Set<String> {
        val o = spec(opsMaps, id) ?: return emptySet()
        val out = linkedSetOf<String>()
        val auth = strings(o, "auth")
        if (auth.isNotEmpty()) pub.filter { it.second in auth }.forEach { out += it.first }
        out += strings(o, "names")
        strings(o, "name_prefix").forEach { p -> all.filter { it.startsWith(p) }.forEach { out += it } }
        val rest = strings(o, "public_rest_of")
        if (rest.isNotEmpty()) {
            val claimed = rest.flatMap { names(opsMaps, it, pub, all) }.toSet()
            pub.map { it.first }.filter { it !in claimed }.forEach { out += it }
        }
        return out
    }
}
