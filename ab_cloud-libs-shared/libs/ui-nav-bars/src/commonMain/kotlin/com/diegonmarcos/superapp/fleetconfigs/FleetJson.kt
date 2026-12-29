package com.diegonmarcos.superapp.fleetconfigs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2463 the lenient readers of the Configs JSON (the semantics of org.json's opt*), over kotlinx.serialization on both targets. */
internal fun jsonObject(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

internal fun jsonArray(text: String): JsonArray = Json.parseToJsonElement(text) as JsonArray

private fun JsonElement?.text(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> content
    else -> toString()
}

private fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()

internal fun JsonObject.optString(key: String): String = get(key).text()

internal fun JsonObject.optInt(key: String): Int = get(key).number()?.toInt() ?: 0

internal fun JsonObject.optLong(key: String): Long = get(key).text().toLongOrNull() ?: get(key).number()?.toLong() ?: 0L

internal fun JsonObject.optBoolean(key: String, fallback: Boolean): Boolean = get(key).text().lowercase().toBooleanStrictOrNull() ?: fallback

internal fun JsonObject.optJSONObject(key: String): JsonObject? = get(key) as? JsonObject

internal fun JsonObject.optJSONArray(key: String): JsonArray? = get(key) as? JsonArray

internal fun JsonArray.optJSONObject(index: Int): JsonObject? = getOrNull(index) as? JsonObject

internal fun JsonArray.optString(index: Int): String = getOrNull(index).text()
