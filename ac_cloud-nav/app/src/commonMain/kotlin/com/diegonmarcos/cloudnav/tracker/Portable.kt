package com.diegonmarcos.cloudnav.tracker

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToLong

// The few things the shared tracker code needs that java had and common Kotlin has not.

internal fun radians(deg: Double): Double = deg * (PI / 180.0)
internal fun degrees(rad: Double): Double = rad * (180.0 / PI)

/** [v] with exactly [decimals] decimals and a dot, whatever the locale. */
internal fun fixed(v: Double, decimals: Int): String {
    var unit = 1L
    repeat(decimals) { unit *= 10 }
    val n = (abs(v) * unit).roundToLong()
    val sign = if (v < 0 && n != 0L) "-" else ""
    return if (decimals == 0) "$sign$n" else "$sign${n / unit}." + (n % unit).toString().padStart(decimals, '0')
}

// Lenient reads, as the parsers were written: a missing, null or ill-typed field is the default.
private fun JsonObject.primitive(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !== JsonNull }
internal fun JsonObject.optString(k: String, def: String = ""): String = primitive(k)?.contentOrNull ?: def
internal fun JsonObject.optLong(k: String, def: Long = 0L): Long = primitive(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: def
internal fun JsonObject.optDouble(k: String, def: Double = Double.NaN): Double = primitive(k)?.doubleOrNull ?: def
internal fun JsonObject.optBoolean(k: String, def: Boolean = false): Boolean = primitive(k)?.booleanOrNull ?: def
internal fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
