package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

/**
 * #2140 "Sync now" of an app's Profile: the app really reads each credential Cloud Account declares for it over the provider it already uses, so
 * Cloud Account records the hand-over (fingerprint, time) that Sync and Profile then show. The value is dropped at once: it is neither kept,
 * shown, logged nor returned; only the outcome per id (a sentence from [AccountClient.credential]) comes back.
 */
public object AppProfileSync {
    public fun run(ctx: Context, ids: List<String>): Map<String, String> =
        ids.associateWith { id ->
            val c = AccountClient.credential(ctx, id)
            if (c.present) "synced" else c.line
        }

    public fun declared(p: AppProfileContract.Profile): List<String> = p.declared.ifEmpty { p.creds.map { it.id } }
}
