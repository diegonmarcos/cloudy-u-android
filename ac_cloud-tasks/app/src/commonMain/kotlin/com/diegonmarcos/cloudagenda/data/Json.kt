package com.diegonmarcos.cloudagenda.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/*
 * #2490 the app's JSON over kotlinx.serialization, reading a value the way Android's org.json did: a missing key is the fallback,
 * a number or boolean reads as its text, a JSON null reads as "null", a numeric or "true"/"false" string reads as the number or boolean.
 * A get* of a missing key throws. OrgJsonParityTest holds every parser of this app to what the org.json one read.
 */

fun dataObject(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

fun JsonElement.asText(): String = if (this is JsonPrimitive && this !is JsonNull) content else toString()

fun JsonObject.getString(name: String): String = requireNotNull(this[name]) { "No value for $name" }.asText()

fun JsonObject.optString(name: String, fallback: String = ""): String = this[name]?.asText() ?: fallback

fun JsonObject.optLong(name: String, fallback: Long = 0L): Long =
    (this[name] as? JsonPrimitive)?.content?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() } ?: fallback

fun JsonObject.optInt(name: String, fallback: Int = 0): Int = optLong(name, fallback.toLong()).toInt()

fun JsonObject.getInt(name: String): Int = getString(name).let { it.toLongOrNull() ?: it.toDouble().toLong() }.toInt()

fun JsonObject.optDouble(name: String, fallback: Double): Double = (this[name] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: fallback

fun JsonObject.optBoolean(name: String, fallback: Boolean = false): Boolean =
    (this[name] as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull() ?: fallback

fun JsonObject.isNull(name: String): Boolean = this[name].let { it == null || it is JsonNull }

fun JsonObject.optObject(name: String): JsonObject? = this[name] as? JsonObject

fun JsonObject.optArray(name: String): JsonArray? = this[name] as? JsonArray

/** The objects of an array, anything else skipped; an absent array is empty. */
fun JsonArray?.objects(): List<JsonObject> = this?.filterIsInstance<JsonObject>().orEmpty()

fun JsonArray?.strings(): List<String> = this?.map { it.asText() }.orEmpty()
