package app.sterna.ui.rss

import app.sterna.core.data.rss.AlertRssChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The fleet's channel registry behind the default Alert (RSS) Account (#1624): its addresses and how its answer reads. */
internal object AlertRssRegistry {
    private const val BASE = "https://rss.diegonmarcos.com"
    const val CHANNELS_URL = "$BASE/feed/channels.json"
    private const val CHANNEL_TEMPLATE = "$BASE/feed/c/{topic}.atom"
    /** The fan-out of every channel — the honest fallback when the registry cannot be listed. */
    const val ALL_FEED = "$BASE/feed/c/all.atom"

    /** One feed per channel of the registry [body]; the "all" fan-out when it is absent or lists nothing. */
    fun channels(body: String?): List<AlertRssChannel> =
        runCatching { topicsFrom(body.orEmpty()) }.getOrDefault(emptyList())
            .map { AlertRssChannel(it, CHANNEL_TEMPLATE.replace("{topic}", it)) }
            .ifEmpty { listOf(AlertRssChannel("Everything", ALL_FEED)) }

    /** Pull channel topics out of the registry body, defensively: the gateway may answer a bare
     *  array of topic strings, or an object keyed "topics"/"channels" over strings or objects that
     *  carry the topic under "topic"/"id"/"name". Anything else yields nothing (and the fallback). */
    private fun topicsFrom(body: String): List<String> {
        val arr = when (val root = Json.parseToJsonElement(body.trim())) {
            is JsonArray -> root
            is JsonObject -> root["topics"] as? JsonArray ?: root["channels"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return arr.map { item ->
            when (item) {
                is JsonObject -> text(item["topic"]).ifBlank { text(item["id"]) }.ifBlank { text(item["name"]) }
                is JsonPrimitive -> if (item.isString) item.content else ""
                else -> ""
            }.trim()
        }.filter { it.isNotEmpty() }.distinct()
    }

    private fun text(value: JsonElement?): String = (value as? JsonPrimitive)?.content.orEmpty()
}
