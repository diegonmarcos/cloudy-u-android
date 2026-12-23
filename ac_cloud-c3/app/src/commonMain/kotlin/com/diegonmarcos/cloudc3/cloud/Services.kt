package com.diegonmarcos.cloudc3.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #648 the declared service estate, MOVED from the SuperApp's Sections.kt rather than
 * reauthored. Same two models, same field names, same `optString` defaults, same
 * sort-by-name, same cache — because this is a spin-off and the pages it feeds are the
 * ones that were already designed and working.
 *
 * Only the SOURCE of the two blobs changed owner: app/build.gradle bakes
 * data/services_public.json and data/services_private.json into this app's BuildConfig,
 * the way the SuperApp's own gradle baked them there. data/regen.sh in the SuperApp still
 * derives both files from cloud-data's consolidated export; this app carries the snapshot
 * it renders, as a copy rather than a symlink, so a stale copy is visible in a diff instead
 * of silently following someone else's regeneration.
 */
object Services {

    /** One container reachable from outside, through the caddy proxy. */
    data class PublicService(
        val name: String,
        val service: String,
        val vm: String,
        val publicUrl: String,
        val auth: String,
        val privateDns: String,
        val category: String,
    )

    /** One container with no public proxy: databases, queues, internal MCPs, side-cars. */
    data class PrivateService(
        val name: String,
        val service: String,
        val vm: String,
        val privateDns: String,
        val protocol: String,
        val category: String,
        val dbEngine: String,
    )

    private var cachedPub: List<PublicService>? = null
    private var cachedPriv: List<PrivateService>? = null

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.str(k: String, fallback: String = ""): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: fallback

    /** An EMPTY blob would render an empty table that looks exactly like a working one (the #276 shape): a blank or unreadable document yields no rows and the page's own count line then states zero. */
    private fun rows(doc: C3Doc): List<JsonObject> =
        runCatching { (json.parseToJsonElement(C3Data.document(doc)) as JsonArray).map { it as JsonObject } }.getOrDefault(emptyList())

    /** data/services_public.json: containers with a caddy proxy.domain. */
    fun publicServices(): List<PublicService> {
        cachedPub?.let { return it }
        cachedPub = rows(C3Doc.SERVICES_PUBLIC).map { o ->
            PublicService(o.str("name"), o.str("service"), o.str("vm"), o.str("public_url"), o.str("auth"), o.str("private_dns"), o.str("category"))
        }.sortedBy { it.name }
        return cachedPub!!
    }

    /** data/services_private.json: no public proxy. */
    fun privateServices(): List<PrivateService> {
        cachedPriv?.let { return it }
        cachedPriv = rows(C3Doc.SERVICES_PRIVATE).map { o ->
            PrivateService(o.str("name"), o.str("service"), o.str("vm"), o.str("private_dns"), o.str("protocol", "tcp"), o.str("category"), o.str("db_engine"))
        }.sortedBy { it.name }
        return cachedPriv!!
    }
}
