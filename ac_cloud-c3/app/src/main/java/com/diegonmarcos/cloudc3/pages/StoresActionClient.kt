package com.diegonmarcos.cloudc3.pages

import android.content.Context
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import com.diegonmarcos.superapp.updater.install.SilentReadiness
import com.diegonmarcos.superapp.updater.install.StoreHandoff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * #2149 P5 The I/O of [StoresActions]: the c3 API's MCP front (c3-store `store.install.request` / `store.rollback.request`), the existing Ship dispatch, the existing
 * container routes and the hand-off to Cloud Store, all mesh first through [OpsClient]. It adds no gate of its own and bypasses none: the answer of each path, its gate
 * decision and its run id, is what the screen shows.
 */
class StoresActionClient(private val ctx: Context) : StoresActions.Backend {
    private fun bearer() = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")

    private suspend fun rpc(tool: String, host: String, item: String, dryRun: Boolean, key: String): StoresActions.Outcome = withContext(Dispatchers.IO) {
        val via = "c3-store $tool"
        when (val r = OpsClient.postJson("/mcp/stores", StoresActions.rpcBody(tool, host, item, dryRun, key), bearer(), via)) {
            is OpsClient.Outcome.Ok -> StoresActions.parseRpc(r.body, dryRun, via) ?: StoresActions.Outcome(false, dryRun, "unreadable answer from /mcp/stores", via = via, errorCode = "rpc_error")
            is OpsClient.Outcome.Failed -> StoresActions.Outcome(false, dryRun, "c3-store is not reachable (${r.kind.name})", via = via, detail = r.message.lineSequence().first().take(200), errorCode = "rpc_error")
        }
    }

    override suspend fun install(host: String, item: String, dryRun: Boolean, key: String) = rpc("store.install.request", host, item, dryRun, key)
    override suspend fun rollback(host: String, item: String, dryRun: Boolean, key: String) = rpc("store.rollback.request", host, item, dryRun, key)

    override suspend fun dispatch(host: String, item: String, dryRun: Boolean): StoresActions.Outcome {
        val via = "Ship dispatch (POST /workflows/dispatch)"
        val plan = "${StoresActions.SHIP_WORKFLOW} on ${StoresActions.SHIP_REPO} with services=$item, vm=$host"
        val gates = listOf("disk headroom, consent, provenance and the newest-wins lane are enforced by the workflow when the run starts")
        if (dryRun) return StoresActions.Outcome(true, true, "plan only: this path has no server-side dry run, nothing was sent", gates, plan, via = via)
        val out = withContext(Dispatchers.IO) { OpsClient.dispatchShip(StoresActions.dispatchBody(host, item), "ship $item on $host", bearer()) }
        if (out is OpsClient.Outcome.Failed) return StoresActions.Outcome(false, false, "dispatch failed (${out.kind.name})", gates, plan, via = via, detail = out.message.lineSequence().first().take(200))
        // the dispatch answers no run id: read the newest Ship run a few seconds later (matched by recency, not by id)
        delay(4_000)
        val run = when (val r = ApiFleetLive(ctx.applicationContext).get("/ship/progress?limit=1")) {
            is FleetLive.Result.Body -> ShipProgress.parse(r.text)?.runs?.firstOrNull()
            is FleetLive.Result.Failed -> null
        }
        return StoresActions.Outcome(true, false, "dispatched; the workflow's own gates now decide", gates, plan, run?.id, run?.url ?: "https://github.com/${StoresActions.SHIP_REPO}/actions/workflows/${StoresActions.SHIP_WORKFLOW}", via,
            if (run != null) "run id is the newest Ship run (#${run.number}), matched by recency" else "the run list could not be read yet")
    }

    /** Stop / Start: the existing container routes. No server-side dry run exists, so a dry run is the plan only. */
    suspend fun container(r: StoresActions.Request, dryRun: Boolean): StoresActions.Outcome {
        val action = if (r.kind == StoresActions.Kind.STOP) "stop" else "start"
        val via = "POST /vms/${r.hostId}/containers/${r.item}/$action"
        if (dryRun) return StoresActions.Outcome(true, true, "plan only: this path has no server-side dry run, nothing was sent", plan = StoresActions.plan(r).sends, via = via)
        return withContext(Dispatchers.IO) {
            when (val o = OpsClient.container(r.hostId, r.item, action, bearer())) {
                is OpsClient.Outcome.Ok -> StoresActions.Outcome(true, false, "$action accepted by the API", via = via, detail = o.message.lineSequence().drop(1).joinToString(" ").take(200))
                is OpsClient.Outcome.Failed -> StoresActions.Outcome(false, false, "$action failed (${o.kind.name})", via = via, detail = o.message.lineSequence().first().take(200))
            }
        }
    }

    /** Install via Cloud Store: the hand-off intent. A dry run only checks that Cloud Store is installed and names the intent. */
    fun handOff(r: StoresActions.Request, dryRun: Boolean): StoresActions.Outcome {
        val pkg = r.pkg
        val via = "intent com.diegonmarcos.cloudstore.OPEN (install_pkg)"
        if (pkg.isBlank()) return StoresActions.Outcome(false, dryRun, "no package is known for ${r.item}", via = via)
        if (!SilentReadiness.storeInstalled(ctx)) return StoresActions.Outcome(false, dryRun, "Cloud Store is not installed on this phone: nothing can be handed to it", via = via)
        if (dryRun) return StoresActions.Outcome(true, true, "Cloud Store is installed; it would be opened to install $pkg", plan = StoresActions.plan(r).sends, via = via)
        val opened = runCatching { ctx.startActivity(StoreHandoff.intent(ctx.packageName, pkg)); true }.getOrDefault(false)
        return if (opened) StoresActions.Outcome(true, false, "handed to Cloud Store: it queues the install and shows its Cloud page", via = via)
        else StoresActions.Outcome(false, false, "Cloud Store refused to open", via = via)
    }

    /** The one entry the screen calls. */
    suspend fun run(r: StoresActions.Request, dryRun: Boolean): StoresActions.Outcome = when (r.kind) {
        StoresActions.Kind.STOP, StoresActions.Kind.START -> container(r, dryRun)
        StoresActions.Kind.INSTALL_VIA_STORE -> handOff(r, dryRun)
        else -> StoresActions.run(r, dryRun, this, "c3-${r.kind.id}-${r.hostId}-${r.item}-${System.currentTimeMillis() / 1000}")
    }
}
