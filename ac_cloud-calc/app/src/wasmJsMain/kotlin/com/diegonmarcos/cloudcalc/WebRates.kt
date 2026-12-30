package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.engine.WebEngine
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The web engine with its currency rates: the Exchange mode's declared web feed, read at start and by Update rates. */
internal class WebRates(private val platform: AppPlatform) {
    private val scope = MainScope()
    val engine: WebEngine = WebEngine { fetch() }
    private val url: String? = Declarations.modes.firstOrNull { it.kind == "exchange" }
        ?.let { Json.parseToJsonElement(it.spec).jsonObject["web_source_url"]?.jsonPrimitive?.content }

    init { fetch() }

    private fun fetch() {
        val from = url ?: return
        scope.launch {
            val reply = runCatching { platform.http.send(FleetRequest(from, anonymous = true)) }.getOrNull()?.takeIf { it.ok } ?: return@launch
            val rates = runCatching { Json.parseToJsonElement(reply.body).jsonObject["rates"] as? JsonObject }.getOrNull() ?: return@launch
            engine.rates = rates.mapValues { (it.value as JsonPrimitive).content.toDouble() }
            engine.ratesTime = FleetClock.nowMs() / 1000
        }
    }
}
