package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * #2011 The VPN probe suite: udp, dns, pinned, doh, relay, cloudflare, each measured for real with its own time. [Io] is the seam the
 * JVM suite fakes; [SystemIo] is the phone's real network. A probe that cannot run says so (ok = null), it never reports a guess.
 * No secret is read: only public hosts, resolver IPs and the TLS certificate chain the OS already validates.
 */
object VpnProbes {

    interface Io {
        fun resolve(name: String): List<String>
        fun tcp(host: String, port: Int, timeoutMs: Int)
        /** TLS handshake with SNI [host] validated by the platform trust store; returns the certificate subject and expiry. */
        fun tls(host: String, port: Int, timeoutMs: Int): String
        /** HTTPS GET body (first 4 KB). */
        fun https(url: String, accept: String, timeoutMs: Int): String
    }

    val IDS = listOf("udp", "dns", "pinned", "doh", "relay", "cloudflare")

    /** The hub's public IP, from the declared mesh: the node that runs the wstunnel server (pinned and relay target). */
    fun hubIp(mesh: JsonObject): String =
        (mesh["nodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { (it["wstunnel_server"] as? JsonPrimitive)?.contentOrNull == "true" }
            ?.let { (it["public_ip"] as? JsonPrimitive)?.contentOrNull }.orEmpty()

    /** `key=value` lines of Cloudflare's /cdn-cgi/trace. */
    fun parseTrace(body: String): Map<String, String> =
        body.lineSequence().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1).trim() } }.toMap()

    fun run(id: String, mesh: JsonObject, wg: List<NetLive.WgVm>?, cfg: VpnModel.Cfg, io: Io, now: () -> Long = System::nanoTime): VpnModel.Probe {
        val t0 = now()
        fun ms() = (now() - t0) / 1_000_000
        fun fail(e: Throwable) = VpnModel.Probe(id, false, ms(), (e.message ?: e::class.java.simpleName).take(120))
        fun skip(why: String) = VpnModel.Probe(id, null, 0, why)
        return try {
            when (id) {
                "udp" -> {
                    if (wg == null) return skip("not read: the API's wireguard read failed")
                    val fresh = VpnModel.peers(mesh, wg, cfg).filter { it.tier == VpnModel.DIRECT && it.fresh }
                    VpnModel.Probe(id, fresh.isNotEmpty(), 0, if (fresh.isEmpty()) "no fresh UDP handshake" else "${fresh.size} peers, newest ${fresh.minOf { it.ageS ?: 0 }}s ago")
                }
                "dns" -> {
                    if (cfg.dnsName.isBlank()) return skip("no dns_name declared")
                    val a = io.resolve(cfg.dnsName); VpnModel.Probe(id, a.isNotEmpty(), ms(), "${cfg.dnsName} -> ${a.joinToString(",")}")
                }
                "pinned" -> {
                    val ip = hubIp(mesh); if (ip.isBlank()) return skip("hub public IP not declared")
                    io.tcp(ip, 443, cfg.timeoutMs); VpnModel.Probe(id, true, ms(), "TCP $ip:443 connected, no DNS")
                }
                "doh" -> {
                    if (cfg.dohUrl.isBlank()) return skip("no doh_url declared")
                    val b = io.https(cfg.dohUrl, "application/dns-json", cfg.timeoutMs)
                    VpnModel.Probe(id, b.contains("\"Answer\""), ms(), if (b.contains("\"Answer\"")) "resolved over HTTPS by IP" else "no answer in the DoH reply")
                }
                "relay" -> {
                    if (cfg.relayHost.isBlank()) return skip("no relay_host declared")
                    val c = io.tls(cfg.relayHost, 443, cfg.timeoutMs); VpnModel.Probe(id, true, ms(), "TLS-443 ${cfg.relayHost}: $c")
                }
                "cloudflare" -> {
                    if (cfg.cloudflareTrace.isBlank()) return skip("no cloudflare_trace declared")
                    val t = parseTrace(io.https(cfg.cloudflareTrace, "text/plain", cfg.timeoutMs))
                    val gw = t["gateway"] == "on"
                    VpnModel.Probe(id, gw, ms(), when {
                        gw -> "Zero Trust Gateway on (warp=${t["warp"].orEmpty()})"
                        t["warp"] == "on" -> "consumer WARP only: gateway=off, this device is not enrolled in Cloudflare One"
                        else -> "gateway=off: this device is not enrolled in Cloudflare One"
                    })
                }
                else -> skip("unknown probe")
            }
        } catch (e: Exception) { fail(e) }
    }

    object SystemIo : Io {
        override fun resolve(name: String): List<String> = InetAddress.getAllByName(name).mapNotNull { it.hostAddress }
        override fun tcp(host: String, port: Int, timeoutMs: Int) { Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) } }
        override fun tls(host: String, port: Int, timeoutMs: Int): String {
            val raw = Socket(); raw.connect(InetSocketAddress(host, port), timeoutMs); raw.soTimeout = timeoutMs
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
            return s.use {
                it.startHandshake()
                val cert = it.session.peerCertificates.firstOrNull() as? java.security.cert.X509Certificate
                "trusted, " + (cert?.let { c -> "expires ${c.notAfter}" } ?: "no certificate")
            }
        }
        override fun https(url: String, accept: String, timeoutMs: Int): String {
            val c = URL(url).openConnection() as HttpsURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.setRequestProperty("Accept", accept)
            return c.inputStream.use { s -> String(s.readBytes()).take(4096) }
        }
    }
}
