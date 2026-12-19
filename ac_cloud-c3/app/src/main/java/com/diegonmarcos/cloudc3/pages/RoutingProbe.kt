package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import com.diegonmarcos.cloudc3.pages.RoutingModel.Raw
import com.diegonmarcos.cloudc3.pages.RoutingModel.Result
import com.diegonmarcos.cloudc3.pages.RoutingModel.Row
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * #2167 The active probe of Network > Routing > Public and > Private: the phone's OWN HTTP client, on the public internet for Public and over the
 * mesh for Private, with no credential of any kind (the rule: a probe carries no token; a gate answers 401 / 403 / a redirect to sign-in and that
 * answer IS the reading). Every declared row is probed, none sampled; the run is bounded in parallelism and per request.
 */
interface RoutingIo {
    /** One request; never throws, the error is in [Raw.error]. [row] gives the scheme: http(s) = GET, tcp = connect only, udp = not probeable. */
    suspend fun probe(row: Row, timeoutMs: Int): Raw
}

object SystemRoutingIo : RoutingIo {
    override suspend fun probe(row: Row, timeoutMs: Int): Raw = withContext(Dispatchers.IO) {
        val started = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        fun elapsed() = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - started
        val proto = row.protocol
        if (proto == "udp") return@withContext Raw(null, ms = 0, error = "udp: no handshake to measure, not probed", tcpOnly = true)
        if (proto == "tcp" || proto == "none" || proto.isBlank()) {
            val host = row.host
            val port = RoutingModel.portOf(row.meshName).toIntOrNull() ?: return@withContext Raw(null, ms = 0, error = "no port declared", tcpOnly = true)
            return@withContext try {
                Socket().use { s -> s.connect(InetSocketAddress(host, port), timeoutMs) }
                Raw(null, ms = elapsed(), tcpOnly = true)
            } catch (e: Exception) {
                Raw(null, ms = elapsed(), error = "${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim(), tcpOnly = true)
            }
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(row.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs; readTimeout = timeoutMs
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "cloud-c3-routing-probe")
            }
            var notAfter: Long? = null
            if (conn is HttpsURLConnection) {
                conn.connect()
                notAfter = (conn.serverCertificates.firstOrNull() as? X509Certificate)?.notAfter?.time
            }
            val code = conn.responseCode
            Raw(code, location = conn.getHeaderField("Location").orEmpty(), tlsNotAfterMs = notAfter, ms = elapsed())
        } catch (e: Exception) {
            Raw(null, ms = elapsed(), error = "${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

/** The results the tables show: observable, timestamped, kept for the process so leaving the page and coming back shows the last run ("as of"). */
class RoutingProbeStore {
    val results = mutableStateMapOf<String, Result>()
    val running = mutableStateOf(false)
    val done = mutableStateOf(0)
    val total = mutableStateOf(0)
    val asOfMs = mutableStateOf(0L)

    /**
     * Probe EVERY row of [rows] with at most [parallelism] requests in flight and [timeoutMs] per request; [done] / [total] are the progress.
     * A result is kept per row key as it arrives, so the table fills while the run goes.
     */
    suspend fun run(rows: List<Row>, io: RoutingIo, parallelism: Int = 12, timeoutMs: Int = 6000, now: () -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock::nowMs) {
        if (running.value) return
        running.value = true
        done.value = 0
        total.value = rows.size
        try {
            coroutineScope {
                val gate = Semaphore(parallelism)
                rows.map { row ->
                    async {
                        val raw = gate.withPermit { io.probe(row, timeoutMs) }
                        results[row.key] = RoutingModel.result(raw, now())
                        done.value = done.value + 1
                    }
                }.awaitAll()
            }
            asOfMs.value = now()
        } finally {
            running.value = false
        }
    }

    /** Re-test one row (the sheet's button). */
    suspend fun retest(row: Row, io: RoutingIo, timeoutMs: Int = 6000, now: () -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock::nowMs) {
        results[row.key] = RoutingModel.result(io.probe(row, timeoutMs), now())
        asOfMs.value = now()
    }

    companion object {
        /** One store per table, process-wide (Public and Private do not share rows). */
        val publicStore = RoutingProbeStore()
        val privateStore = RoutingProbeStore()
        val caddyStore = RoutingProbeStore()
    }
}
