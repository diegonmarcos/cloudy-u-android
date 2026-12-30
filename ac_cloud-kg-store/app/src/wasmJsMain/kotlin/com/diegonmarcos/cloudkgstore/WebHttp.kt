@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudkgstore

import com.diegonmarcos.cloudsearch.core.Http
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest

/** What stands for the fleet sign-in in a browser: the session cookie of the public route. It is never sent as a header. */
internal const val WEB_SESSION = "session"

private fun jsSecurePage(): Boolean = js("location.protocol === 'https:'")

private class NotSentYet : RuntimeException("the answer is not here yet")

/**
 * search-core's blocking [Http] in a browser: [replaying] runs the caller as far as its first unanswered request, sends that one, and runs
 * it again with the answer in hand. The routing, the parsers and every error sentence are the phone's.
 */
internal class WebHttp(private val engine: FleetHttpEngine) : Http {
    private class Replay {
        val answers = HashMap<FleetRequest, FleetReply>()
        var pending: FleetRequest? = null
    }

    private var running: Replay? = null

    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): Http.Response = ask(request(url, "GET", headers, null))

    override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): Http.Response = ask(request(url, "POST", headers, body))

    private fun request(url: String, method: String, headers: Map<String, String>, body: String?): FleetRequest {
        val session = headers["Authorization"] == "Bearer $WEB_SESSION"
        return FleetRequest(
            url, method, body = body, contentType = if (body == null) null else "application/json",
            headers = if (session) headers - "Authorization" else headers, anonymous = !session,
        )
    }

    private fun ask(r: FleetRequest): Http.Response {
        check(!(jsSecurePage() && r.url.startsWith("http:"))) { "a browser page cannot call the mesh over plain http" }
        val replay = checkNotNull(running) { "a call outside run has no web" }
        val reply = replay.answers[r] ?: run {
            if (replay.pending == null) replay.pending = r
            throw NotSentYet()
        }
        check(reply.code >= 0) { reply.body.ifEmpty { "unreachable" } }
        return Http.Response(reply.code, reply.body, reply.headers)
    }

    suspend fun <T> replaying(block: () -> T): T {
        val replay = Replay()
        repeat(MAX_REQUESTS) {
            replay.pending = null
            val outer = running
            running = replay
            val result = try { runCatching(block) } finally { running = outer }
            val next = replay.pending ?: return result.getOrThrow()
            replay.answers[next] = engine.send(next)
        }
        error("more than $MAX_REQUESTS requests in one call")
    }

    private companion object {
        const val MAX_REQUESTS = 96
    }
}
