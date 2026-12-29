package com.diegonmarcos.superapp.decisions

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * #2367 [Decisions.post] for the browser, over the FleetHttp seam (UrlHttp blocks, a browser cannot): the request is sent first,
 * then read by the very same [Decisions.post], so the failure reasons and the parsing are the phone's.
 */
suspend fun Decisions.postWeb(
    web: FleetHttpEngine, endpoint: String, timeoutMs: Int, token: String?, model: String, state: JsonElement, questions: JsonObject,
): Decision {
    var sent: String? = null
    val probe = object : Http {
        override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response {
            sent = body
            return Http.Response(0, "")
        }
    }
    val refused = post(endpoint, timeoutMs, probe, token, model, state, questions)
    val body = sent ?: return refused
    val reply = web.send(FleetRequest(endpoint, "POST", token, body = body, contentType = "application/json", timeoutMs = timeoutMs))
    val replay = object : Http {
        override fun send(url: String, token: String?, body: String?, timeoutMs: Int): Http.Response {
            if (reply.code < 0) throw IllegalStateException(reply.body.ifEmpty { "unreachable" })
            return Http.Response(reply.code, reply.body)
        }
    }
    return post(endpoint, timeoutMs, replay, token, model, state, questions)
}
