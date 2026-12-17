package com.diegonmarcos.superapp.fleetendpoints.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.diegonmarcos.superapp.fleetendpoints.AccountDoors

/**
 * #2159 THE ONE CLIENT FOR THE ACCOUNT DOORS. The SuperApp serves them under new names, Cloud Account under the old ones until it is
 * retired: every call asks the NEW door first and the OLD one as the fallback ([AccountDoors.resolve]), so a phone with only one of
 * them, with both (the new one wins) or with neither behaves, and nothing but this file knows the names. Calls BLOCK (a provider
 * call) and never throw.
 */
object AccountDoor {
    /** A reply counts as an answer when the door said ok; a refusal is kept only when no other door answers. */
    private val OK: (Bundle) -> Boolean = { it.getBoolean("ok") }

    fun packageInstalled(ctx: Context, pkg: String): Boolean = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).enabled }.getOrDefault(false)

    /** True when a door host other than this process is installed: the SuperApp (new) or Cloud Account (old). */
    fun installed(ctx: Context): Boolean = AccountDoors.PACKAGES.any { it == ctx.packageName || packageInstalled(ctx, it) }

    /** One call on the `accountdata` provider of the first door that answers ok; null when no door answers at all. */
    fun call(ctx: Context, method: String, arg: String?, extras: Bundle? = null, usable: (Bundle) -> Boolean = OK): Bundle? =
        AccountDoors.resolve(AccountDoors.AUTHORITIES, { a -> ask(ctx, a, method, arg, extras) }, usable)

    /** The same for another authority family (the autofill provider has its own pair). */
    fun callOn(ctx: Context, authorities: List<String>, method: String, arg: String?, extras: Bundle? = null, usable: (Bundle) -> Boolean = OK): Bundle? =
        AccountDoors.resolve(authorities, { a -> ask(ctx, a, method, arg, extras) }, usable)

    private fun ask(ctx: Context, authority: String, method: String, arg: String?, extras: Bundle?): Bundle? {
        // Cloud Account never asks itself (its own provider answers in-process through the same door code).
        if (authority == AccountDoors.OLD_AUTHORITY && ctx.packageName == AccountDoors.OLD_PACKAGE) return null
        return runCatching { ctx.contentResolver.call(Uri.parse("content://$authority"), method, arg, extras) }.getOrNull()
    }

    /** The first (package, action) whose activity resolves, new first; null when no door can take the intent. */
    fun resolveActivity(ctx: Context, newAction: String, oldAction: String, fill: (Intent) -> Unit = {}): Intent? =
        AccountDoors.actionPairs(newAction, oldAction).map { (pkg, action) -> Intent(action).setPackage(pkg).also(fill) }
            .firstOrNull { runCatching { ctx.packageManager.resolveActivity(it, 0) != null }.getOrDefault(false) }

    /** Starts the activity door (new first, old as the fallback). False when neither resolves or the start fails. */
    fun start(ctx: Context, newAction: String, oldAction: String, fill: (Intent) -> Unit = {}): Boolean {
        val i = resolveActivity(ctx, newAction, oldAction, fill) ?: return false
        return runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }
}
