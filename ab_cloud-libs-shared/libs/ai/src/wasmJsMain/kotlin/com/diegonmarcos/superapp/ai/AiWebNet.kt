package com.diegonmarcos.superapp.ai

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest

/*
 * #2367 the chat's HTTP in a browser. The backends block (AiHttp is what the apps implement), a browser cannot. So [aiIo] runs the
 * blocking code as far as its first unanswered request, sends that one through the FleetHttp seam, and runs the code again with the
 * answer in hand, until it finishes. The request, the parsing, the gateway's fall-through and every error wording are the phone's.
 * Answers arrive whole (no streaming on the web).
 */

/** Thrown where a blocking call would wait; [aiIo] then sends the request it recorded. */
internal class AiNotSentYet : RuntimeException("the request is not sent yet: a blocking call outside aiIo has no web")

private class Replay {
    val answers = HashMap<FleetRequest, FleetReply>()
    var pending: FleetRequest? = null
}

private var running: Replay? = null

private const val MAX_REQUESTS = 32

internal fun aiAsk(request: FleetRequest): FleetReply {
    val replay = running ?: throw AiNotSentYet()
    val reply = replay.answers[request] ?: run {
        if (replay.pending == null) replay.pending = request
        throw AiNotSentYet()
    }
    if (reply.code < 0) throw IllegalStateException(reply.body.ifEmpty { "unreachable" })
    return reply
}

internal suspend fun <T> aiIo(http: FleetHttpEngine, block: () -> T): T {
    val replay = Replay()
    repeat(MAX_REQUESTS) {
        replay.pending = null
        val outer = running
        running = replay
        val result = try { runCatching(block) } finally { running = outer }
        val next = replay.pending ?: return result.getOrThrow()
        replay.answers[next] = http.send(next)
    }
    error("more than $MAX_REQUESTS requests in one call")
}

internal suspend fun <T> aiIo(block: () -> T): T = aiIo(if (FleetPlatform.isInstalled) FleetPlatform.current.http else NoHttp, block)

private object NoHttp : FleetHttpEngine {
    override suspend fun send(request: FleetRequest): FleetReply = FleetReply(-1, "no web platform is installed")
}

object AiUrlHttp : AiHttp {
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): AiHttp.Response =
        aiAsk(FleetRequest(url, headers = headers, anonymous = headers.isEmpty(), timeoutMs = timeoutMs)).let { AiHttp.Response(it.code, it.body) }

    override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response =
        aiAsk(FleetRequest(url, "POST", body = body, contentType = headers["Content-Type"], headers = headers - "Content-Type", timeoutMs = timeoutMs))
            .let { AiHttp.Response(it.code, it.body) }
}

internal fun aiPublicGet(url: String): String? = runCatching {
    aiAsk(FleetRequest(url, anonymous = true)).takeIf { it.ok }?.body
}.getOrNull()

/** Not on web: a picture a model only links to is not fetched (the seam carries text); data-URL pictures are saved as on the phone. */
internal fun aiDownload(@Suppress("UNUSED_PARAMETER") url: String): ByteArray? = null
