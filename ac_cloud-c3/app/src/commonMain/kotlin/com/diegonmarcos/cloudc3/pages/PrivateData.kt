package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The owner's PRIVATE data (the email identities on Infra > Domains > Public), loaded at run time and never in this
 * public repo. WHERE it lives is a declaration (build.json ui.private_sources: owner, repo, ref, path); the content is
 * the owner's private repo (the same store Cloud Me / Cloud Account read, #1438/#1445) fetched with the owner's GitHub
 * token, which is kept in an encrypted store on this phone. When no token or no network answers, a side-loaded copy
 * (external files dir, private/<id>.json) or the last good copy cached in app storage is used, and the page says which.
 * Tests and emulator fixtures hand in FAKE content only.
 */
object PrivateData {

    data class Source(val id: String, val owner: String, val repo: String, val ref: String, val path: String)

    data class Identity(val address: String, val label: String, val provider: String)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** ui.private_sources: { "<id>": { owner, repo, ref, path } }. An entry without repo or path is dropped. */
    fun parseSources(text: String): Map<String, Source> {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyMap()
        return o.mapNotNull { (id, v) ->
            val e = v as? JsonObject ?: return@mapNotNull null
            if (e.s("repo").isBlank() || e.s("path").isBlank()) return@mapNotNull null
            id to Source(id, e.s("owner"), e.s("repo"), e.s("ref").ifBlank { "main" }, e.s("path"))
        }.toMap()
    }

    /** The private file's `emails[]`: { address, label?, provider? }. Entries with no address are dropped. */
    fun parseIdentities(text: String): List<Identity> {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        return (o["emails"] as? JsonArray).orEmpty().mapNotNull { e ->
            val x = e as? JsonObject ?: return@mapNotNull null
            x.s("address").takeIf { it.isNotBlank() }?.let { Identity(it, x.s("label"), x.s("provider")) }
        }
    }

    /** Where a copy came from, for the page's one-line note. */
    enum class From(val text: String) { REPO("owner's private repo"), SIDELOADED("side-loaded copy"), CACHE("cached copy") }

    class Loaded(val identities: List<Identity>, val from: From)
}

/** What the Public page observes: the identities, where they came from, or why they are absent (refreshed by PrivateIdentitiesState.refresh in PrivateDataLoad.kt on Android). */
class PrivateIdentitiesState {
    var items by mutableStateOf<List<PrivateData.Identity>>(emptyList())
    var note by mutableStateOf<String?>(null)
    var needsToken by mutableStateOf(false)
}
