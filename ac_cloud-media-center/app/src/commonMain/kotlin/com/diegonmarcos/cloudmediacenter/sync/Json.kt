package com.diegonmarcos.cloudmediacenter.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/* The services' answers are read by path, as the web page read them: a missing or odd field is empty, never an error. */

internal fun JsonElement?.at(path: String): JsonElement? = path.split('.').fold(this) { node, key -> (node as? JsonObject)?.get(key) }

internal fun JsonElement?.str(): String = if (this == null || this is JsonNull || this !is JsonPrimitive) "" else content

internal fun JsonElement?.str(path: String): String = at(path).str()

internal fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()

internal fun JsonElement?.list(path: String): List<JsonElement> = at(path).list()

internal fun JsonElement?.number(path: String): Long = str(path).toDoubleOrNull()?.toLong() ?: 0L

/** The first of [paths] that holds something. */
internal fun JsonElement?.pick(vararg paths: String): String =
    paths.asSequence().map { at(it) }.map { if (it is JsonPrimitive) it.str() else "" }.firstOrNull { it.isNotEmpty() }.orEmpty()
