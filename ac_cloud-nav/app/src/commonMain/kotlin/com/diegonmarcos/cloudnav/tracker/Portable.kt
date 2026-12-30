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

// The few things the shared tracker code needs that java had and common Kotlin has not.

internal fun radians(deg: Double): Double = deg * (PI / 180.0)
internal fun degrees(rad: Double): Double = rad * (180.0 / PI)

/**
 * [v] with exactly [decimals] decimals and a dot, whatever the locale, as java's "%.Nf" wrote it:
 * the shortest decimal that names the double is rounded half up (1.15 is "1.2", though the double is
 * just below the tie), and a value that rounds to zero keeps its minus sign.
 */
internal fun fixed(v: Double, decimals: Int): String {
    if (!v.isFinite()) return v.toString()
    val text = v.toString()
    val body = text.removePrefix("-")
    val e = body.indexOfFirst { it == 'e' || it == 'E' }
    val mantissa = if (e < 0) body else body.substring(0, e)
    val exponent = if (e < 0) 0 else body.substring(e + 1).toInt()
    val dot = mantissa.indexOf('.')
    var digits = mantissa.replace(".", "")
    var point = (if (dot < 0) mantissa.length else dot) + exponent
    if (point < 1) {
        digits = "0".repeat(1 - point) + digits
        point = 1
    }
    val keep = point + decimals
    digits = digits.padEnd(keep + 1, '0')
    val out = ("0" + digits.substring(0, keep)).toCharArray()
    if (digits[keep] >= '5') {
        var i = out.lastIndex
        while (out[i] == '9') out[i--] = '0'
        out[i]++
    }
    val all = out.concatToString()
    val whole = all.substring(0, point + 1).trimStart('0').ifEmpty { "0" }
    val sign = if (text.startsWith("-")) "-" else ""
    return if (decimals == 0) "$sign$whole" else "$sign$whole." + all.substring(point + 1)
}

// Lenient reads, as the parsers were written: a missing, null or ill-typed field is the default.
private fun JsonObject.primitive(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !== JsonNull }
internal fun JsonObject.optString(k: String, def: String = ""): String = primitive(k)?.contentOrNull ?: def
internal fun JsonObject.optLong(k: String, def: Long = 0L): Long = primitive(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: def
internal fun JsonObject.optDouble(k: String, def: Double = Double.NaN): Double = primitive(k)?.doubleOrNull ?: def
internal fun JsonObject.optBoolean(k: String, def: Boolean = false): Boolean = primitive(k)?.booleanOrNull ?: def
internal fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
