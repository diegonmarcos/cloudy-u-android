package com.diegonmarcos.cloudsearch.kg

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/* The kg declarations read with kotlinx.serialization the way org.json read them: get* throws on a missing key, opt* falls back. */

internal fun jsonObject(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject
internal fun jsonArray(text: String): JsonArray = Json.parseToJsonElement(text) as JsonArray

private fun JsonElement.text(): String = if (this is JsonPrimitive && this !is JsonNull) content else toString()

internal fun JsonObject.str(k: String): String = requireNotNull(this[k]) { "No value for $k" }.text()
internal fun JsonObject.optStr(k: String, fallback: String = ""): String = this[k]?.text() ?: fallback
internal fun JsonObject.int(k: String): Int = str(k).toDouble().toInt()
internal fun JsonObject.obj(k: String): JsonObject = requireNotNull(optObj(k)) { "No object $k" }
internal fun JsonObject.arr(k: String): JsonArray = requireNotNull(optArr(k)) { "No array $k" }
internal fun JsonObject.optObj(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.optArr(k: String): JsonArray? = this[k] as? JsonArray
internal fun JsonArray.objects(): List<JsonObject> = map { it as JsonObject }
internal fun JsonArray.strings(): List<String> = map { it.text() }
internal fun JsonObject.strings(k: String): List<String> = optArr(k)?.strings() ?: emptyList()
