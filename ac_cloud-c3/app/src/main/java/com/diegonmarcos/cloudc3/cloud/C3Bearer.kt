package com.diegonmarcos.cloudc3.cloud

import android.content.Context
import android.net.Uri
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs

/**
 * #2210 THE fleet bearer of Cloud C3 (the public c3-pvt route is behind forward_auth: no bearer, NO_TOKEN). The Dagu sign-in this app stored comes first; when there is none, the fleet's own
 * `fleet.bearer` secret behind the grant the owner gives this package (Cloud Account's door, then the SuperApp's), requested through libs:perms GrantRetry when it is missing, the pattern
 * Cloud Mail and Cloud Search use. Never stored, logged or echoed here. "" = no sign-in anywhere.
 */
object C3Bearer {
    private const val ACCOUNT_AUTHORITY = "com.diegonmarcos.cloudaccount.accountdata"
    private const val NEW_ACCOUNT_AUTHORITY = "com.diegonmarcos.superapp.accountdata"
    private const val SUPERAPP_AUTHORITY = "com.diegonmarcos.superapp.fleetbearer"
    const val GRANT = "fleet.bearer"

    /** Tests replace the provider reads. */
    @Volatile var reader: (Context) -> String = { read(it) }

    fun token(ctx: Context): String {
        val own = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")
        return own.ifBlank { reader(ctx) }
    }

    private fun read(ctx: Context): String {
        for (authority in listOf(NEW_ACCOUNT_AUTHORITY, ACCOUNT_AUTHORITY)) {
            val v = com.diegonmarcos.superapp.perms.GrantRetry.ensureBundle(ctx, GRANT) {
                runCatching { ctx.contentResolver.call(Uri.parse("content://$authority"), "secret", GRANT, null) }.getOrNull()
            }?.takeIf { it.getBoolean("ok") }?.getString("value").orEmpty().trim()
            if (v.isNotEmpty()) return v
        }
        // #2496 the pull the fleet transport makes (fleet.endpoints, its bearer behind fleet.bearer), through the Account door that answers
        val pulled = runCatching { com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient.pull(ctx) }.getOrNull()
        (pulled as? com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient.Outcome.Pulled)?.published?.bearer?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching {
            ctx.contentResolver.call(Uri.parse("content://$SUPERAPP_AUTHORITY"), "bearer", null, null)
        }.getOrNull()?.takeIf { it.getBoolean("ok") }?.getString("token").orEmpty().trim()
    }
}
