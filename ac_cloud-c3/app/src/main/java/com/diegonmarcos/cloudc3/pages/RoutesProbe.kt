package com.diegonmarcos.cloudc3.pages

import android.content.Context
import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.cloud.FleetDownLoad
import com.diegonmarcos.cloudc3.pages.ProbeModel.Leg
import com.diegonmarcos.cloudc3.pages.ProbeModel.LegResult
import com.diegonmarcos.cloudc3.pages.ProbeModel.Status
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The on-device prober: DNS through Android's resolver, then ONE HTTP request without following redirects. Any HTTP
 * reply of any status is UP (the gate's 302 / 401 included); a DNS failure, a refused or timed-out connection or a
 * TLS failure is DOWN with the error text. The latency is the whole DNS + request time.
 */
class NetProber(private val context: Context, private val timeoutMs: Int = 4000) : Prober {

    override suspend fun probe(leg: Leg, target: String): LegResult = withContext(Dispatchers.IO) {
        val started = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        fun result(status: Status, dns: String = "", http: Int? = null, error: String = "") =
            LegResult(leg, status, target, dns, http, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - started, error, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs())
        val url = runCatching { URL(target) }.getOrNull() ?: return@withContext result(Status.DOWN, error = "not a URL: $target")
        val dns = try {
            val addrs = InetAddress.getAllByName(url.host)
            addrs.joinToString(", ") { it.hostAddress.orEmpty() }
        } catch (e: java.net.UnknownHostException) {
            return@withContext result(Status.DOWN, dns = "no answer", error = "DNS: ${e.message ?: "unknown host"}")
        } catch (e: Exception) {
            return@withContext result(Status.DOWN, dns = "error", error = "DNS: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs; readTimeout = timeoutMs
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            val code = conn.responseCode
            result(Status.UP, dns = dns, http = code)
        } catch (e: Exception) {
            result(Status.DOWN, dns = dns, error = "${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    override suspend fun containersDown(): Set<String>? = withContext(Dispatchers.IO) {
        val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(context)
        when (val r = runCatching { FleetDownLoad.load(bearer) }.getOrNull()) {
            is FleetDown.Report.Measured -> r.down.values.flatten().map { it.name }.toSet()
            else -> null
        }
    }
}
