package com.diegonmarcos.superapp.profile

import android.content.Context
import android.os.Bundle
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.settings.AccountVault
import org.json.JSONObject

/**
 * #2140 Cloud Account's answer to "what do you hold for me / for every app": metadata only ([AppProfileContract]), built from the
 * vault the apps already read over the app-credentials provider. A value is hashed to its fingerprint here and never leaves this object.
 * The per-credential bookkeeping (created, last synced, last used, who was handed what) is [AppCredMeta]; [AppCredentialsStore] writes it.
 */
object AppProfileBuilder {
    /** The profile for [caller]: its own declared entries ([AppCredentialsContract.CATALOG] packages). [all] = every entry (Cloud Account, Cloud Me). */
    fun build(ctx: Context, vault: AccountVault, caller: String, all: Boolean, now: Long = System.currentTimeMillis()): AppProfileContract.Profile {
        val ids = AppCredentialsStore.ids(vault).filter { id ->
            val e = AppCredentialsContract.entry(id)
            e != null && (all || caller in e.packages)
        }
        val creds = ids.map { id -> cred(vault, id, now, all) }
        val prof = ProfilePrefs(ctx)
        val idents = vault.identities()
        val accounts = (0 until idents.length()).mapNotNull { idents.optJSONObject(it) }
            .map { it.optString("email").ifBlank { it.optString("label").ifBlank { it.optString("name") } } }.filter { it.isNotBlank() }
        val services = vault.connections().keys().asSequence().filter { !it.startsWith("appcred") && !it.startsWith("_") }.sorted().toList()
        val synced = creds.maxOfOrNull { it.lastSyncedMs } ?: 0L
        return AppProfileContract.Profile(prof.name, prof.email, accounts, services, creds, synced, ids)
    }

    fun cred(vault: AccountVault, id: String, now: Long, withReceivers: Boolean): AppProfileContract.Cred {
        val e = AppCredentialsContract.entry(id)!!
        val d = AppProfileContract.describe(id)
        val value = AppCredentialsStore.get(vault, id)
        val m = AppCredMeta.read(vault, id)
        val exp = AppCredMeta.expiry(vault, id, m)
        val st = AppProfileContract.state(value.isNotBlank(), exp, now)
        val note = if (id == AppProfileContract.GITHUB_STORE_ID && value.isBlank()) AppProfileContract.MISSING_SCOPED else ""
        return AppProfileContract.Cred(id, e.label, d.kind, d.scope, d.audience, d.issuer, m.createdMs, exp, m.lastUsedMs, m.syncedMs,
            if (withReceivers) m.delivered.keys.sorted() else emptyList(), AppProfileContract.fingerprint(value), st, note)
    }

    /** What each app holds, as the drift rules read it: [AppCredMeta.delivered] by package. */
    fun held(vault: AccountVault, pkg: String): Map<String, AppProfileContract.Held> =
        AppCredentialsStore.ids(vault).mapNotNull { id -> AppCredMeta.read(vault, id).delivered[pkg]?.let { id to it } }.toMap()

    fun vaultView(vault: AccountVault, now: Long): Map<String, Pair<String, Long>> =
        AppCredentialsStore.ids(vault).associateWith { id -> AppProfileContract.fingerprint(AppCredentialsStore.get(vault, id)) to AppCredMeta.expiry(vault, id, AppCredMeta.read(vault, id)) }

    /** Drift of every package in the catalogue (or [only]), against what each was last handed. */
    fun drift(vault: AccountVault, now: Long = System.currentTimeMillis(), only: String? = null): List<AppProfileContract.DriftRow> {
        val view = vaultView(vault, now)
        val pkgs = AppCredentialsContract.CATALOG.flatMap { it.packages }.distinct().filter { only == null || it == only }
        return pkgs.flatMap { pkg ->
            val declared = AppCredentialsStore.ids(vault).filter { AppCredentialsContract.entry(it)?.packages?.contains(pkg) == true }.toSet()
            AppProfileContract.drift(pkg, declared, view, held(vault, pkg), now)
        }
    }

    /**
     * The sync action, per app ([pkg]) or all (null): what Cloud Account itself can do about drift. It GRANTS a declared, filed, valid credential to
     * an app that cannot read it yet (the grant is what makes it missing there), and WITHDRAWS an extra (a hand-over to an app no longer declared:
     * grant revoked, record dropped). A stale or never-read credential reaches the app only when the app reads it (apps pull over the provider on use,
     * or from their Profile > Sync now): no hand-over is ever recorded here, so the state stays real. Returns the number of changes made.
     */
    fun sync(vault: AccountVault, pkg: String?, now: Long = System.currentTimeMillis()): Int {
        var changed = 0
        val pkgs = AppCredentialsContract.CATALOG.flatMap { it.packages }.distinct().filter { pkg == null || it == pkg }
        for (p in pkgs) for (id in AppCredentialsStore.ids(vault)) {
            if (AppCredentialsContract.entry(id)?.packages?.contains(p) != true) continue
            if (AppCredentialsStore.get(vault, id).isBlank()) continue
            if (AppProfileContract.state(true, AppCredMeta.expiry(vault, id, AppCredMeta.read(vault, id)), now) == AppProfileContract.State.EXPIRED) continue
            if (!vault.grants.allow(p, AppCredentialsContract.grant(id))) { vault.grants.grant(p, AppCredentialsContract.grant(id)); changed++ }
        }
        for (id in AppCredentialsStore.ids(vault)) {
            val e = AppCredentialsContract.entry(id) ?: continue
            for (p in AppCredMeta.read(vault, id).delivered.keys) if ((pkg == null || p == pkg) && p !in e.packages) {
                AppCredMeta.withdraw(vault, id, p); vault.grants.revoke(p, AppCredentialsContract.grant(id)); changed++
            }
        }
        return changed
    }

    fun answer(p: AppProfileContract.Profile): Bundle = Bundle().apply { putBoolean(AppCredentialsContract.KEY_OK, true); putString(AppProfileContract.KEY_JSON, AppProfileContract.toJson(p)) }
}

/** #2140 the bookkeeping beside a credential: no value, ever. Filed flat in the keystore-backed vault as `appcredmeta.<id with _>`. */
object AppCredMeta {
    data class Meta(val createdMs: Long, val syncedMs: Long, val lastUsedMs: Long, val expiresMs: Long, val fp: String, val delivered: Map<String, AppProfileContract.Held>)

    private fun key(id: String) = "appcredmeta." + id.replace('.', '_')

    fun read(vault: AccountVault, id: String): Meta {
        val o = runCatching { JSONObject((vault.connection(key(id)) as? String).orEmpty().ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val d = o.optJSONObject("delivered") ?: JSONObject()
        return Meta(o.optLong("created"), o.optLong("synced"), o.optLong("used"), o.optLong("expires"), o.optString("fp"),
            d.keys().asSequence().associateWith { k -> AppProfileContract.Held(d.optJSONObject(k)?.optString("fp").orEmpty(), d.optJSONObject(k)?.optLong("at") ?: 0L) })
    }

    private fun write(vault: AccountVault, id: String, m: Meta) {
        val d = JSONObject(); for ((k, h) in m.delivered) d.put(k, JSONObject().put("fp", h.fingerprint).put("at", h.atMs))
        vault.putConnection(key(id), JSONObject().put("created", m.createdMs).put("synced", m.syncedMs).put("used", m.lastUsedMs).put("expires", m.expiresMs).put("fp", m.fp).put("delivered", d).toString())
    }

    /** A value was filed or cleared: [fp] is its fingerprint ("" = cleared). A new fingerprint is a new creation. */
    fun filed(vault: AccountVault, id: String, fp: String, now: Long) {
        val m = read(vault, id)
        write(vault, id, if (fp.isBlank()) m.copy(fp = "", syncedMs = now) else m.copy(createdMs = if (m.fp == fp && m.createdMs > 0) m.createdMs else now, syncedMs = now, fp = fp))
    }

    /** [pkg] was handed the value whose fingerprint is [fp] (read over the provider or a sync action). */
    fun delivered(vault: AccountVault, id: String, pkg: String, now: Long) {
        val m = read(vault, id)
        val fp = AppProfileContract.fingerprint(AppCredentialsStore.get(vault, id))
        write(vault, id, m.copy(lastUsedMs = now, syncedMs = maxOf(m.syncedMs, now), delivered = m.delivered + (pkg to AppProfileContract.Held(fp, now))))
    }

    fun withdraw(vault: AccountVault, id: String, pkg: String) { val m = read(vault, id); write(vault, id, m.copy(delivered = m.delivered - pkg)) }

    /** Expiry in epoch ms (0 = none known): a music access token's own `.expires` credential, else the stored one. */
    fun expiry(vault: AccountVault, id: String, m: Meta): Long =
        if (id.startsWith("music.") && id.endsWith(".access")) AppCredentialsStore.get(vault, id.removeSuffix(".access") + ".expires").toLongOrNull() ?: m.expiresMs else m.expiresMs
}
