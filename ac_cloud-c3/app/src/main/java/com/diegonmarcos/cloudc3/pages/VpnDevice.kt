package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.diegonmarcos.superapp.devtools.FleetIpc
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #2015 The two on-device readers of the VPN console. [readLink] is what Android reports to THIS app about its networks (a VPN
 * network's addresses, routes and MTU; whether an underlay with internet exists). [readTunnelDns] asks the tunnel app, over the
 * fleet IPC door (libs:devtools FleetIpc, signature permission, no token), for its own DNS report: Cloud C3 does not hold the tunnel,
 * so the DNS in effect and Private DNS are the tunnel app's to say. Each returns the reading, or null and why. No secret is read.
 * [readMeshReport] asks the same door for the tunnel app's READ-ONLY mesh report (the route and its query are the declaration's):
 * one call feeds every row bound to it. The body is never logged; only the keys the declaration lists are kept.
 */
object VpnDevice {

    fun readLink(ctx: Context, nowMs: Long): Pair<VpnFramework.Link?, String> = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null to "Android gave no ConnectivityManager"
        var vpn = false; var underlay = false; var mtu = 0
        val addresses = ArrayList<String>(); val routes = ArrayList<String>()
        @Suppress("DEPRECATION")
        val networks = cm.allNetworks
        for (n in networks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                vpn = true
                val lp = cm.getLinkProperties(n) ?: continue
                for (a in lp.linkAddresses) a.address.hostAddress?.let { addresses += it.substringBefore('%') }
                for (r in lp.routes) r.destination?.let { routes += it.toString() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && lp.mtu > 0) mtu = lp.mtu
            } else if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) underlay = true
        }
        VpnFramework.Link(vpn, underlay, addresses, routes, mtu, nowMs) to ""
    }.getOrElse { null to "${it.javaClass.simpleName}: ${it.message.orEmpty().take(120)}" }

    /** Blocking (one IPC call that probes every known resolver): call off the main thread. */
    fun readTunnelDns(ctx: Context, decl: VpnFramework.Decl, nowMs: Long): Pair<VpnFramework.TunnelDns?, String> {
        if (decl.tunnelPackage.isBlank() || decl.tunnelDnsRoute.isBlank()) return null to "no tunnel app route declared"
        return runCatching {
            if (!FleetIpc.hasDoor(ctx, decl.tunnelPackage)) return null to "the tunnel app (${decl.tunnelPackage}) is not installed or carries no fleet IPC door"
            val r = FleetIpc.call(ctx, decl.tunnelPackage, decl.tunnelDnsRoute, timeoutMs = decl.tunnelTimeoutMs, httpFallback = false)
            if (!r.ok) return null to "the tunnel app answered ${r.status} for ${decl.tunnelDnsRoute}"
            val root = Json.parseToJsonElement(r.body) as? JsonObject ?: return null to "the tunnel app's answer is not a report"
            VpnFramework.parseTunnelDns(root, nowMs)?.let { it to "" } ?: (null to "the tunnel app's answer carries no Android DNS view")
        }.getOrElse { null to "${it.javaClass.simpleName}: ${it.message.orEmpty().take(120)}" }
    }

    /**
     * Blocking (one IPC call; with [pathMtu] the tunnel app also sizes the path with padded queries): call off the main thread.
     * A tunnel app that is not installed, or one that does not know the route yet, is a reason the rows show, never a failure of the page.
     */
    fun readMeshReport(ctx: Context, decl: VpnFramework.Decl, nowMs: Long, pathMtu: Boolean): Pair<VpnFramework.TunnelReport?, String> {
        if (decl.tunnelPackage.isBlank() || decl.report.route.isBlank()) return null to "no mesh report route declared"
        return runCatching {
            if (!FleetIpc.hasDoor(ctx, decl.tunnelPackage)) return null to "the tunnel app (${decl.tunnelPackage}) is not installed or carries no fleet IPC door"
            val reply = FleetIpc.call(ctx, decl.tunnelPackage, decl.report.route, query = VpnFramework.reportQuery(decl, pathMtu), timeoutMs = decl.tunnelTimeoutMs, httpFallback = false)
            VpnFramework.readReportReply(decl, reply.status, reply.body, nowMs, pathMtu)
        }.getOrElse { null to "${it.javaClass.simpleName} while reading the mesh report" }
    }
}
