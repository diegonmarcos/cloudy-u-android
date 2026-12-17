package org.fossify.phone.sim

import android.content.Context
import android.net.Uri
import android.os.Bundle

/**
 * Where a SIM's PIN and PUK live: the Cloud Account vault, never this app's prefs, never a log. [get] null = the vault is not
 * reachable (Cloud Account missing or the grant not given); "" = reachable, nothing stored.
 */
interface SimSecretVault {
    fun get(key: String, field: String): String?
    fun put(key: String, field: String, value: String): Boolean
}

/**
 * Cloud Account's accountdata provider, methods declared in assets/sim-fields.json::vault (the provider side is
 * libs:account AccountData.Provider). arg = "<key>.<field>"; the value travels in the extras bundle and is never echoed.
 */
class AccountSimSecretVault(context: Context, private val decl: SimVaultDecl) : SimSecretVault {
    private val resolver = context.applicationContext.contentResolver

    private fun call(method: String, arg: String, extras: Bundle?): Bundle? =
        // #2159 the SuperApp's account door first (new authority), Cloud Account's as the fallback
        AUTHORITIES.firstNotNullOfOrNull { a -> runCatching { resolver.call(Uri.parse("content://$a"), method, arg, extras) }.getOrNull()?.takeIf { it.getBoolean(KEY_OK) } }

    override fun get(key: String, field: String): String? = call(decl.get, "$key.$field", null)?.let { it.getString(KEY_VALUE).orEmpty() }

    override fun put(key: String, field: String, value: String): Boolean =
        call(decl.put, "$key.$field", Bundle().apply { putString(KEY_VALUE, value) }) != null

    companion object {
        const val AUTHORITY = "com.diegonmarcos.cloudaccount.accountdata"
        /** #2159 the SuperApp serves the same door under its own authority; asked first, [AUTHORITY] (Cloud Account) is the fallback. */
        const val NEW_AUTHORITY = "com.diegonmarcos.superapp.accountdata"
        val AUTHORITIES = listOf(NEW_AUTHORITY, AUTHORITY)
        const val KEY_OK = "ok"
        const val KEY_VALUE = "value"
    }
}

/**
 * #2102 the vault grant `sim.secrets`, asked from Cloud Dialer's OWN Configs > Perms page: Cloud Account serves it in the background through its
 * accountdata provider (grant_state / grant_self, self-serve for this package only) and no screen of Cloud Account is ever opened.
 */
object SimGrant {
    const val GRANT = "sim.secrets"
    /** The row id on the Perms page (an `extra` row of libs:perms AppPermsSection). */
    const val ROW_ID = "vault:sim.secrets"
    const val METHOD_STATE = "grant_state"
    const val METHOD_SELF = "grant_self"
    const val KEY_HELD = "held"

    private fun call(ctx: Context, method: String): Bundle? =
        AccountSimSecretVault.AUTHORITIES.firstNotNullOfOrNull { a ->
            runCatching { ctx.applicationContext.contentResolver.call(Uri.parse("content://$a"), method, GRANT, null) }
                .getOrNull()?.takeIf { it.getBoolean(AccountSimSecretVault.KEY_OK) }
        }

    /** true = held, false = not held, null = Cloud Account did not answer (missing, or not fleet-signed). BLOCKS: call off the main thread. */
    fun held(ctx: Context): Boolean? = call(ctx, METHOD_STATE)?.getBoolean(KEY_HELD)

    /** Asks for the grant in the background; the answer is the state after the call. BLOCKS: call off the main thread. */
    fun request(ctx: Context): Boolean? = call(ctx, METHOD_SELF)?.getBoolean(KEY_HELD)
}
