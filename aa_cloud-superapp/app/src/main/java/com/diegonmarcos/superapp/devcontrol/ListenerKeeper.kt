package com.diegonmarcos.superapp.devcontrol

import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * #2383 Keeps one listener up. A failed bind (port still held) or a died accept loop is retried with backoff, a silent client is cut off
 * after [clientTimeoutMs] so it cannot hold the single accept thread, and a health self-check closes a listener that stops answering so
 * that it is opened again. Pure java.net: compiled and mutated by 1_cicd/src/scripts/test/debug-gateway-keeper.test.sh.
 */
class ListenerKeeper(
    private val open: () -> ServerSocket,
    /** Handles one connection on the accept thread; it owns closing the socket. */
    private val serve: (Socket) -> Unit,
    private val log: (String) -> Unit = {},
    private val clientTimeoutMs: Int = 10_000,
    private val checkEveryMs: Long = 30_000,
    private val probeTimeoutMs: Int = 15_000,
    private val firstBackoffMs: Long = 1_000,
    private val maxBackoffMs: Long = 30_000,
) {
    @Volatile private var running = false
    @Volatile var server: ServerSocket? = null; private set
    /** How often the listener was opened again after the first time. */
    @Volatile var restarts = 0; private set
    @Volatile var lastError = ""; private set
    /** Bound, or not yet failed: true right after [start], false once a bind or the loop failed and until it is back. */
    val up: Boolean get() = running && (server != null || lastError.isEmpty())
    private var threads = emptyList<Thread>()

    fun start() {
        if (running) return
        running = true
        threads = listOf(Thread(::accept, "DevControl"), Thread(::watch, "DevControl-check")).onEach { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        threads.forEach { it.interrupt() }
    }

    private fun accept() {
        var backoff = firstBackoffMs
        var opened = false
        while (running) {
            try {
                val s = open()
                server = s
                if (!running) { s.close(); break }
                if (opened) restarts++
                opened = true
                log("listening on ${s.localSocketAddress}")
                while (running) {
                    val c = s.accept()
                    backoff = firstBackoffMs
                    runCatching { c.soTimeout = clientTimeoutMs; serve(c) }.onFailure { log("handle: $it") }
                }
            } catch (t: Throwable) {
                if (!running) break
                lastError = t.toString()
                log("listener down, retry in $backoff ms: $t")
            }
            runCatching { server?.close() }
            server = null
            try { Thread.sleep(backoff) } catch (e: InterruptedException) { break }
            backoff = (backoff * 2).coerceAtMost(maxBackoffMs)
        }
    }

    /** Two checks in a row without an answer close the listener; [accept] then opens a new one. */
    private fun watch() {
        var misses = 0
        while (running) {
            try { Thread.sleep(checkEveryMs) } catch (e: InterruptedException) { break }
            val s = server ?: continue
            misses = if (answers(s)) 0 else misses + 1
            if (misses >= 2) {
                misses = 0
                lastError = "health check: no answer"
                log(lastError)
                runCatching { s.close() }
            }
        }
    }

    private fun answers(s: ServerSocket): Boolean = runCatching {
        Socket().use { c ->
            c.connect(InetSocketAddress(s.inetAddress, s.localPort), probeTimeoutMs)
            c.soTimeout = probeTimeoutMs
            c.getOutputStream().write("GET /ping HTTP/1.1\r\n\r\n".toByteArray())
            c.getInputStream().read() == 'H'.code
        }
    }.getOrDefault(false)
}
