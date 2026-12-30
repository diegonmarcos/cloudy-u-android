package com.diegonmarcos.cloudnav.maps

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Lenient reads of the providers' answers: a missing, null or empty field is absent.

internal fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !== JsonNull }?.contentOrNull?.takeIf { it.isNotEmpty() }
internal fun JsonObject.child(k: String): JsonObject? = this[k] as? JsonObject
internal fun JsonObject.list(k: String): JsonArray? = this[k] as? JsonArray

/** application/x-www-form-urlencoded in UTF-8, as java.net.URLEncoder writes it. */
fun formEncode(s: String): String = buildString {
    for (b in s.encodeToByteArray()) {
        val c = (b.toInt() and 0xFF).toChar()
        when {
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
            c == ' ' -> append('+')
            else -> append('%').append(c.code.toString(16).uppercase().padStart(2, '0'))
        }
    }
}
