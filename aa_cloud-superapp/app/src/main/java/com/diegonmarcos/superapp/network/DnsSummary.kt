package com.diegonmarcos.superapp.network

import android.content.Context
import com.diegonmarcos.cloudlib.sysdns.FleetDnsBridge
import com.diegonmarcos.superapp.bgpolicy.BgHost
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.system.AdbReadiness
import org.json.JSONArray

/** #2504 What DNS Local Router > Summary shows that no other subpage has: the ADB state and each declared URL by name and by IP. */
object DnsSummary {

    /** [name], [port] and [tls] are spelled for a public well-known URL; a fleet URL names [service] and [side] instead ([resolveHosts]). */
    data class Url(val label: String, val name: String, val ip: String, val port: Int, val tls: Boolean,
                   val service: String = "", val side: String = "")

    fun parse(a: JSONArray?): List<Url> = (0 until (a?.length() ?: 0)).map { i ->
        val o = a!!.getJSONObject(i)
        Url(o.getString("label"), o.optString("name"), o.getString("ip"), o.optInt("port"), o.optBoolean("tls", false),
            o.optString("service"), o.optString("side"))
            .also { require(DnsReach.isIpLiteral(it.ip)) { "summary url ${it.label}: '${it.ip}' is not an IP literal" } }
    }

    /** Fleet hosts come from the fleet endpoint declaration, never from a literal of this page. An unknown service throws. */
    fun resolveHosts(urls: List<Url>, fleetEndpoints: String): List<Url> {
        val services = FleetEndpointsContract.parseDecl(fleetEndpoints).associateBy { it.id }
        return urls.map { u ->
            if (u.service.isEmpty()) return@map u
            val s = requireNotNull(services[u.service]) { "summary url: no fleet service '${u.service}'" }
            when (u.side) {
                "public" -> u.copy(name = s.publicDomain, port = 443, tls = true)
                "mesh" -> u.copy(name = s.meshDns, port = s.meshPort, tls = s.meshScheme == "https")
                else -> throw IllegalArgumentException("summary url ${u.service}: side '${u.side}' is not public or mesh")
            }.also { require(it.name.isNotEmpty()) { "fleet service '${u.service}' declares no ${u.side} host" } }
        }
    }

    /** "on" = a command came back over the channel; "armed" = the owner reports a channel that did not answer; "off" = none. */
    fun adbState(armed: Boolean, reply: String?): String = when {
        !armed -> "off"
        reply?.contains("uid=") == true -> "on"
        else -> "armed"
    }

    /** A real round trip (`id` over the ADB channel), off the main thread. */
    fun adbText(ctx: Context): String {
        val s = AdbReadiness.check(ctx, fresh = true)
        val reply = if (s.usable) runCatching { BgHost.shell(ctx)?.exec("id") }.getOrNull() else null
        return when (val state = adbState(s.usable, reply)) {
            "on" -> "ADB on (${s.via}): ${reply?.trim()?.substringBefore(' ')}"
            "armed" -> "ADB $state (${s.via}), but a command did not come back"
            else -> "ADB $state" + (if (s.why.isBlank()) "" else ": ${s.why}")
        }
    }

    fun block(u: Url, byName: String, byIp: String): String = "${u.label} · ${u.name}:${u.port}\n  by name: $byName\n  by IP:   $byIp"

    private fun connect(u: Url, ip: String, timeoutMs: Int): String {
        val r = DnsReach.probe(DnsReach.Target(u.name, u.label, ip, u.name), DnsReach.Check("summary", if (u.tls) "TLS" else "TCP", u.port, u.tls),
            DnsReach.PATH_VPN, timeoutMs, emptyList(), null)
        return if (r.reachable) "✓ $ip ${r.check.label} ${r.latencyMs} ms" else "✗ $ip ${r.error}"
    }

    /** Each URL resolved through the fleet DNS bridge and connected, then connected at its declared address. Off the main thread. */
    fun resolution(urls: List<Url>, timeoutMs: Int): String = urls.joinToString("\n\n") { u ->
        val byName = runCatching { FleetDnsBridge.resolve(u.name) }.fold(
            { a -> a.firstOrNull()?.hostAddress?.let { connect(u, it.substringBefore('%'), timeoutMs) + " via ${FleetDnsBridge.lastRoute}" } ?: "✗ no address" },
            { e -> "✗ does not resolve: ${e.message ?: e.javaClass.simpleName}" })
        block(u, byName, connect(u, u.ip, timeoutMs))
    }.ifEmpty { "no URL declared (ui.dns.summary_urls)" }
}
