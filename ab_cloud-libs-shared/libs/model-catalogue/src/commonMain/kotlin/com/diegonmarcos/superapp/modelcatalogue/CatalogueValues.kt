package com.diegonmarcos.superapp.modelcatalogue

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/*
 * #2463 the catalogue's JSON over kotlinx.serialization, reading a value the way Android's org.json did: a missing key is the fallback,
 * a number or boolean reads as its text, a JSON null reads as "null", a numeric string reads as the number. A get* of a missing key throws.
 */

internal fun jsonObjectOf(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

internal fun JsonElement.asText(): String = if (this is JsonPrimitive && this !is JsonNull) content else toString()

internal fun JsonObject.getString(name: String): String = requireNotNull(this[name]) { "No value for $name" }.asText()

internal fun JsonObject.getObject(name: String): JsonObject = requireNotNull(optObject(name)) { "No object for $name" }

internal fun JsonObject.getArray(name: String): JsonArray = requireNotNull(optArray(name)) { "No array for $name" }

internal fun JsonObject.getDouble(name: String): Double = getString(name).toDouble()

internal fun JsonObject.getLong(name: String): Long = getString(name).let { it.toLongOrNull() ?: it.toDouble().toLong() }

internal fun JsonObject.getInt(name: String): Int = getLong(name).toInt()

internal fun JsonObject.getBoolean(name: String): Boolean = requireNotNull(getString(name).lowercase().toBooleanStrictOrNull()) { "No boolean for $name" }

internal fun JsonObject.optString(name: String, fallback: String = ""): String = this[name]?.asText() ?: fallback

internal fun JsonObject.optBoolean(name: String, fallback: Boolean = false): Boolean =
    (this[name] as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull() ?: fallback

internal fun JsonObject.optObject(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.optArray(name: String): JsonArray? = this[name] as? JsonArray

internal fun JsonObject.isNull(name: String): Boolean = this[name].let { it == null || it is JsonNull }

/** A number that may be absent or null. */
internal fun JsonObject.num(name: String): Double? = if (isNull(name)) null else getDouble(name)
