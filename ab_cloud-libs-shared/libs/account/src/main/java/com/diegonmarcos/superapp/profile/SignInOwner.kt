package com.diegonmarcos.superapp.profile

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.diegonmarcos.superapp.fleetendpoints.SignInContract
import com.diegonmarcos.superapp.settings.AccountVault

/**
 * #1693 / #2091 ONE APP STARTS A SIGN-IN: Cloud Me (the OWNER, [SignInContract.OWNER_PACKAGE]; it binds the gh engine, hosts the sign-in pages and holds
 * the sessions). libs:account draws the same Connect / sign-in pages in every host, so each page asks [isOwner] first: in Cloud Me the ways run;
 * in any other host the same tile stays in place (rule 16) but becomes a link ([open]) and its line is the state reported over the fleet IPC ([status]).
 *
 * Cloud Account is the DOOR ([isDoor]): the wire the fleet's grants and callers name is still ITS provider, which answers from Cloud Me ([viaOwner]) and falls
 * back to its own copy when Cloud Me does not answer (the safety net: no session is lost to an unreachable owner). Its own sign-in pages link to Cloud Me, and
 * the flows other apps ask over its provider (the mail OAuth grants) still start in its process: [runsFlows].
 * Nothing here throws: a missing or refusing owner is a sentence on the tile.
 */
object SignInOwner {
    /** Cloud Me: the one host whose pages start a sign-in. */
    fun isOwner(ctx: Context): Boolean = ctx.packageName == SignInContract.OWNER_PACKAGE

    /** Cloud Account: the door of the wire (its provider answers, its OPEN intent forwards to the owner). */
    /** #2159 either host of the doors: Cloud Account (old names) or the SuperApp (new names). */
    fun isDoor(ctx: Context): Boolean = ctx.packageName in com.diegonmarcos.superapp.fleetendpoints.AccountDoors.PACKAGES

    /** The hosts whose process runs a flow another app asked over the wire: the owner, and the door that relays the mail OAuth grants. */
    fun runsFlows(ctx: Context): Boolean = isOwner(ctx) || isDoor(ctx)

    fun ownerInstalled(ctx: Context): Boolean = runCatching { ctx.packageManager.getApplicationInfo(SignInContract.OWNER_PACKAGE, 0).enabled }.getOrDefault(false)

    /** Cloud Me's launcher intent at [target] (its `page:<section>/<page>` grammar). */
    fun ownerIntent(target: String): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(ComponentName(SignInContract.OWNER_PACKAGE, SignInContract.OWNER_ACTIVITY))
        .putExtra(SignInContract.OPEN_EXTRA, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /**
     * Opens the owner at [provider]'s sign-in page; null when it opened, else the reason it could not. Cloud Account opens Cloud Me directly; every other
     * host opens Cloud Account at that page (the door it already sees) and Cloud Account forwards ([forward]).
     */
    fun open(ctx: Context, provider: String): String? {
        if (isDoor(ctx)) {
            if (!ownerInstalled(ctx)) return SignInContract.missing(provider).line
            return runCatching { ctx.startActivity(ownerIntent(SignInContract.ownerTarget(provider))); null }
                .getOrElse { "Cloud Me cannot be opened (${it.javaClass.simpleName})" }
        }
        if (!AccountData.accountInstalled(ctx)) return "Cloud Account is not installed: it opens Cloud Me to sign in"
        val extras = SignInContract.openIntentExtras(provider)
        val intent = Intent(SignInContract.ACTION_OPEN).setPackage(SignInContract.ACCOUNT_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for ((k, v) in extras) intent.putExtra(k, v)
        return runCatching { ctx.startActivity(intent); null }.getOrElse {
            runCatching {
                val launch = ctx.packageManager.getLaunchIntentForPackage(SignInContract.ACCOUNT_PACKAGE)
                    ?: return "Cloud Account cannot be opened (${it.javaClass.simpleName})"
                for ((k, v) in extras) launch.putExtra(k, v)
                ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
            }.getOrElse { e -> "Cloud Account cannot be opened (${e.javaClass.simpleName})" }
        }
    }

    /**
     * Cloud Account's OPEN intent asked for one of the pages Cloud Me took over ([section], [page] are its old place): hand the owner the target
     * and report whether it was opened. False = not a page Cloud Me took over (SignInContract.OWNER_FORWARD), or Cloud Me is not there (the caller then draws its own link rows).
     */
    fun forward(ctx: Context, section: String?, page: String?): Boolean {
        val target = SignInContract.ownerTarget(section, page) ?: SignInContract.forwardTarget(section, page) ?: return false
        if (!ownerInstalled(ctx)) return false
        return runCatching { ctx.startActivity(ownerIntent(target)); true }.getOrDefault(false)
    }

    /** [provider]'s sign-in state: read locally in Cloud Me, asked of Cloud Account everywhere else. Blocking: call off the main thread. */
    fun status(ctx: Context, provider: String): SignInContract.Status {
        if (isOwner(ctx)) return local(ctx, provider)
        if (isDoor(ctx)) return answer(ctx, provider)
        if (!com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor.installed(ctx)) return SignInContract.missing(provider)
        val r: Bundle? = com.diegonmarcos.superapp.fleetendpoints.android.AccountDoor.call(ctx, SignInContract.METHOD, provider)
        r ?: return SignInContract.Status(provider, SignInContract.State.UNKNOWN, "Cloud Account did not answer: update it or open it once")
        return SignInContract.parse(provider, r.getBoolean(SignInContract.KEY_OK), r.getString(SignInContract.KEY_JSON), r.getString(SignInContract.KEY_ERROR))
    }

    /** The door's answer: what Cloud Me (the owner) reports, else its own copy ([local]) when Cloud Me is not reachable. */
    fun answer(ctx: Context, provider: String): SignInContract.Status = viaOwner(ctx, provider) ?: local(ctx, provider)

    /** Cloud Me's answer over its `vaultstore` door (it answers Cloud Account only); null when it did not answer. */
    fun viaOwner(ctx: Context, provider: String): SignInContract.Status? {
        val r = runCatching {
            ctx.contentResolver.call(Uri.parse("content://${VaultStoreProvider.AUTHORITY}"), VaultStoreProvider.METHOD_SIGNIN_STATUS, provider, null)
        }.getOrNull() ?: return null
        if (!r.getBoolean(AccountData.KEY_OK)) return null
        return SignInContract.parse(provider, true, r.getString(AccountData.KEY_VALUE), null)
    }

    /**
     * The `session` answer of the door: Cloud Me's lease first (it holds the sessions now), Cloud Account's own lease when Cloud Me holds none or is not
     * reachable (a session migrated or not yet migrated is never lost). [allowed] is the caller's signature check, computed by the provider.
     */
    fun session(ctx: Context, provider: String, allowed: Boolean, probe: (String) -> Boolean): SignInContract.Session {
        if (allowed && isDoor(ctx)) viaOwnerSession(ctx, provider)?.let { if (it.usable(System.currentTimeMillis())) return it }
        return SessionLease.answer(provider, allowed, probe)
    }

    fun viaOwnerSession(ctx: Context, provider: String): SignInContract.Session? {
        val r = runCatching {
            ctx.contentResolver.call(Uri.parse("content://${VaultStoreProvider.AUTHORITY}"), VaultStoreProvider.METHOD_SESSION, provider, null)
        }.getOrNull() ?: return null
        if (!r.getBoolean(AccountData.KEY_OK)) return null
        return SignInContract.parseSession(provider, true, r.getString(AccountData.KEY_VALUE), null, System.currentTimeMillis())
    }

    /** #2498 the waiting Matrix session, once: Cloud Me's own, or asked of Cloud Me by the door; "" when none waits. */
    fun matrixSession(ctx: Context): String {
        if (isOwner(ctx)) return MatrixOAuthSessions.take()
        val r = runCatching {
            ctx.contentResolver.call(Uri.parse("content://${VaultStoreProvider.AUTHORITY}"), VaultStoreProvider.METHOD_MATRIX_SESSION, null, null)
        }.getOrNull() ?: return ""
        return if (r.getBoolean(AccountData.KEY_OK)) r.getString(AccountData.KEY_VALUE).orEmpty() else ""
    }

    /** This host's own answer: a forge token it filed, else the last vault fetch and the way that made it. No secret leaves. */
    fun local(ctx: Context, provider: String): SignInContract.Status = runCatching {
        val vault = AccountVault(ctx)
        val who = if (isOwner(ctx)) "Cloud Me" else "Cloud Account"
        if (provider == com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract.PROVIDER) {
            val n = AppCredentialsStore.filled(vault)
            return if (n > 0) SignInContract.Status(provider, SignInContract.State.SIGNED_IN, "$n app credential(s) filed in $who")
            else SignInContract.Status(provider, SignInContract.State.SIGNED_OUT, "no app credential is filed: enter them in Cloud Me > Configs > Profile > Connect > Sign-in > Sign in > App credentials")
        }
        if (provider == com.diegonmarcos.superapp.fleetendpoints.MailAccountsContract.PROVIDER) {
            // fleet mail is "signed in" when the vault declares accounts and at least one has a password Cloud Mail can take
            val n = runCatching { MailAccountsPublisher.build(ctx, vault).accounts }.getOrDefault(emptyList())
            val withPw = n.count { !it.password.isNullOrBlank() }
            return when {
                withPw > 0 -> SignInContract.Status(provider, SignInContract.State.SIGNED_IN, "$withPw mail account(s) in the $who vault, ready for Cloud Mail")
                n.isNotEmpty() -> SignInContract.Status(provider, SignInContract.State.SIGNED_OUT, "${n.size} mail account(s) declared but no password: import the vault in Cloud Me")
                else -> SignInContract.Status(provider, SignInContract.State.SIGNED_OUT, "no mail account in the $who vault: import the vault in Cloud Me")
            }
        }
        val filed = (vault.connection("forge.$provider.token") as? String).orEmpty().isNotBlank()
        val last = ConnectWays.lastFetch(ctx)
        val at = last?.optString("at").orEmpty()
        val line = last?.optString("line").orEmpty()
        val viaThis = last?.optBoolean("ok") == true && (provider == "vault" || line.contains(provider, ignoreCase = true) ||
            (provider == "github" && line.contains(ConnectWays.GH_AUTH_LOGIN)))
        when {
            filed -> SignInContract.Status(provider, SignInContract.State.SIGNED_IN, "signed in in $who (token filed)", at)
            viaThis -> SignInContract.Status(provider, SignInContract.State.SIGNED_IN, "signed in in $who · $line", at)
            else -> SignInContract.Status(provider, SignInContract.State.SIGNED_OUT, "not signed in: sign in in Cloud Me", at)
        }
    }.getOrElse { SignInContract.Status(provider, SignInContract.State.UNKNOWN, "Cloud Account could not read its state (${it.javaClass.simpleName})") }

    /** The provider a Connect way belongs to: its forge, else the way's kind family. */
    fun providerOf(way: ConnectWays.Way): String = way.forge ?: when (way.kind) {
        ConnectWays.AUTHELIA_WEB -> "authelia"
        ConnectWays.VAULT_FILE -> "vault"
        else -> way.kind
    }
}
