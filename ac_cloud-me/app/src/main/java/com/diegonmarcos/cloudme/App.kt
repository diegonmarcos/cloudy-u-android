package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.superapp.profile.AccountHost

/**
 * #2091 P3 Cloud Me hosts libs:account (the credential stores, the sync engine and the Devices pages are its own; the pages are
 * `libs:account`'s, the same code Cloud Account and the SuperApp host). What a host supplies, once: where the library's links go.
 * The library's BuildConfig declarations (forges, vault, runbook, perms verbs) come from build.json::ui.account, not from here.
 * This app OWNS the data after the migration (VaultMigration), so the read-through to another host stays off; Cloud Account is the one that reads through.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AccountHost.route = { activity, route -> (activity as? MainActivity)?.let { it.onTarget(route); true } ?: false }
        AccountHost.readThrough = false
    }
}
