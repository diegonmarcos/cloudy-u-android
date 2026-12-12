package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.cloudaccount.alerts.AlertDecl
import com.diegonmarcos.cloudaccount.alerts.AlertDrain
import com.diegonmarcos.cloudaccount.alerts.AlertTransport
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.profile.AccountDevice
import com.diegonmarcos.superapp.profile.FleetTokenImport
import com.diegonmarcos.superapp.profile.SyncEngine

/**
 * #2080 R3 (phone side) the owner alerts of Profile > Sync (Drift and Sync now): every state that needs the owner is a code of the CLOSED set
 * ([AlertDecl.declared].codes, the server's own) queued in the persisted outbox ([AlertDrain.report]) and sent to c3-public-api /fleet/alert
 * (mesh first, public + fleet bearer) while the app is on screen. The rules are pure ([rowCodes], [tokenCode], [fetchCode]); nothing here
 * puts a value, a path or a token in a report: a report is a code and the device id.
 */
object SyncAlerts {
    const val BUNDLE_STALE = "bundle_stale"
    const val WRITE_BACK_NEEDED = "write_back_needed"
    const val TOKEN_MISMATCH = "token_mismatch"
    const val SYNC_FAILED = "sync_failed"
    const val DRIVE_UNREACHABLE = "drive_unreachable"
    const val VAULT_UNREADABLE = "vault_unreadable"

    /** The rows' codes: a secret NEWER on the device means the vault bundle is stale (secrets only ever flow repo to device, so the owner must act). */
    fun rowCodes(rows: List<SyncEngine.Row>): List<String> =
        if (rows.any { it.lane == SyncEngine.Lane.SECRETS && it.state == SyncEngine.State.NEWER_ON_DEVICE }) listOf(BUNDLE_STALE) else emptyList()

    /** After Sync now: a secret still off after the push failed to move, and a configs write-back that Cloud Drive refused needs the owner to commit it. */
    fun afterSyncCodes(after: List<SyncEngine.Row>, writeBackRefused: Boolean): List<String> = buildList {
        if (after.any { it.lane == SyncEngine.Lane.SECRETS && it.state != SyncEngine.State.IN_SYNC && it.state != SyncEngine.State.NEWER_ON_DEVICE }) add(SYNC_FAILED)
        if (writeBackRefused) add(WRITE_BACK_NEEDED)
    }

    /** The token filing outcome: a token the vault holds that is unusable (wrong shape) or refused by the store is a mismatch the owner must fix. */
    fun tokenCode(o: FleetTokenImport.Outcome): String? = when (o) {
        FleetTokenImport.Outcome.INVALID, FleetTokenImport.Outcome.REFUSED -> TOKEN_MISMATCH
        else -> null
    }

    /** The failed read of the repo file: Cloud Drive has no repo or its door refused is [DRIVE_UNREACHABLE]; a file that is not the bundle is [VAULT_UNREADABLE]. */
    fun fetchCode(line: String): String? = when {
        !line.startsWith("✗") -> null
        line.contains("holds no repository") || line.contains("the door refused") -> DRIVE_UNREACHABLE
        else -> VAULT_UNREADABLE
    }

    /** Queue [code] for this device. False when the closed set does not hold it. */
    fun report(ctx: Context, code: String): Boolean = AlertDrain.report(ctx, code, runCatching { AccountDevice.id(ctx) }.getOrDefault(""))

    fun reportAll(ctx: Context, codes: List<String>) { codes.forEach { report(ctx, it) } }

    /**
     * BLOCKS (IPC, network): sends every due report. The route comes from the entries Cloud Account publishes (Cloud Me holds no fleet declaration
     * of its own); with no answer the queue stays, and the next Drift or Sync now (or launch) tries again. Returns how many were sent.
     */
    fun drain(ctx: Context): Int = runCatching {
        val pulled = FleetEndpointsClient.pull(ctx) as? FleetEndpointsClient.Outcome.Pulled ?: return 0
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        AlertDrain.run(ctx, url = AlertTransport.targetFromEntries(pulled.published.entries, AlertDecl.declared))
    }.getOrDefault(0)
}
