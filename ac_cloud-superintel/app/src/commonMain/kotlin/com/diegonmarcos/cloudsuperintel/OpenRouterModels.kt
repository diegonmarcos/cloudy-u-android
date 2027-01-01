package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.ai.AiModelEntry
import com.diegonmarcos.superapp.chat.json.*
import kotlin.time.Instant

/**
 * #1854 One model with the FULL metadata OpenRouter's GET /api/v1/models carries: id, name, context length, the four prices
 * (prompt, completion, request, image; the raw strings, USD per token for the first two, per request / per image for the others),
 * architecture (modality, tokenizer), top provider (max completion tokens, moderation), supported parameters, created (epoch
 * seconds) and the description. A field the list does not carry is null / empty, never invented.
 */
data class OrModel(
    val id: String, val name: String, val contextLength: Long,
    val pricePrompt: String?, val priceCompletion: String?, val priceRequest: String?, val priceImage: String?,
    val modality: String, val tokenizer: String,
    val maxCompletionTokens: Long?, val isModerated: Boolean?,
    val supportedParameters: List<String>, val created: Long, val description: String,
    /** #2524 the LLM tables' columns: the pinned slug, the weights, the cache-read price and the two modality sides. */
    val canonicalSlug: String = "", val openWeight: Boolean? = null, val priceCacheRead: String? = null,
    val modalitiesIn: List<String> = emptyList(), val modalitiesOut: List<String> = emptyList(),
    /** #2524 Artificial Analysis indices, as OpenRouter's list carries them (`benchmarks.artificial_analysis`). */
    val intelligence: Double? = null, val coding: Double? = null,
)

/** One row of a Core's table: the model, and whether OpenRouter's live list carried it (false = only the baked snapshot's fields). */
data class OrRow(val model: OrModel, val live: Boolean)

/** A parsed list and the time it was read. */
data class OrSnapshot(val models: List<OrModel>, val at: Long)

/**
 * The pure side of the OpenRouter metadata table: the parser, the words a cell says, the join with a Core's baked entries.
 * No Android, no network: [OpenRouterStore] holds the disk cache and the refresh rule.
 */
object OpenRouterModels {
    const val URL = "https://openrouter.ai/api/v1/models"

    /** #2217 A5 (catalogue readers) the C3 ML Routing gateway's copy of the same list (GET /v1/models, cached there, no key). */
    const val GATEWAY_PATH = "/v1/models"

    /** The id prefix of the gateway's own self-hosted experts in its list (embeddings and classifiers): not OpenRouter models. */
    const val GATEWAY_LOCAL_PREFIX = "local/"

    /** Where the list is read, in order: the gateway on the mesh when [gatewayBase] is declared, then openrouter.ai. */
    fun sources(gatewayBase: String): List<String> =
        listOfNotNull(gatewayBase.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { it + GATEWAY_PATH }, URL)

    /** The list is refreshed when the cache is older than this (once a day). */
    const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    /** OpenRouter's `data` array as models; an entry with no id is skipped, a missing field stays empty. */
    fun parse(json: String): List<OrModel> {
        val data = runCatching { JSONObject(json).optJSONArray("data") }.getOrNull() ?: return emptyList()
        return (0 until data.length()).mapNotNull { data.optJSONObject(it) }.mapNotNull { m ->
            val id = m.optString("id").takeIf { it.isNotBlank() && !it.startsWith(GATEWAY_LOCAL_PREFIX) } ?: return@mapNotNull null
            val a = m.optJSONObject("architecture")
            val p = m.optJSONObject("pricing")
            val tp = m.optJSONObject("top_provider")
            val aa = m.optJSONObject("benchmarks")?.optJSONObject("artificial_analysis")
            fun price(k: String): String? = p?.takeIf { it.has(k) && !it.isNull(k) }?.optString(k)?.takeIf { it.isNotBlank() }
            OrModel(
                id = id,
                name = m.optString("name", id).ifBlank { id },
                contextLength = m.optLong("context_length"),
                pricePrompt = price("prompt"), priceCompletion = price("completion"), priceRequest = price("request"), priceImage = price("image"),
                modality = a?.optString("modality").orEmpty(), tokenizer = a?.optString("tokenizer").orEmpty(),
                maxCompletionTokens = tp?.takeIf { it.has("max_completion_tokens") && !it.isNull("max_completion_tokens") }?.optLong("max_completion_tokens"),
                isModerated = tp?.takeIf { it.has("is_moderated") && !it.isNull("is_moderated") }?.optBoolean("is_moderated"),
                supportedParameters = m.optJSONArray("supported_parameters")?.strings().orEmpty(),
                created = m.optLong("created"),
                description = m.optString("description"),
                canonicalSlug = m.optString("canonical_slug"),
                openWeight = m.takeIf { it.has("is_open_weight") && !it.isNull("is_open_weight") }?.optBoolean("is_open_weight"),
                priceCacheRead = price("input_cache_read"),
                modalitiesIn = a?.optJSONArray("input_modalities")?.strings().orEmpty(), modalitiesOut = a?.optJSONArray("output_modalities")?.strings().orEmpty(),
                intelligence = aa?.num("intelligence_index"), coding = aa?.num("coding_index"),
            )
        }
    }

    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

    /** "$3" per 1M tokens from a per-token price string ("0.000003"); "free" for 0, "var" for a router's negative price, "-" for none. */
    fun perMillion(perToken: String?): String {
        val (sign, value) = decimal(perToken, 6) ?: return "-"
        if (sign < 0) return "var"
        if (sign == 0) return "free"
        return "$" + value
    }

    /** "$0.01" for a flat per-request or per-image price; "free" for 0, "var" for negative, "-" for none. */
    fun flat(price: String?): String {
        val (sign, value) = decimal(price, 0) ?: return "-"
        if (sign < 0) return "var"
        if (sign == 0) return "-"
        return "$" + value
    }

    private val NUMBER = Regex("""([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d{1,3}))?""")

    /** [raw] times ten to the [shift], exactly: its sign (-1, 0, 1) and its plain digits without trailing zeros; null = not a number. */
    private fun decimal(raw: String?, shift: Int): Pair<Int, String>? {
        val m = NUMBER.matchEntire(raw?.trim().orEmpty()) ?: return null
        val (minus, whole, fraction, exponent) = m.destructured
        val digits = whole + fraction
        if (digits.isEmpty()) return null
        if (digits.all { it == '0' }) return 0 to "0"
        val point = whole.length + shift + (exponent.toIntOrNull() ?: 0)
        val padded = "0".repeat(maxOf(0, -point)) + digits + "0".repeat(maxOf(0, point - digits.length))
        val at = maxOf(0, point)
        val left = padded.take(at).trimStart('0').ifEmpty { "0" }
        val right = padded.drop(at).trimEnd('0')
        return (if (minus == "-") -1 else 1) to if (right.isEmpty()) left else "$left.$right"
    }

    /** "128K" / "1M" / "-" (the catalogue's words). */
    fun tokens(n: Long?): String = when {
        n == null || n <= 0 -> "-"
        n >= 1_000_000 -> oneDecimal(n / 1_000_000.0).removeSuffix(".0") + "M"
        n >= 1000 -> (n / 1000).toString() + "K"
        else -> n.toString()
    }

    /** "2025-03-14" (UTC) from epoch seconds; "-" for none. */
    fun date(createdSec: Long): String = if (createdSec <= 0) "-" else Instant.fromEpochSeconds(createdSec).toString().take(10)

    /** "yes" / "no" / "-". */
    fun yesNo(b: Boolean?): String = when (b) { true -> "yes"; false -> "no"; null -> "-" }

    /**
     * A Core's table: one row per baked [entries] item, in the Core's order, carrying OpenRouter's live metadata when the live list has the id.
     * An entry the live list lacks keeps the baked fields (id, name, context, modalities) and is marked not live: no field is invented.
     */
    fun join(entries: List<AiModelEntry>, live: List<OrModel>): List<OrRow> {
        val byId = live.associateBy { it.id }
        return entries.map { e ->
            byId[e.id]?.let { OrRow(it, true) } ?: OrRow(
                OrModel(e.id, e.name, e.context, null, null, null, null, e.modality, "", null, null, emptyList(), 0, e.note), false,
            )
        }
    }

    /** The column heads of the table, in order (the UI draws exactly these; the parity test reads them). */
    val COLUMNS = listOf(
        "id", "name", "context_length", "prompt", "completion", "request", "image", "modality", "tokenizer",
        "max_completion_tokens", "is_moderated", "supported_parameters", "created", "description",
    )

    /** The cell of [col] for [m], as the table says it; the one place a field is worded. */
    fun cell(m: OrModel, col: String): String = when (col) {
        "id" -> m.id
        "name" -> m.name
        "context_length" -> tokens(m.contextLength)
        "prompt" -> perMillion(m.pricePrompt)
        "completion" -> perMillion(m.priceCompletion)
        "request" -> flat(m.priceRequest)
        "image" -> flat(m.priceImage)
        "modality" -> m.modality.ifBlank { "-" }
        "tokenizer" -> m.tokenizer.ifBlank { "-" }
        "max_completion_tokens" -> tokens(m.maxCompletionTokens)
        "is_moderated" -> yesNo(m.isModerated)
        "supported_parameters" -> m.supportedParameters.joinToString(", ").ifBlank { "-" }
        "created" -> date(m.created)
        "description" -> m.description.ifBlank { "-" }
        else -> "-"
    }
}
