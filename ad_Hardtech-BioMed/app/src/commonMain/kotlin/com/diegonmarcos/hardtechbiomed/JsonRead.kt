package com.diegonmarcos.hardtechbiomed

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Tolerant readers over kotlinx.serialization, the reading rules the app's documents were written for: a missing value is empty, false or the default.

internal fun parseElement(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()
internal fun parseObject(text: String): JsonObject? = parseElement(text) as? JsonObject

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.bool(key: String): Boolean = str(key).equals("true", ignoreCase = true)
internal fun JsonObject.number(key: String, default: Double): Double = str(key).toDoubleOrNull() ?: default
internal fun JsonObject.long(key: String, default: Long = 0L): Long = str(key).toDoubleOrNull()?.toLong() ?: default

/** The objects of the array [key]; other elements are skipped. */
internal fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

/** The non-blank texts of the array [key]. */
internal fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }
