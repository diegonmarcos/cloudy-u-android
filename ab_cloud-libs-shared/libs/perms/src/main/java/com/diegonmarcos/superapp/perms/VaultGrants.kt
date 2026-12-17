package com.diegonmarcos.superapp.perms

import android.content.Context
import android.net.Uri
import android.os.Bundle

/**
 * #2104 the vault / fleet grants an app holds in Cloud Account, shown and asked on the app's OWN Perms page like any other
 * permission: a row per grant declared in build.json::perms.grants (state, reason, Grant). Nothing opens Cloud Account: the
 * state and the request are two background calls on its provider (no UI), and Cloud Account only grants what the app's own
 * declaration (the app-perms dataset) names. Pure wire constants here so the provider (libs:account) and this client agree.
 */
object VaultGrants {
    const val ACCOUNT_PKG = "com.diegonmarcos.cloudaccount"
    const val AUTHORITY = "$ACCOUNT_PKG.accountdata"
    /** #2159 the SuperApp serves the same door under its own name; asked first, [AUTHORITY] (Cloud Account) is the fallback. */
    const val NEW_AUTHORITY = "com.diegonmarcos.superapp.accountdata"
    const val METHOD_STATE = "grant_state"
    const val METHOD_REQUEST = "grant_self"
    const val KEY_OK = "ok"
    const val KEY_HELD = "held"
    const val KEY_ERROR = "error"
    /** Perms-page row id of a grant: `grant:<id>`. */
    const val ROW_PREFIX = "grant:"

    enum class State { HELD, NOT_HELD, UNAVAILABLE }

    fun rowId(grant: String) = ROW_PREFIX + grant

    private fun call(ctx: Context, method: String, grant: String): Bundle? {
        var first: Bundle? = null
        for (a in listOf(NEW_AUTHORITY, AUTHORITY)) {
            val r = runCatching { ctx.contentResolver.call(Uri.parse("content://$a"), method, grant, null) }.getOrNull() ?: continue
            if (r.getBoolean(KEY_OK)) return r
            if (first == null) first = r
        }
        return first
    }

    /** Whether Cloud Account holds [grant] for this app; UNAVAILABLE when it is not installed or does not answer. */
    fun state(ctx: Context, grant: String): State {
        val r = call(ctx, METHOD_STATE, grant) ?: return State.UNAVAILABLE
        if (!r.getBoolean(KEY_OK)) return State.UNAVAILABLE
        return if (r.getBoolean(KEY_HELD)) State.HELD else State.NOT_HELD
    }

    /** Asks Cloud Account, in the background, to hold [grant] for this app (it checks the app's own declaration). */
    fun request(ctx: Context, grant: String): State {
        val r = call(ctx, METHOD_REQUEST, grant) ?: return State.UNAVAILABLE
        if (!r.getBoolean(KEY_OK)) return State.UNAVAILABLE
        return if (r.getBoolean(KEY_HELD)) State.HELD else State.NOT_HELD
    }

    /** Pure row: HELD = granted, NOT_HELD = missing with a Grant action, UNAVAILABLE = not applicable with the reason. */
    fun item(g: GrantDecl, state: State, highlight: Boolean = false): PermItem = PermItem(
        id = rowId(g.id), title = g.label, reason = g.why.ifBlank { "Vault grant ${g.id}" }, icon = "check", kind = PermItemKind.SPECIAL,
        state = when (state) { State.HELD -> PermState.GRANTED; State.NOT_HELD -> PermState.DENIED; State.UNAVAILABLE -> PermState.NOT_APPLICABLE },
        detail = when (state) {
            State.HELD -> "vault grant ${g.id}: held"
            State.NOT_HELD -> "vault grant ${g.id}: not held yet, Grant asks Cloud Account in the background"
            State.UNAVAILABLE -> "vault grant ${g.id}: Cloud Account is not installed or did not answer, install or update it"
        },
        action = if (state == State.NOT_HELD) PermAction.GRANT else null, highlight = highlight,
    )

    /** The grant rows of this app, live. */
    fun items(ctx: Context, highlight: Set<String> = emptySet()): List<PermItem> =
        AppPerms.decl(ctx).grants.map { g -> item(g, state(ctx, g.id), rowId(g.id) in highlight || g.id in highlight) }

    /** The declared grants Cloud Account does not hold yet (first run asks these, silently). */
    fun missing(ctx: Context): List<GrantDecl> = AppPerms.decl(ctx).grants.filter { state(ctx, it.id) == State.NOT_HELD }

    /** First run and each update: ask every declared grant that is missing and never asked; background, no screen. Returns the ids asked. */
    fun requestMissing(ctx: Context): List<String> {
        val asked = PermAskLog.askedIds(ctx)
        val todo = missing(ctx).filter { rowId(it.id) !in asked }
        todo.forEach { request(ctx, it.id) }
        PermAskLog.markAskedIds(ctx, todo.map { rowId(it.id) })
        return todo.map { it.id }
    }
}
