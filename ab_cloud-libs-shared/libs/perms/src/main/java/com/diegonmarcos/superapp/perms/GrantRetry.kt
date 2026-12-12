package com.diegonmarcos.superapp.perms

import android.content.Context

/**
 * #2104 IN-CONTEXT GRANT REQUEST: where a feature needs a vault grant that is missing, the app asks right there, like a runtime
 * permission: the call is run; when Cloud Account answers "no grant", the grant is asked once per process in the background
 * (grant_self, no screen, only for a grant the app's own declaration names) and the call is run again. The grant's row on the
 * app's own Configs > Perms page stays the place to see and re-ask it.
 */
object GrantRetry {
    private val asked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Cloud Account's refusal text for a grant the caller does not hold ("no grant for <package>"). */
    fun isNoGrant(error: String?): Boolean = error?.startsWith("no grant") == true

    /** Pure core (GrantRetryTest): [ask] runs at most once per [key]; the call runs again only when the ask held the grant. */
    internal fun <T> ensureWith(key: String, call: () -> T, refused: (T) -> Boolean, ask: () -> Boolean, seen: MutableSet<String> = asked): T {
        val first = call()
        if (!refused(first) || !seen.add(key)) return first
        return if (ask()) call() else first
    }

    /** Runs [call]; on a "no grant" answer asks [grant] once per process and runs [call] again. Blocking: call off the main thread. */
    fun <T> ensure(ctx: Context, grant: String, call: () -> T, refused: (T) -> Boolean): T =
        ensureWith(ctx.packageName + ":" + grant, call, refused, { VaultGrants.request(ctx, grant) == VaultGrants.State.HELD })

    /** The same for a provider Bundle answer ({ok, error}). */
    fun ensureBundle(ctx: Context, grant: String, call: () -> android.os.Bundle?): android.os.Bundle? =
        ensure(ctx, grant, call) { b -> b != null && !b.getBoolean(VaultGrants.KEY_OK) && isNoGrant(b.getString(VaultGrants.KEY_ERROR)) }
}
