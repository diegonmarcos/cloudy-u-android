package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2219 AGI > Context > Memory: the Agents Memory entries (am-api, #2098), METADATA ONLY (Fable, rule 18). Bodies live in Cloud Me's Memory page.
 *
 * The one rule: what is kept or drawn goes through [sanitize] first. It keeps the declared metadata fields only, so no body or front matter block
 * can reach the cache or the screen, and an entry that is sealed or sensitive (any sensitivity but "normal") is reduced to its title.
 */
object StoresMemory {
    const val ENTRIES = "am:/entries"
    const val SCHEMA = "am:/schema"
    const val SERVICE = "am-api"
    const val CLIENT_HEADER = "X-AM-Client"
    const val CLIENT = "android"
    val PATHS = listOf("/entries", "/schema")

    /** Every metadata field of an entry as am-api serves it (am.mjs buildLookup); nothing else is kept. */
    val FIELDS = listOf(
        "id", "pointer", "scope", "repo", "child", "role", "type", "slug", "name", "description", "status", "sensitivity", "owner_confirmed", "tags", "key", "claim",
        "created", "updated", "review_after", "expires", "author", "session", "source", "ticket", "supersedes", "superseded_by", "tokens", "body_sha256",
    )
    private val TITLE_ONLY = listOf("id", "name", "sensitivity")

    const val OPEN = "Open in Cloud Me"
    const val CLOUD_ME = "com.diegonmarcos.cloudme"
    const val TARGET = "page:declarative/memory"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun obj(s: String?): JsonObject? = s?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun value(e: kotlinx.serialization.json.JsonElement?): String = when (e) {
        null, JsonNull -> ""
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
        is JsonPrimitive -> e.contentOrNull.orEmpty()
        else -> ""
    }

    fun hidden(sensitivity: String) = sensitivity.isNotBlank() && sensitivity != "normal"

    /** The body of GET /entries reduced to what may be kept; null when it is not an entries answer (then nothing is kept). */
    fun sanitize(body: String): String? {
        val list = obj(body)?.get("entries") as? JsonArray ?: return null
        val kept = list.mapNotNull { it as? JsonObject }.map { e ->
            val keys = if (hidden(e.s("sensitivity"))) TITLE_ONLY else FIELDS
            // a value that is not a scalar or a list of scalars is not one of these fields: dropped, never carried
            JsonObject(keys.mapNotNull { k -> e[k]?.takeIf { it is JsonPrimitive || (it is JsonArray && it.all { x -> x is JsonPrimitive }) }?.let { k to it } }.toMap())
        }
        return JsonObject(mapOf("count" to JsonPrimitive(kept.size), "entries" to JsonArray(kept))).toString()
    }

    /** One way to am-api: the mesh leg carries no Authorization, the public leg the fleet bearer (and is left out without one). */
    fun legs(meshUrl: String?, publicUrl: String?, bearer: String): List<Pair<String, String?>> = listOfNotNull(
        meshUrl?.takeIf { it.isNotBlank() }?.let { it.trimEnd('/') to null },
        publicUrl?.takeIf { it.isNotBlank() && bearer.isNotBlank() }?.let { it.trimEnd('/') to bearer },
    )

    private fun epoch(iso: String): Long = if (iso.isBlank()) 0L else runCatching { kotlin.time.Instant.parse(iso).epochSeconds }.getOrDefault(0L)

    fun board(reads: Map<String, StoresBoard.Read>, now: Long): StoresBoard.Board {
        val schema = obj(reads[SCHEMA]?.body)
        fun names(k: String) = (schema?.get(k) as? JsonObject)?.keys?.toList().orEmpty()
        fun declared(k: String, id: String, field: String) = (((schema?.get(k) as? JsonObject)?.get(id) as? JsonObject)?.get(field) as? JsonPrimitive)?.contentOrNull.orEmpty()
        val entries = (obj(reads[ENTRIES]?.body)?.get("entries") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val rows = entries.map { e ->
            val sealed = hidden(e.s("sensitivity"))
            val scope = e.s("scope")
            val scopeWord = listOf(scope, declared("scopes", scope, "label")).filter { it.isNotBlank() }.joinToString(" ")
            val at = epoch(e.s("updated"))
            val meta = mutableMapOf("pkg" to CLOUD_ME, "target" to TARGET, "search" to FIELDS.joinToString(" ") { value(e[it]) })
            if (!sealed) meta["chip"] = e.s("type")
            StoresBoard.Row(
                "mem:${e.s("id")}",
                if (sealed) "Sealed or sensitive" else listOf(scopeWord, e.s("repo")).filter { it.isNotBlank() }.joinToString("  \u00B7  "),
                if (sealed) "info" else e.s("status").ifBlank { "info" },
                when (e.s("status")) { "active" -> StoresBoard.Tone.OK; "stale", "disputed", "proposed" -> StoresBoard.Tone.WARN; else -> StoresBoard.Tone.NONE },
                e.s("name").ifBlank { e.s("id") },
                if (sealed) "title only" else listOf(e.s("type"), e.s("status"), e.s("description")).filter { it.isNotBlank() }.joinToString("  \u00B7  "),
                atS = if (sealed) 0L else at,
                facts = if (sealed) emptyList() else FIELDS.map { k ->
                    val v = value(e[k])
                    val doc = when (k) { "scope" -> scopeWord; "type" -> listOf(v, declared("types", v, "doc")).filter { it.isNotBlank() }.joinToString(": "); else -> v }
                    StoresBoard.Fact(k, doc.ifBlank { "-" })
                },
                action = OPEN, meta = meta,
            )
        }.sortedWith(compareBy<StoresBoard.Row> { it.group }.thenByDescending { it.atS }.thenBy { it.title })
        val statuses = names("statuses").ifEmpty { rows.map { it.state }.distinct().filter { it != "info" } }
        val types = names("types").ifEmpty { rows.mapNotNull { it.meta["chip"] }.distinct() }
        return StoresBoard.Board(
            "memory", "${rows.size} memory entries", statuses.map { it to it.replaceFirstChar { c -> c.uppercase() } }, rows,
            StoresBoard.stamp(listOf("am-api entries" to ENTRIES, "am-api schema" to SCHEMA), reads),
            note = "Metadata only: bodies are read in Cloud Me.", chips = types.map { it to it }, searchable = true,
        )
    }
}
