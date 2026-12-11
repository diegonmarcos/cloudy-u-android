package com.diegonmarcos.superapp.chat

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * #2083 Live updates: one Mattermost websocket (`/api/v4/websocket`, the session token as the bearer on the upgrade), reconnecting with
 * a growing pause until [close]. [onEvent] gets every post and every channel-list change; [onState] tells connected or not (the caller
 * re-reads what it missed with [MattermostClient.postsSince] on each reconnect). Both callbacks run on OkHttp's threads. The token is
 * only ever sent on the upgrade request; nothing here logs it.
 */
class MattermostLive(
    private val serverUrl: String,
    private val token: String,
    private val onEvent: (MattermostEvent) -> Unit,
    private val onState: (connected: Boolean) -> Unit = {},
    private val http: OkHttpClient = OkHttpClient.Builder().pingInterval(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build(),
) : AutoCloseable {
    @Volatile private var closed = false
    @Volatile private var socket: WebSocket? = null
    private var attempt = 0

    fun start(): MattermostLive { connect(); return this }

    private fun connect() {
        if (closed) return
        val req = Request.Builder().url(MattermostJson.websocketUrl(serverUrl)).header("Authorization", "Bearer $token").build()
        socket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { attempt = 0; onState(true) }
            override fun onMessage(webSocket: WebSocket, text: String) { MattermostJson.event(text)?.let(onEvent) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = retry()
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = retry()
        })
    }

    private fun retry() {
        onState(false)
        if (closed) return
        val pause = backoffMs(attempt++)
        Thread({ try { Thread.sleep(pause); connect() } catch (_: InterruptedException) { } }, "mm-live-retry").apply { isDaemon = true }.start()
    }

    override fun close() { closed = true; socket?.close(1000, null); socket = null }

    companion object {
        /** 1 s, 2 s, 4 s ... capped at 30 s. */
        fun backoffMs(attempt: Int): Long = minOf(30_000L, 1_000L shl attempt.coerceIn(0, 5))
    }
}
