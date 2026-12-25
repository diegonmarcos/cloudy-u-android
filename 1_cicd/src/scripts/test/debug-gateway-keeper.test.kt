@file:JvmName("KeeperTest")

import com.diegonmarcos.superapp.devcontrol.ListenerKeeper
import com.diegonmarcos.superapp.network.ProbeTimeout
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

private var failed = 0
private fun check(what: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + what); if (!ok) failed++ }

private val loopback = InetAddress.getByName("127.0.0.1")
private fun freePort() = ServerSocket(0, 1, loopback).use { it.localPort }
private fun until(ms: Long, cond: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(20) }
    return cond()
}
private fun ask(port: Int): Boolean = runCatching {
    Socket(loopback, port).use { c ->
        c.soTimeout = 1500
        c.getOutputStream().write("GET /ping HTTP/1.1\r\n\r\n".toByteArray())
        c.getInputStream().read() == 'H'.code
    }
}.getOrDefault(false)
/** Reads the request line, answers it unless [mute]. */
private fun serve(s: Socket, mute: () -> Boolean = { false }) = s.use {
    it.getInputStream().bufferedReader().readLine() ?: return@use
    if (!mute()) it.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
}
private fun keeper(port: Int, opened: (ServerSocket) -> Unit = {}, mute: () -> Boolean = { false }) = ListenerKeeper(
    open = { ServerSocket(port, 4, loopback).also(opened) }, serve = { serve(it, mute) },
    clientTimeoutMs = 300, checkEveryMs = 200, probeTimeoutMs = 300, firstBackoffMs = 50, maxBackoffMs = 100)

fun main() {
    // the port is held at start: the bind is retried until it is free
    var port = freePort()
    val holder = ServerSocket(port, 1, loopback)
    var k = keeper(port).also { it.start() }
    check("a held port is reported", until(2000) { k.lastError.isNotEmpty() } && !k.up)
    holder.close()
    check("a held port is bound once it is free", until(3000) { ask(port) })
    k.stop()
    check("stop closes the listener", until(1000) { !ask(port) })

    // the accept loop dies: opened again
    var last: ServerSocket? = null
    port = freePort()
    k = keeper(port, opened = { last = it }).also { it.start() }
    check("serving", until(2000) { ask(port) })
    last!!.close()
    check("a dead listener is opened again", until(3000) { k.restarts >= 1 && ask(port) })

    // a client that says nothing does not hold the accept thread
    val silent = Socket(loopback, port)
    check("a silent client is cut off", until(3000) { ask(port) })
    silent.close()
    k.stop()

    // bound but answering nothing: the health check opens a new listener
    port = freePort()
    val opens = AtomicInteger()
    k = keeper(port, opened = { opens.incrementAndGet() }, mute = { opens.get() == 1 }).also { it.start() }
    check("a listener that answers nothing is replaced", until(6000) { opens.get() >= 2 } && until(2000) { ask(port) })
    val n = opens.get()
    Thread.sleep(1000)
    check("a healthy listener is left alone", opens.get() == n)
    k.stop()

    // the failover timeout follows the link
    val t = ProbeTimeout(800, 4000, window = 3)
    check("starts at the floor", t.ms == 800)
    t.observe(50); check("a fast link stays at the floor", t.ms == 800)
    t.observe(700); check("three times the slowest answer", t.ms == 2100)
    t.observe(2000); check("never over the ceiling", t.ms == 4000)
    repeat(3) { t.observe(100) }; check("old samples leave the window", t.ms == 800)
    t.observe(null); check("a silent round doubles it", t.ms == 1600)
    repeat(5) { t.observe(null) }; check("silent rounds stop at the ceiling", t.ms == 4000)

    println(if (failed == 0) "PASS" else "$failed failed")
    exitProcess(if (failed == 0) 0 else 1)
}
