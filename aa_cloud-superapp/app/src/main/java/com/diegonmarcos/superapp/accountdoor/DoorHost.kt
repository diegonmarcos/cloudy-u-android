package com.diegonmarcos.superapp.accountdoor

import android.app.Application
import android.content.Context
import android.util.Log
import com.diegonmarcos.cloudaccount.autofill.AutofillSotProvider
import com.diegonmarcos.superapp.BuildConfig
import com.diegonmarcos.superapp.profile.AccountHost
import com.diegonmarcos.superapp.profile.DoorMigration
import com.diegonmarcos.superapp.profile.VaultOwnerRouting
import com.diegonmarcos.superapp.settings.AccountVault

/**
 * #2159 What the SuperApp does to host the account doors, in one place: the host settings libs:account reads, the one-time move from
 * Cloud Account ([DoorMigration]) and the grant defaults. Everything here is cheap after the first call and never throws.
 */
object DoorHost {
    private const val TAG = "AccountDoor"
    @Volatile private var configured = false
    @Volatile private var seeded = false

    /** Application.onCreate: the host settings only (no IO). */
    fun configure(app: Application) {
        if (configured) return
        configured = true
        AccountHost.apply {
            // The SuperApp OWNS the door's data here: no read-through to another host for the configs blob.
            readThrough = false
            fleetEndpointsDecl = { String(android.util.Base64.decode(BuildConfig.FLEET_ENDPOINTS_B64, android.util.Base64.DEFAULT)) }
        }
        // When Cloud Account already read through to Cloud Me, this door does too (Cloud Me's vaultstore answers both).
        VaultOwnerRouting.readerPackage = app.packageName
        // The autofill provider moves the old rows over before it serves its first request.
        AutofillSotProvider.beforeServe = { c -> prepare(c) }
    }

    /** Before a provider call is served: the move (once per process while it is not done), then the grant defaults (once). Never throws. */
    @Synchronized
    fun prepare(ctx: Context) {
        runCatching { DoorMigration.ensure(ctx) }.onFailure { Log.w(TAG, "move from Cloud Account failed: ${it.javaClass.simpleName}") }
        if (!seeded) {
            seeded = true
            runCatching { AccountVault.install(ctx) }.onFailure { Log.w(TAG, "vault grants not installed: ${it.javaClass.simpleName}") }
        }
    }

    /** Application.onCreate: the move runs once in the background so "open the SuperApp once" does it without any caller. */
    fun startBackground(app: Application) {
        kotlin.concurrent.thread(name = "account-door-move", isDaemon = true) { prepare(app) }
    }
}
