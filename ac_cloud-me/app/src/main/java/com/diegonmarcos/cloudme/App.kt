package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.accountui.AccountUiHost
import com.diegonmarcos.superapp.profile.AccountHost
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.profile.VaultMigration
import com.diegonmarcos.superapp.settings.AccountVault

/**
 * #2091 P3 Cloud Me hosts libs:account (the credential stores, the sync engine and the Devices pages are its own; the pages are
 * `libs:account`'s, the same code Cloud Account and the SuperApp host). What a host supplies, once: where the library's links go.
 * The library's BuildConfig declarations (forges, vault, runbook, perms verbs) come from build.json::ui.account, not from here.
 * This app OWNS the data after the migration (VaultMigration), so the read-through to another host stays off; Cloud Account is the one that reads through.
 * The credential stores (App credentials, provider tokens, fleet keys, grants) are taken from Cloud Account at start, in the background, verified and idempotent.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AccountHost.route = { activity, route -> (activity as? MainActivity)?.let { it.onTarget(route); true } ?: false }
        AccountHost.readThrough = false
        // A credential filed in THIS app's store answers the shared pages (Repos, the repo viewer) before Cloud Account is asked.
        AccountUiHost.current = object : AccountUiHost {
            override fun appCredential(ctx: Context, id: String): String? =
                runCatching { AppCredentialsStore.get(AccountVault(ctx), id) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        kotlin.concurrent.thread(name = "vault-migration") {
            runCatching { VaultMigration.run(this) }.onFailure { Log.w("CloudMe", "credential migration failed: ${it.javaClass.simpleName}") }
        }
    }
}
