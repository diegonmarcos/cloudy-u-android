package com.diegonmarcos.superapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/*
 * #2463 the chat's JSON over kotlinx.serialization, reading a value the way Android's org.json did: a missing key is the fallback,
 * a number or boolean reads as its text, a JSON null reads as "null", a numeric or "true"/"false" string reads as the number or boolean.
 * A get* of a missing key throws.
 */

internal fun aiObject(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

private fun asText(v: JsonElement): String = if (v is JsonPrimitive && v !is JsonNull) v.content else v.toString()

internal fun JsonObject.getString(name: String): String = asText(requireNotNull(this[name]) { "No value for $name" })

internal fun JsonObject.getObject(name: String): JsonObject = requireNotNull(optObject(name)) { "No object for $name" }

internal fun JsonObject.optString(name: String, fallback: String = ""): String = this[name]?.let(::asText) ?: fallback

internal fun JsonObject.optInt(name: String, fallback: Int = 0): Int =
    (this[name] as? JsonPrimitive)?.content?.let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() } ?: fallback

internal fun JsonObject.optBoolean(name: String, fallback: Boolean = false): Boolean =
    (this[name] as? JsonPrimitive)?.content?.lowercase()?.toBooleanStrictOrNull() ?: fallback

internal fun JsonObject.optObject(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.optArray(name: String): JsonArray = this[name] as? JsonArray ?: JsonArray(emptyList())
