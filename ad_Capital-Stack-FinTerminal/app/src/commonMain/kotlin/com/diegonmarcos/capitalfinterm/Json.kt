package com.diegonmarcos.capitalfinterm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2389 the reads of the app's parsers over kotlinx.serialization's tree, with the coercions they were written against: `opt*` answers a
 * default for a missing or unusable value, `get*` throws, a number may arrive as a string, and the text of a JSON null is "null".
 */
internal object Js {
    fun obj(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject
    fun arr(json: String): JsonArray = Json.parseToJsonElement(json) as JsonArray
}

private fun JsonElement.text(): String = if (this is JsonPrimitive) content else toString()

internal fun JsonObject.isNull(key: String): Boolean = this[key].let { it == null || it === JsonNull }

internal fun JsonObject.optObj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.optArr(key: String): JsonArray? = this[key] as? JsonArray
internal fun JsonObject.getObj(key: String): JsonObject = getValue(key) as JsonObject
internal fun JsonObject.getArr(key: String): JsonArray = getValue(key) as JsonArray

internal fun JsonObject.optString(key: String, default: String = ""): String = this[key]?.text() ?: default
internal fun JsonObject.getString(key: String): String = getValue(key).text()
internal fun JsonObject.optDouble(key: String, default: Double): Double = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: default
internal fun JsonObject.getDouble(key: String): Double = getString(key).toDouble()
internal fun JsonObject.optInt(key: String, default: Int): Int = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: default
internal fun JsonObject.getInt(key: String): Int = getString(key).toDouble().toInt()
internal fun JsonObject.optBoolean(key: String, default: Boolean): Boolean =
    (this[key] as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull() ?: default

/** The value of a JSON NUMBER (a number sent as text is not one). */
internal fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

internal val JsonArray.objects: List<JsonObject> get() = map { it as JsonObject }
internal val JsonArray.strings: List<String> get() = map { it.text() }
