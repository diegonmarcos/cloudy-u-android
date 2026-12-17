package com.diegonmarcos.superapp.profile

import android.content.Context
import android.net.Uri
import com.diegonmarcos.cloudaccount.autofill.AutofillStore
import com.diegonmarcos.superapp.autofill.AutofillSot
import com.diegonmarcos.superapp.fleetendpoints.AccountDoors
import com.diegonmarcos.superapp.settings.AccountVault
import org.json.JSONObject

/**
 * #2159 THE ACCOUNT DOORS MOVE TO THE SUPERAPP: the one-time, idempotent copy of what Cloud Account's door holds into the SuperApp's own
 * encrypted stores, so the SuperApp's `accountdata` / autofill providers answer exactly what the old ones did:
 *
 *   1. configs, profile and the S/R/L account files ([AccountData.migrate], fills only a store that is empty);
 *   2. the credential vault (connections + per-app grants) through [VaultMigration]'s verified export/take: every entry carries a salted
 *      fingerprint in a manifest, the take is checked against it, a differing value the SuperApp already holds is KEPT, grants are a union.
 *      When Cloud Account already reads through to Cloud Me ([VaultOwnerRouting]) the SuperApp's door does the same from then on;
 *   3. the autofill rows ([AutofillStore.importAllIfEmpty]: never over rows the SuperApp already holds).
 *
 * It runs only in the door host that is not Cloud Account, and again (cheaply) until every step has answered once. No value is ever logged,
 * put in the outcome line or an exception: the outcome is counts and fixed words ([VaultMigration.Audit] is the guard that proves it).
 */
object DoorMigration {
    private const val FILE = "door_migration"
    private const val K_DONE = "done"
    private const val K_LAST = "last"
    private const val TAG = "DoorMigration"

    /** The one line sink; a value never goes through it. The JVM suite swaps it to capture. */
    @Volatile var log: (String) -> Unit = { android.util.Log.i(TAG, it) }

    /** The IPC seam to the OLD door's autofill provider; the JVM suite swaps it. */
    @Volatile var autofillExport: (Context) -> String? = { ctx ->
        runCatching { ctx.contentResolver.call(Uri.parse("content://${AutofillSot.AUTHORITY}"), AutofillSot.METHOD_EXPORT, null, null)?.getString(AutofillSot.KEY_EXPORT_JSON) }.getOrNull()
    }

    /** Whether [ctx] hosts the NEW doors (only that host moves anything in). */
    fun hostsNewDoors(ctx: Context): Boolean = ctx.packageName == AccountDoors.NEW_PACKAGE

    fun done(ctx: Context): Boolean = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(K_DONE, false)
    fun last(ctx: Context): String = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(K_LAST, "") ?: ""

    @Volatile private var triedThisProcess = false

    /** Runs the move at most once per process while it is not done; cheap and safe from any provider call. Returns the outcome line. */
    @Synchronized
    fun ensure(ctx: Context): String {
        if (!hostsNewDoors(ctx)) return "not the door host"
        if (done(ctx)) return "done"
        if (triedThisProcess) return last(ctx)
        triedThisProcess = true
        return run(ctx)
    }

    /** The move itself. [link] reaches the OLD door's `accountdata` provider (a seam for the JVM suite). */
    fun run(ctx: Context, link: VaultMigration.Link = VaultMigration.oldDoorLink(ctx), vault: AccountVault = AccountVault(ctx), salt: String = VaultMigration.newSalt()): String {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        fun say(s: String): String { sp.edit().putString(K_LAST, s).apply(); log(s); return s }
        if (!AccountData.accountInstalled(ctx)) return say("no old door installed: nothing to move")
        val stores = runCatching { AccountData.migrate(ctx) }.getOrElse { return say("configs: ${it.javaClass.simpleName}") }
        val exp = link.call(VaultMigration.METHOD_EXPORT, salt) ?: return say("the old door did not answer the vault export (not updated yet): retried at the next start")
        if (!exp.getBoolean(AccountData.KEY_OK)) return say("the old door refused the vault export: " + exp.getString(AccountData.KEY_ERROR).orEmpty().take(80))
        val payload = runCatching { JSONObject(exp.getString(VaultMigration.KEY_PAYLOAD).orEmpty()) }.getOrNull() ?: return say("the vault export was not a document")
        val rep = VaultMigration.take(vault, payload)
        if (!rep.ok) return say(rep.line)
        if (payload.optBoolean(VaultMigration.KEY_HANDED_OVER)) VaultOwnerRouting.markHandedOver(ctx, rep.digest)
        val rows = autofillExport(ctx) ?: return say("vault moved (${rep.counts}); the old door did not answer the autofill export (not updated yet): retried at the next start")
        val taken = runCatching { AutofillStore(ctx).importAllIfEmpty(rows) }.getOrElse { return say("autofill: ${it.javaClass.simpleName}") }
        sp.edit().putBoolean(K_DONE, true).apply()
        return say("done: vault ${rep.counts}; ${stores.size} store(s) of configs, $taken autofill row(s)")
    }
}
