package com.diegonmarcos.cloudwiki

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The few reads the parsers need, with org.json's answers: a missing key is the fallback (need: an error), a non-array lists nothing.

private fun element(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()

internal fun jsonObject(text: String): JsonObject? = element(text) as? JsonObject

internal fun jsonObjects(text: String): List<JsonObject>? = (element(text) as? JsonArray)?.filterIsInstance<JsonObject>()

private fun JsonElement.asText(): String = if (this is JsonPrimitive) content else toString()

internal fun JsonObject.text(key: String, fallback: String = ""): String = get(key)?.asText() ?: fallback

internal fun JsonObject.need(key: String): String = get(key)?.asText() ?: error("No value for $key")

internal fun JsonObject.objects(key: String): List<JsonObject> = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

internal fun JsonObject.strings(key: String): List<String> = (get(key) as? JsonArray)?.map { it.asText() }.orEmpty()
