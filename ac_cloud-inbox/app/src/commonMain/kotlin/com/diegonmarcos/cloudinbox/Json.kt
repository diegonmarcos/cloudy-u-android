package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A request a server refused or never answered: [message] is what the screen shows. */
class ApiError(val code: Int, message: String) : Exception(message)

internal fun parseJson(text: String): JsonElement = if (text.isBlank()) JsonNull else Json.parseToJsonElement(text)

internal val JsonElement?.obj: JsonObject get() = this as? JsonObject ?: JsonObject(emptyMap())
internal val JsonElement?.arr: List<JsonElement> get() = this as? JsonArray ?: emptyList()
internal val JsonElement?.str: String get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
internal val JsonElement?.long: Long get() = str.toLongOrNull() ?: 0L
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)

internal fun json(vararg pairs: Pair<String, Any?>): String = JsonObject(pairs.associate { it.first to element(it.second) }).toString()

private fun element(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is Boolean -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to element(it.value) })
    is List<*> -> JsonArray(v.map { element(it) })
    else -> JsonPrimitive(v.toString())
}

internal fun encode(part: String): String = buildString {
    for (b in part.encodeToByteArray()) {
        val c = b.toInt().toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~") append(c)
        else append('%').append((b.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase())
    }
}

/** One JSON call. The token goes in the Authorization header only; a browser sends no cookie (both servers answer any origin with a wildcard). */
internal suspend fun FleetHttpEngine.call(method: String, url: String, token: String?, body: String? = null): FleetReply {
    val reply = send(FleetRequest(url, method, token, "application/json", body, body?.let { "application/json" }, anonymous = true))
    if (!reply.ok) {
        val said = runCatching { parseJson(reply.body).let { it["error"].str.ifEmpty { it["message"].str } } }.getOrDefault("")
        throw ApiError(reply.code, said.ifEmpty { if (reply.code < 0) "server unreachable" else "HTTP ${reply.code}" })
    }
    return reply
}
