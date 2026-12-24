package com.diegonmarcos.cloudwebserver

import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * #2156 THE FIVE REAL PROBES behind the notification card's dots. One verdict per service, each from something that really answered,
 * never a stored flag or a neighbour's state:
 *  - Server: the admin HTTP server answers `/__app__/api/power` with 200 and says Server is ON.
 *  - Pages: the Pages routes answer: the drive's `/` (admin port) and the served page `/__diag__` (diagnostics port) both 200.
 *  - API: `/__api__/health` on the diagnostics port answers 200 with `ok`.
 *  - SSHd: a declared sshd door port accepts and sends its `SSH-` banner (listening, not just a process).
 *  - ADB Shell: the ADB owner's echo round trip through the adb shell channel (AdbOwnerSide.readLive roundTrip).
 * Each probe has its own hard timeout and runs on its own thread, so one that hangs (an ADB channel that never answers) is a red dot for
 * that service only and can never hold the card back: this is what the first version got wrong (one blocking pass after the servers
 * started, no timeout, no repeat). A word starts with "up" or says why not ("down: ...").
 */
object CardProbe {
    /** What the probes touch; the Android build uses [Live], the JVM tests a fake. */
    interface Io {
        /** (status, body) of GET http://127.0.0.1:<port><path>, null when nothing answered (refused, timeout). */
        fun get(port: Int, path: String): Pair<Int, String>?
        /** The port accepted and sent an `SSH-` banner. */
        fun sshBanner(port: Int): Boolean
        /** The ADB owner's echo round trip: true / false, null when this build links no ADB channel. */
        fun adbRoundTrip(): Boolean?
        /** #2272 the owner asked for ADB (its keep-alive is on): then a silent channel is a fault even though ADB is off by design. */
        fun adbWanted(): Boolean = false
    }

    const val PORT_ADMIN = 8002
    const val PORT_DIAG = 8003
    /** The sshd doors tried when the sshd route itself does not answer: the app's own sshd (runtime.sshd.port) and the nix-on-droid door. */
    val SSH_FALLBACK = listOf(8025, 8024)
    const val PROBE_TIMEOUT_MS = 8000L

    /** Pure: the five words from the answers. */
    fun server(power: Pair<Int, String>?): String {
        if (power == null) return "down: admin server not answering on :$PORT_ADMIN"
        if (power.first != 200) return "down: admin server answered ${power.first}"
        val on = runCatching { JSONObject(power.second).optBoolean("server") }.getOrDefault(false)
        return if (on) "up" else "down: Server is OFF"
    }

    fun pages(drive: Pair<Int, String>?, diag: Pair<Int, String>?): String = when {
        drive == null -> "down: the drive :$PORT_ADMIN is not answering"
        drive.first != 200 -> "down: the drive answered ${drive.first}"
        diag == null -> "down: the served page :$PORT_DIAG is not answering"
        diag.first != 200 -> "down: the served page answered ${diag.first}"
        else -> "up"
    }

    fun api(health: Pair<Int, String>?): String {
        if (health == null) return "down: no answer on :$PORT_DIAG"
        if (health.first != 200) return "down: health answered ${health.first}"
        val ok = runCatching { JSONObject(health.second).optBoolean("ok") }.getOrDefault(false)
        return if (ok) "up" else "down: health not ok"
    }

    fun sshd(ports: List<Int>, banner: Map<Int, Boolean>): String {
        val up = ports.filter { banner[it] == true }
        return if (up.isNotEmpty()) "up" else "down: no SSH banner on ${ports.joinToString(", ") { ":$it" }}"
    }

    fun adb(roundTrip: Boolean?): String = when (roundTrip) { true -> "up"; false -> "down: no echo round trip"; null -> "down: no ADB channel in this build" }

    /** #2272 build.json::adb_shell.expected as the adb-shell route reports it: "off" and not asked for = off by design, not a fault. */
    fun adbByDesign(route: Pair<Int, String>?, wanted: Boolean): Boolean =
        !wanted && runCatching { JSONObject(route?.second.orEmpty()).optString("expected") == "off" }.getOrDefault(false)

    /** #2272 every door the sshd route lists was switched off on purpose and none answers. */
    fun sshOffByChoice(route: Pair<Int, String>?): Boolean {
        val doors = runCatching { JSONObject(route?.second.orEmpty()).optJSONArray("doors") }.getOrNull() ?: return false
        return doors.length() > 0 && (0 until doors.length()).all { doors.optJSONObject(it)?.optBoolean("switched_off") == true }
    }

    /** Pure: the ports of the sshd route's doors (`doors[].port`), else [SSH_FALLBACK]. */
    fun sshPorts(sshdRoute: Pair<Int, String>?): List<Int> {
        val doors = runCatching { JSONObject(sshdRoute?.second ?: return SSH_FALLBACK).optJSONArray("doors") }.getOrNull() ?: return SSH_FALLBACK
        val ports = (0 until doors.length()).mapNotNull { doors.optJSONObject(it)?.takeIf { d -> d.has("port") && !d.isNull("port") }?.optInt("port")?.takeIf { p -> p > 0 } }
        return ports.ifEmpty { SSH_FALLBACK }
    }

    /**
     * Run the five probes in parallel, each with [timeoutMs]; a probe that throws or times out is that service's red word. Blocking: call
     * off the main thread. Always returns all five keys.
     */
    fun run(io: Io, timeoutMs: Long = PROBE_TIMEOUT_MS): Map<String, String> {
        val pool = Executors.newFixedThreadPool(5) { r -> Thread(r, "c3-card-probe").apply { isDaemon = true } }
        try {
            fun job(why: String, f: () -> String): java.util.concurrent.Future<String> = pool.submit(Callable { runCatching(f).getOrElse { "down: $why failed (${it.javaClass.simpleName})" } })
            val s = job("server probe") { server(io.get(PORT_ADMIN, "/__app__/api/power")) }
            val p = job("pages probe") { pages(io.get(PORT_ADMIN, "/"), io.get(PORT_DIAG, "/__diag__")) }
            val a = job("api probe") { api(io.get(PORT_DIAG, "/__api__/health")) }
            val h = job("sshd probe") {
                val route = io.get(PORT_ADMIN, "/__app__/api/sshd"); val ports = sshPorts(route); val word = sshd(ports, ports.associateWith { io.sshBanner(it) })
                if (word != "up" && sshOffByChoice(route)) "off: SSHD switched off" else word
            }
            val b = job("adb probe") {
                val word = adb(io.adbRoundTrip())
                if (word != "up" && adbByDesign(io.get(PORT_ADMIN, "/__app__/api/adb-shell"), io.adbWanted())) "off: by design" else word
            }
            fun word(f: java.util.concurrent.Future<String>, name: String) = try { f.get(timeoutMs, TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.TimeoutException) { f.cancel(true); "down: $name probe timed out after ${timeoutMs / 1000}s" } catch (e: Exception) { "down: $name probe failed" }
            return linkedMapOf(
                com.diegonmarcos.superapp.core.BackgroundCards.Webserver.SERVER to word(s, "server"),
                com.diegonmarcos.superapp.core.BackgroundCards.Webserver.PAGES to word(p, "pages"),
                com.diegonmarcos.superapp.core.BackgroundCards.Webserver.API to word(a, "api"),
                com.diegonmarcos.superapp.core.BackgroundCards.Webserver.SSHD to word(h, "sshd"),
                com.diegonmarcos.superapp.core.BackgroundCards.Webserver.ADB_SHELL to word(b, "adb"),
            )
        } finally { pool.shutdownNow() }
    }

    /** The real IO: loopback HTTP with short timeouts, a socket banner read, the ADB owner's round trip. */
    class Live(private val ctx: android.content.Context) : Io {
        override fun get(port: Int, path: String): Pair<Int, String>? = try {
            val c = java.net.URL("http://127.0.0.1:$port$path").openConnection() as java.net.HttpURLConnection
            try {
                c.connectTimeout = 1500; c.readTimeout = 4000; c.useCaches = false
                val code = c.responseCode
                code to ((if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().take(65536).toByteArray().toString(Charsets.UTF_8) }.orEmpty())
            } finally { c.disconnect() }
        } catch (e: Exception) { null }

        override fun sshBanner(port: Int): Boolean = try {
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress("127.0.0.1", port), 1500); s.soTimeout = 2500
                val b = ByteArray(4); var n = 0
                while (n < 4) { val r = s.getInputStream().read(b, n, 4 - n); if (r < 0) break; n += r }
                n == 4 && String(b, Charsets.US_ASCII) == "SSH-"
            }
        } catch (e: Exception) { false }

        override fun adbRoundTrip(): Boolean? = runCatching { com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide.readLive(ctx) }.getOrNull()?.takeIf { it.owner }?.roundTrip
        override fun adbWanted(): Boolean = runCatching { com.diegonmarcos.cloudwebserver.owner.AdbOwnerSide.readLive(ctx).let { it.keepAlive == true || it.switchOn == true } }.getOrDefault(false)
    }

    /**
     * How long the card waits before the next probe round. The first rounds come fast so the grey start state never lingers; a card with
     * a red dot is looked at again soon (a service that was starting turns green); an all-green card is looked at on a slow cadence.
     */
    fun nextDelayMs(round: Int, allUp: Boolean): Long = when {
        round < 3 -> listOf(1500L, 3000L, 6000L)[round]
        allUp -> 30_000L
        else -> 10_000L
    }

    fun allUp(words: Map<String, String>): Boolean = com.diegonmarcos.superapp.core.BackgroundCards.Webserver.SERVICES.all { words[it]?.let { w -> w.startsWith("up") || w.startsWith("off") } == true }
}
