package com.diegonmarcos.cloudc3.pages

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** #2248 what this phone measures itself: its row of the path matrix and the hop-by-hop trace of one public name. */
object HealthNetProbe {
    private const val TIMEOUT_MS = 4_000
    private const val SSH_PORT = 22

    private fun <T> timed(block: () -> T): Pair<Result<T>, Long> {
        val start = System.nanoTime()
        val r = runCatching(block)
        return r to (System.nanoTime() - start) / 1_000_000
    }

    private fun connect(host: String, port: Int) = Socket().use { it.connect(InetSocketAddress(host, port), TIMEOUT_MS) }

    /** This phone as a source: a TCP connect to every VM's mesh address (IPv4; the phone holds no declared IPv6 of them) and one request to the public edge. */
    suspend fun phoneSource(vms: List<FleetModel.Vm>, publicUrl: String): HealthHeadroom.Source = coroutineScope {
        val hits = vms.mapNotNull { vm -> vm.wgIp?.let { vm.id to it } }.map { (id, ip) ->
            async(Dispatchers.IO) {
                val (r, ms) = timed { connect(ip, SSH_PORT) }
                HealthHeadroom.Hit(id, "v4", if (r.isSuccess) 0.0 else 100.0, if (r.isSuccess) ms.toDouble() else null)
            }
        }.awaitAll()
        val (status, ms) = withContext(Dispatchers.IO) {
            timed {
                (URL(publicUrl).openConnection() as HttpURLConnection).run {
                    connectTimeout = TIMEOUT_MS; readTimeout = TIMEOUT_MS; instanceFollowRedirects = false
                    try { responseCode } finally { disconnect() }
                }
            }
        }
        HealthHeadroom.Source("this phone", true, hits, ms.toDouble(), status.getOrDefault(0), null, null)
    }

    private fun why(t: Throwable?) = listOfNotNull(t?.javaClass?.simpleName, t?.message).joinToString(": ").take(160)

    /** DNS, TCP 443, TLS (certificate and name), then the HTTP answer as the edge's hop to the mesh and the service. Every hop after a failure is not reached. */
    suspend fun trace(host: String): List<HealthHeadroom.Hop> = withContext(Dispatchers.IO) {
        val names = HealthHeadroom.HOPS
        val hops = mutableListOf<HealthHeadroom.Hop>()
        val (dns, dnsMs) = timed { InetAddress.getAllByName(host) }
        hops += HealthHeadroom.Hop(names[0], dns.fold({ a -> a.joinToString(", ") { it.hostAddress.orEmpty() } }, { why(it) }), dnsMs, dns.isSuccess)
        val address = dns.getOrNull()?.firstOrNull()?.hostAddress
        if (address != null) {
            val (tcp, tcpMs) = timed { connect(address, 443) }
            hops += HealthHeadroom.Hop(names[1], tcp.fold({ "connected to $address" }, { why(it) }), tcpMs, tcp.isSuccess)
            if (tcp.isSuccess) {
                val (tls, tlsMs) = timed {
                    val raw = Socket()
                    raw.connect(InetSocketAddress(address, 443), TIMEOUT_MS)
                    raw.soTimeout = TIMEOUT_MS
                    ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true) as SSLSocket).use { s ->
                        s.startHandshake()
                        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) error("the certificate is not for $host")
                        s.session.protocol
                    }
                }
                hops += HealthHeadroom.Hop(names[2], tls.fold({ "certificate valid, $it" }, { why(it) }), tlsMs, tls.isSuccess)
                if (tls.isSuccess) {
                    val (http, httpMs) = timed {
                        (URL("https://$host/").openConnection() as HttpURLConnection).run {
                            connectTimeout = TIMEOUT_MS; readTimeout = TIMEOUT_MS; instanceFollowRedirects = false
                            try { responseCode } finally { disconnect() }
                        }
                    }
                    hops += HealthHeadroom.httpHops(http.getOrNull(), why(http.exceptionOrNull()), httpMs)
                }
            }
        }
        val all = hops + names.drop(hops.size).map { HealthHeadroom.Hop(it, "not reached", null, null) }
        HealthHeadroom.cutAfterFailure(all)
    }
}
