package com.diegonmarcos.hardtechcad

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2490 the lenient reads org.json gave this app, over kotlinx.serialization's tree: a missing key or a JSON null is the default. */
internal fun jsonOrNull(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

internal fun JsonObject.str(key: String, default: String = ""): String = this[key]?.takeIf { it !== JsonNull }?.let { if (it is JsonPrimitive) it.content else it.toString() } ?: default
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
internal fun JsonObject.bool(key: String, default: Boolean = false): Boolean = str(key).lowercase().toBooleanStrictOrNull() ?: default
internal fun JsonObject.double(key: String, default: Double = 0.0): Double = str(key).toDoubleOrNull() ?: default
internal fun JsonObject.long(key: String, default: Long = 0): Long = str(key).let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() } ?: default
internal fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()
