package com.diegonmarcos.superapp.appstore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

/** The lenient reads the Store's data files are written for: an absent, null or wrong-shaped key is empty, never a crash. */
internal fun JsonElement?.text(): String = when (this) {
    null, JsonNull -> ""
    is JsonPrimitive -> content
    else -> toString()
}
internal fun JsonObject.str(key: String): String = this[key].text()
internal fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
internal fun JsonObject.num(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
internal fun JsonObject.objects(key: String): List<JsonObject> = arr(key).filterIsInstance<JsonObject>()
internal fun JsonObject.strings(key: String): List<String> = arr(key).map { it.text() }.filter { it.isNotEmpty() }

/** [text] as a JSON object, or null when it is not one. */
internal fun jsonDocument(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
