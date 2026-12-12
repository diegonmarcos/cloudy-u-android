package com.diegonmarcos.cloudaccount.alerts

import android.content.Context
import com.diegonmarcos.cloudaccount.alerts.AlertOutbox.Outcome
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.fleetendpoints.FleetHttp
import com.diegonmarcos.superapp.profile.FleetEndpointsRuntime
import org.json.JSONObject
import java.io.File

/**
 * #2091 P9 THE TRANSPORT of the alert outbox: the client that drains [AlertOutbox] to POST /fleet/alert on c3-public-api. The route's host is the
 * declared fleet service (AlertDecl.service, from build.json::fleet_endpoints): the request is made on its PUBLIC url and the fleet transport
 * (libs:fleet-endpoints, registered at start by FleetEndpointsRuntime) routes it MESH FIRST and falls back to the public host with the fleet
 * bearer, which it adds on that exact origin only. Nothing here reads, stores or logs the bearer or any body. Pure rules: [outcome], [target].
 */
object AlertTransport {
    const val DEFAULT_RETRY_S = 60L

    /** How the answer maps onto the outbox: 202 or a 200 deduped = the owner has it; 429 waits the server's retry_after; 400 is a report no retry can fix; anything else (401, 5xx, 503 not configured, no answer) tries again later. */
    fun outcome(code: Int, body: String): Outcome = when (code) {
        202, 200 -> Outcome.Sent
        429 -> Outcome.RateLimited(runCatching { JSONObject(body).optLong("retry_after", DEFAULT_RETRY_S) }.getOrDefault(DEFAULT_RETRY_S).takeIf { it > 0 } ?: DEFAULT_RETRY_S)
        400 -> Outcome.Refused
        else -> Outcome.Failed
    }

    /** The URL to POST to, the public url of the declared service plus the declared path, or null when the fleet declares no such service (then nothing is sent). */
    fun target(services: List<FleetEndpointsContract.Service>, decl: AlertOutbox.Decl): String? =
        services.firstOrNull { it.id == decl.service && it.hasPublic }?.let { it.publicUrl().trimEnd('/') + decl.path }

    /** #2080 R3 the same URL from the entries Cloud Account PUBLISHES over IPC (an app that holds no fleet declaration of its own, Cloud Me): the public host, else the mesh one, plus the declared path. */
    fun targetFromEntries(entries: List<FleetEndpointsContract.Entry>, decl: AlertOutbox.Decl): String? =
        entries.firstOrNull { it.service == decl.service }?.let { (it.public.ifEmpty { it.mesh }).trimEnd('/').takeIf { b -> b.isNotEmpty() }?.plus(decl.path) }

    /** BLOCKS. One POST through the fleet transport; every failure is [Outcome.Failed], never an exception. */
    fun send(url: String?, body: String): Outcome {
        if (url == null) return Outcome.Failed
        return runCatching {
            val r = FleetHttp.exchange("POST", url, mapOf("Content-Type" to "application/json"), body, 10_000, 15_000) ?: return Outcome.Failed
            outcome(r.code, r.body)
        }.getOrDefault(Outcome.Failed)
    }
}

/** The outbox file: the queue only (a code, a device id, times), never a credential. */
class AlertFileStore(private val file: File) : AlertOutbox.Store {
    override fun read(): String = runCatching { file.readText() }.getOrDefault("")
    override fun write(text: String) { runCatching { file.parentFile?.mkdirs(); file.writeText(text) } }
}

/** What the app calls: queue a report, and drain the queue while the app is in the foreground (Cloud Account schedules nothing, #1502). */
object AlertDrain {
    const val FILE = "fleet-alert-outbox.json"

    fun box(ctx: Context) = AlertOutbox(AlertDecl.declared, AlertFileStore(File(ctx.filesDir, FILE)))

    /** Queue [code] (one of the closed set) for [device]; false when the code is not in the set. */
    fun report(ctx: Context, code: String, device: String = "", now: Long = System.currentTimeMillis()): Boolean = box(ctx).enqueue(code, device, now)

    /** BLOCKS. Sends every due report; returns how many were sent. [url] defaults to the host's own fleet declaration (Cloud Account); Cloud Me hands the one it read from the published entries. */
    fun run(ctx: Context, now: Long = System.currentTimeMillis(), url: String? = AlertTransport.target(FleetEndpointsRuntime.services(), AlertDecl.declared)): Int =
        box(ctx).drain(now) { _, body -> AlertTransport.send(url, body) }
}
