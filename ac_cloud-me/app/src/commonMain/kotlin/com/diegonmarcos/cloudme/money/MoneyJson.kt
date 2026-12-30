package com.diegonmarcos.cloudme.money

import com.diegonmarcos.cloudme.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// The typed reads of the money documents, strict where the page declares a value (a missing one fails loud, as org.json's getX did).
internal fun JsonObject.child(key: String): JsonObject = this[key] as? JsonObject ?: throw IllegalArgumentException("no object '$key'")
internal fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: throw IllegalArgumentException("no array '$key'")
internal fun JsonObject.objects(key: String): List<JsonObject> = array(key).map { it as JsonObject }
internal fun JsonObject.strings(key: String): Set<String> = array(key).map { it.text }.toSet()
internal fun JsonObject.doubles(key: String): List<Double> = array(key).map { (it as JsonPrimitive).content.toDouble() }
internal fun JsonObject.numberOrNull(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.number(key: String): Double = numberOrNull(key) ?: throw IllegalArgumentException("no number '$key'")
internal fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.content == "true"
