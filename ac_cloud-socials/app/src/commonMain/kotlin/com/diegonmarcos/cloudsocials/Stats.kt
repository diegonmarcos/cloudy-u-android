package com.diegonmarcos.cloudsocials

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** One account's numbers as the public mySocials page publishes them (its field names), with its photo and latest media. */
data class Stats(val followers: Long?, val following: Long?, val posts: Long?, val photo: String = "", val latest: List<String> = emptyList()) {
    /** The hand-off to the mySocials page: exactly the declared stats_fields, a field without a number left out. */
    fun fields(names: List<String>): JsonObject = buildJsonObject {
        names.forEach { n ->
            val v = when (n) { "followers" -> followers; "following" -> following; "posts" -> posts; else -> null }
            if (v != null) put(n, JsonPrimitive(v))
        }
    }

    companion object {
        /** A data-<key>.json.js file of the page: `... g.PORTAL_DATA["<key>"] = {json};})();`. Null when it is not one. */
        fun parse(script: String): Stats? = runCatching {
            val body = script.substringAfter("\"] = ").substringBeforeLast("})();").trim().removeSuffix(";")
            val root = Json.parseToJsonElement(body) as JsonObject
            val profile = root["profile"].obj()
            Stats(
                profile.str("followers").toLongOrNull(), profile.str("following").toLongOrNull(), profile.str("posts").toLongOrNull(),
                profile.str("photo"), root.objects("posts").map { it.str("media") }.filter { it.startsWith("https://") }.take(9),
            )
        }.getOrNull()
    }
}

/** The recorded counts of one account over time: one "day followers posts" line per day, the last [keep] days. */
fun record(history: String, day: String, stats: Stats, keep: Int = 30): String =
    (history.lines().filter { it.isNotBlank() && !it.startsWith("$day ") } + "$day ${stats.followers ?: "-"} ${stats.posts ?: "-"}")
        .takeLast(keep).joinToString("\n")
