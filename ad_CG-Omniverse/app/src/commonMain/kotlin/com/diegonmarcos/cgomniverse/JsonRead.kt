package com.diegonmarcos.cgomniverse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Tolerant readers over kotlinx.serialization with the reading rules the app's documents were written for: a missing value is empty, false or the default.

internal fun parseElement(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()
internal fun parseObject(text: String): JsonObject? = parseElement(text) as? JsonObject

internal fun JsonObject.has(key: String): Boolean = containsKey(key)
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
internal fun JsonObject.str(key: String, default: String = ""): String = when (val v = this[key]) {
    null, JsonNull -> default
    is JsonPrimitive -> v.content
    else -> v.toString()
}
internal fun JsonObject.bool(key: String): Boolean = str(key).equals("true", ignoreCase = true)
internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
internal fun JsonObject.long(key: String): Long = number(key)?.toLong() ?: 0L
internal fun JsonObject.int(key: String): Int = number(key)?.toInt() ?: 0
internal fun JsonArray.intAt(i: Int): Int = (getOrNull(i) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 0
