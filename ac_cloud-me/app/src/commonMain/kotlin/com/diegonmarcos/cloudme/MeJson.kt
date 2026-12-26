package com.diegonmarcos.cloudme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The few reads the commonMain screens make of their documents, with org.json's optString / optJSONArray behaviour: absent is "" or empty. */
internal fun parseJson(text: String): JsonElement = Json.parseToJsonElement(text)
internal val JsonElement.text: String get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
internal fun JsonObject.str(key: String): String = this[key]?.text.orEmpty()
internal fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
internal fun JsonObject.objs(key: String): List<JsonObject> = list(key).filterIsInstance<JsonObject>()
