package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import android.util.Log
import com.diegonmarcos.superapp.accountui.AccountUiHost
import com.diegonmarcos.superapp.devtools.AppDebugServer
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.provider.FleetApiSource
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataHost
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.profile.AccountHost
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.profile.SignInMigration
import com.diegonmarcos.superapp.profile.VaultMigration
import com.diegonmarcos.superapp.settings.AccountVault

/**
 * #2091 P3 Cloud Me hosts libs:account (the credential stores, the sync engine and the Devices pages are its own; the pages are
 * `libs:account`'s, the same code Cloud Account and the SuperApp host). What a host supplies, once: where the library's links go.
 * The library's BuildConfig declarations (forges, vault, runbook, perms verbs) come from build.json::ui.account, not from here.
 * This app OWNS the data after the migration (VaultMigration), so the read-through to another host stays off; Cloud Account is the one that reads through.
 * The credential stores (App credentials, provider tokens, fleet keys, grants) are taken from Cloud Account at start, in the background, verified and idempotent.
 *
 * #2091 phase 4 Cloud Me is the SIGN-IN OWNER: build.json::engines.gh binds the gh engine (libs:account bakes it, SignInOwner.isOwner is true only here), the sign-in pages
 * run here, and the sessions are migrated from Cloud Account with the stores ([SignInMigration]: provider identities and the live Authelia lease, none lost).
 * Cloud Account stays the door of the fleet wire (its provider answers from Cloud Me, so every grant other apps hold keeps working).
 * The Fleet Data page (Profile > Sync > Activity) browses this app's own endpoint over the account authority: its source is the same authenticated route with this app's bearer.
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // libs:core's log and crash upload needs the fleet bearer on the public path (else 401)
        runCatching { com.diegonmarcos.superapp.profile.FleetEndpointsRuntime.start(this) }
        AccountHost.route = { activity, route -> (activity as? MainActivity)?.let { it.onTarget(route); true } ?: false }
        AccountHost.readThrough = false
        // A credential filed in THIS app's store answers the shared pages (Repos, the repo viewer) before Cloud Account is asked.
        AccountUiHost.current = object : AccountUiHost {
            override fun appCredential(ctx: Context, id: String): String? =
                runCatching { AppCredentialsStore.get(AccountVault(ctx), id) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        // #1561 the live Buro loader: signed private release packs, read with the sign-in this app already holds, verified against the key pinned in build.json
        BuroData.source = BuroRepoFirst(BuroRepoSource(), BuroPackLoader(
            verifyKeySpkiB64 = BuildConfig.BURO_PACK_VERIFY_KEY,
            token = { c -> runCatching { AccountUiHost.current.ghToken(c) ?: AccountUiHost.current.appCredential(c, "git.github_token") }.getOrNull() },
        ))   // #2172 the cloned repo first (Cloud Drive's door), the online pack only when the repo is not on this phone
        // #1561 the phone's own X25519 key for sealed packs, and its public half on the fleet IPC door (buro/device-key)
        AppDebugServer.route(BuroDeviceKey.GROUP, listOf(AppDebugServer.Op(BuroDeviceKey.OP, "", "this phone's Buro X25519 PUBLIC key {alg, publicKey}: the recipient a sealed pack is baked for"))) { op, _ ->
            if (op == BuroDeviceKey.OP) { BuroDeviceKey.install(); BuroDeviceKey.answer().toString() } else null
        }
        kotlin.concurrent.thread(name = "buro-device-key") { BuroDeviceKey.install() }
        // #2091 Fleet Data: tiers 1-2 come only from the authenticated route (the fleet's c3-infra-api, mesh first, with the fleet bearer of THIS app's vault), as Cloud Account's did
        FleetDataHost.register(FleetDataRouting.ACCOUNT, FleetApiSource(
            apiBase = {
                (FleetEndpointsClient.pull(this) as? FleetEndpointsClient.Outcome.Pulled)?.published?.entries
                    ?.firstOrNull { it.service == "c3-infra-api" }?.let { it.public.ifEmpty { it.mesh } }?.takeIf { it.isNotBlank() }
            },
            bearer = { AccountVault(this).connection("fleet.bearer")?.toString() },
        ))
        kotlin.concurrent.thread(name = "vault-migration") {
            runCatching { VaultMigration.run(this) }.onFailure { Log.w("CloudMe", "credential migration failed: ${it.javaClass.simpleName}") }
            // the sessions after the stores (same gates; the stores carry the tokens, this carries the identities and the live lease)
            runCatching { SignInMigration.run(this) }.onFailure { Log.w("CloudMe", "session migration failed: ${it.javaClass.simpleName}") }
        }
    }
}
