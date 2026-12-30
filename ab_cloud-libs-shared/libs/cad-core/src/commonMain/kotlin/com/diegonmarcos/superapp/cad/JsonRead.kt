package com.diegonmarcos.superapp.cad

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #2490 the lenient reads org.json gave this lib, over kotlinx.serialization's tree: a missing key or a JSON null is the default. */
@OptIn(ExperimentalSerializationApi::class)
private val lenient = Json { isLenient = true; allowTrailingComma = true }

internal fun jsonOrNull(text: String): JsonObject? = runCatching { lenient.parseToJsonElement(text) as? JsonObject }.getOrNull()

internal fun JsonElement.text(): String = if (this is JsonPrimitive) content else toString()
internal fun JsonObject.str(key: String, default: String = ""): String = this[key]?.takeIf { it !== JsonNull }?.text() ?: default
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
/** The objects of an array; anything else in it is skipped. */
internal fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()
internal fun JsonArray?.strings(): List<String> = this?.map { if (it === JsonNull) "" else it.text() }.orEmpty()
internal fun JsonObject.long(key: String, default: Long = 0): Long = str(key).let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() } ?: default
internal fun JsonObject.int(key: String, default: Int = 0): Int = long(key, default.toLong()).toInt()
internal fun JsonArray?.numbers(): List<Double> = this?.map { it.text().toDoubleOrNull() ?: Double.NaN }.orEmpty()
