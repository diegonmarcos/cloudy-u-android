package com.diegonmarcos.cloudtoolssmallllms.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/*
 * #2463 reading kotlinx.serialization values the way Android's org.json did, under the same names: a missing key is the fallback,
 * a number or boolean reads as its text, a JSON null reads as "null", a numeric or "true"/"false" string reads as the number or boolean.
 * A get* of a missing key or of the wrong shape throws.
 */

internal fun parseObject(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

private fun text(v: JsonElement): String = if (v is JsonPrimitive && v !is JsonNull) v.content else v.toString()
private fun number(v: JsonElement?): Double? = (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()
private fun bool(v: JsonElement?): Boolean? = (v as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull()
private fun <T : Any> need(v: T?, what: Any): T = requireNotNull(v) { "No value for $what" }

internal fun JsonObject.has(k: String): Boolean = containsKey(k)
internal fun JsonObject.keys(): Iterator<String> = keys.iterator()
internal fun JsonObject.keySet(): Set<String> = keys
internal fun JsonObject.getString(k: String): String = text(need(this[k], k))
internal fun JsonObject.getDouble(k: String): Double = need(number(this[k]), k)
internal fun JsonObject.getInt(k: String): Int = getDouble(k).toInt()
internal fun JsonObject.getLong(k: String): Long = (this[k] as? JsonPrimitive)?.content?.toLongOrNull() ?: getDouble(k).toLong()
internal fun JsonObject.getBoolean(k: String): Boolean = need(bool(this[k]), k)
internal fun JsonObject.getJSONObject(k: String): JsonObject = need(optJSONObject(k), k)
internal fun JsonObject.getJSONArray(k: String): JsonArray = need(optJSONArray(k), k)
internal fun JsonObject.optString(k: String, fallback: String = ""): String = this[k]?.let(::text) ?: fallback
internal fun JsonObject.optBoolean(k: String, fallback: Boolean = false): Boolean = bool(this[k]) ?: fallback
internal fun JsonObject.optJSONObject(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.optJSONArray(k: String): JsonArray? = this[k] as? JsonArray

/** The value itself: a String, a Boolean, an Int, Long or Double; objects, arrays and null stay elements; null when the key is absent. */
internal fun JsonObject.opt(k: String): Any? {
    val v = this[k] ?: return null
    if (v !is JsonPrimitive || v is JsonNull) return v
    if (v.isString) return v.content
    return bool(v) ?: v.content.toIntOrNull() ?: v.content.toLongOrNull() ?: v.content.toDoubleOrNull() ?: v.content
}

internal fun JsonArray.length(): Int = size
internal fun JsonArray.getString(i: Int): String = text(this[i])
internal fun JsonArray.getInt(i: Int): Int = need(number(this[i]), i).toInt()
internal fun JsonArray.getJSONObject(i: Int): JsonObject = need(this[i] as? JsonObject, i)
internal fun JsonArray.getJSONArray(i: Int): JsonArray = need(this[i] as? JsonArray, i)
internal fun JsonArray.optJSONObject(i: Int): JsonObject? = getOrNull(i) as? JsonObject
