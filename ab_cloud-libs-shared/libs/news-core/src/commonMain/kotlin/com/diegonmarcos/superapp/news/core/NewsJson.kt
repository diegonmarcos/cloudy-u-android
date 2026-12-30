package com.diegonmarcos.superapp.news.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Lenient reads over JsonObject: a missing, null or wrongly typed value is the default, never a throw.

internal fun parseElement(json: String): JsonElement = Json.parseToJsonElement(json)
internal fun parseObject(json: String): JsonObject = parseElement(json) as JsonObject

private fun JsonObject.primitive(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeIf { it != JsonNull }

internal fun JsonObject.str(key: String, default: String = ""): String = primitive(key)?.content ?: default
internal fun JsonObject.doubleOrNull(key: String): Double? = primitive(key)?.content?.toDoubleOrNull()?.takeUnless { it.isNaN() }
internal fun JsonObject.double(key: String, default: Double): Double = doubleOrNull(key) ?: default
internal fun JsonObject.long(key: String, default: Long): Long =
    primitive(key)?.content?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() } ?: default
internal fun JsonObject.int(key: String, default: Int = 0): Int = long(key, default.toLong()).toInt()
internal fun JsonObject.bool(key: String, default: Boolean): Boolean = primitive(key)?.content?.lowercase()?.toBooleanStrictOrNull() ?: default
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
