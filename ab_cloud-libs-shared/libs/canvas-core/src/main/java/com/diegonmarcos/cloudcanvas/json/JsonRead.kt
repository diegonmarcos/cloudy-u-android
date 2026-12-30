package com.diegonmarcos.cloudcanvas.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The few lenient reads the canvas libs need over kotlinx.serialization's tree (#2490): a missing or wrong-typed key reads as the default. */
fun jsonObjectOf(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.str(key: String, default: String = ""): String = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: default

fun JsonObject.num(key: String): Double? = str(key).toDoubleOrNull()

/** A value that must be there: throws when it is not. */
fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
