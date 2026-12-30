package com.diegonmarcos.cloudagenda.agent

import com.diegonmarcos.cloudagenda.data.asText
import com.diegonmarcos.cloudagenda.data.dataObject
import com.diegonmarcos.cloudagenda.data.optString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The fleet AI gateway's /health answer. */
object GatewayHealth {
    /** The mode ids of a /health body, in whichever of the usual shapes it has; null when none is recognisable. */
    fun liveModes(body: String): Set<String>? {
        val root = runCatching { dataObject(body) }.getOrNull() ?: return null
        return when (val modes = root["modes"]) {
            is JsonArray -> modes.mapNotNull { e ->
                when {
                    e is JsonPrimitive && e.isString -> e.asText()
                    e is JsonObject -> e.optString("id").ifBlank { null }
                    else -> null
                }
            }.toSet()
            is JsonObject -> modes.keys.toSet()
            else -> null
        }
    }
}
