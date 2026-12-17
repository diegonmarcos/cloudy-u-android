package com.diegonmarcos.cloudme

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.diegonmarcos.superapp.devtools.AppDebugServer
import com.diegonmarcos.superapp.profile.ProfileIdentity
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2153 Cloud Me > Profile on the constellation IPC: group `profile`, ops `connect.state`, `connect.run`, `sync.state`, `sync.run` (the routes profile.connect.state,
 * profile.connect.run, profile.sync.state, profile.sync.run), so the Cloud SuperApp shows the same Connect and Sync pages. They ride Cloud Me's fleet IPC door like every
 * other route (AppDebugServer: content://<pkg>.fleet, signature permission CONSTELLATION_DATA, the fleet token), so ACL is the platform's and the door's, none in code.
 * The contract is PROFILE-IPC.md next to this file; test: ProfileIpcContractTest. Every answer is JSON, cache-first with `asOf`; an error is {error, reason}.
 */
class ProfileIpcProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        runCatching {
            AppDebugServer.route(ProfileIpc.GROUP, ProfileIpc.OPS.map { AppDebugServer.Op(it.first, it.second, it.third) }) { op, q -> ProfileIpc.handle(op, q, ProfileIpc.Backend.of(app)).toString() }
        }
        return true
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

object ProfileIpc {
    const val GROUP = "profile"
    const val CONNECT_STATE = "connect.state"
    const val CONNECT_RUN = "connect.run"
    const val SYNC_STATE = "sync.state"
    const val SYNC_RUN = "sync.run"

    /** op, its query parameters, what it does: the catalogue /api/docs advertises. */
    val OPS = listOf(
        Triple(CONNECT_STATE, "refresh=1 (optional)", "Profile > Connect: asOf, identities [{provider, id, label, provedBy, evidence}], providers [{provider, kind, status, reason, ids, actions}]; cache-first"),
        Triple(CONNECT_RUN, "provider=<id>&action=Scan|Re-scan|Re-check|Sign in|Add account", "performs a Connect action and returns the new provider entry; a sign-in answers {needsUi:true, intent}"),
        Triple(SYNC_STATE, "refresh=1 (optional)", "Profile > Sync: asOf, apps [{app, secrets:{count,state,lastSync}, configs:{...}}], lastReport"),
        Triple(SYNC_RUN, "scope=all|app&app=<id>&kind=secrets|configs|both&mode=sync|dryRun|push|pull", "runs (or dry-runs) a sync and answers {reportId, report}"),
    )

    val ACTIONS = setOf("Scan", "Re-scan", "Re-check", "Sign in", "Add account")
    val KINDS = setOf("secrets", "configs", "both")
    val MODES = setOf("sync", "dryRun", "push", "pull")

    fun error(code: String, reason: String): JSONObject = JSONObject().put("error", code).put("reason", reason)

    /** What the routes need from the app; a test hands in a fake. Every function blocks. */
    interface Backend {
        /** The Connect state: (asOf, identities, providers), from the cache unless [refresh] (or nothing was ever scanned). */
        fun connect(refresh: Boolean): Triple<String, JSONArray, JSONArray>
        /** A fresh scan, then the entry of [provider]; null when it is not a provider of this build. */
        fun rescan(provider: String): Pair<String, JSONObject>?
        /** The actions [provider] offers now, null when unknown. */
        fun actionsOf(provider: String): List<String>?
        /** The Cloud Me page that performs a sign-in for [provider] (a `page:me-profile/...` target). */
        fun signInPage(provider: String): String
        fun syncState(): JSONObject
        fun syncRun(scope: SyncRun.Scope, mode: String): SyncReports.Report

        companion object {
            fun of(ctx: Context): Backend = AppBackend(ctx)
        }
    }

    /** Pure: the answer of [op] with [q] over [b]; an unknown op is an error object too (the route never answers null for a profile op). */
    fun handle(op: String, q: Map<String, String>, b: Backend): JSONObject = runCatching {
        when (op) {
            CONNECT_STATE -> { val (asOf, ids, provs) = b.connect(q["refresh"] == "1"); JSONObject().put("asOf", asOf).put("identities", ids).put("providers", provs) }
            CONNECT_RUN -> connectRun(q, b)
            SYNC_STATE -> b.syncState()
            SYNC_RUN -> syncRun(q, b)
            else -> error("unknown_op", "no profile op '$op'; ops are ${OPS.joinToString(", ") { it.first }}")
        }
    }.getOrElse { error("failed", (it.message ?: it.javaClass.simpleName).take(200)) }

    private fun connectRun(q: Map<String, String>, b: Backend): JSONObject {
        val provider = q["provider"].orEmpty(); val action = q["action"].orEmpty()
        if (provider.isBlank()) return error("bad_request", "provider is required")
        if (action !in ACTIONS) return error("bad_request", "action must be one of ${ACTIONS.joinToString(", ")}")
        val offered = b.actionsOf(provider) ?: return error("unknown_provider", "no provider '$provider'")
        if (action == "Sign in" || action == "Add account") {
            if (action !in offered) return error("not_offered", "'$provider' does not offer '$action' now")
            return JSONObject().put("needsUi", true).put("provider", provider).put("intent", JSONObject()
                .put("package", "com.diegonmarcos.cloudme").put("activity", ".MainActivity").put("extra", "shortcut_action").put("value", b.signInPage(provider)))
        }
        val (asOf, entry) = b.rescan(provider) ?: return error("unknown_provider", "no provider '$provider'")
        return JSONObject().put("asOf", asOf).put("provider", entry)
    }

    /** Pure: the scope and mode a sync.run query names, or the error. */
    fun parseRun(q: Map<String, String>): Pair<SyncRun.Scope, String>? {
        val kind = q["kind"] ?: "both"; val mode = q["mode"] ?: "sync"
        val app = if ((q["scope"] ?: "all") == "app") q["app"].orEmpty().ifBlank { return null } else null
        if (kind !in KINDS || mode !in MODES) return null
        val lanes = when (kind) { "secrets" -> setOf(SyncEngine.Lane.SECRETS); "configs" -> setOf(SyncEngine.Lane.CONFIGS); else -> null }
        // push = "Push changes back" (the device's newer values to the repo), pull = "Pull only" (the repo to the apps, nothing written to the repo)
        return SyncRun.Scope(lanes, app, push = mode != "push", pull = mode != "pull") to mode
    }

    private fun syncRun(q: Map<String, String>, b: Backend): JSONObject {
        if ((q["scope"] ?: "all") !in setOf("all", "app")) return error("bad_request", "scope must be all or app")
        val (scope, mode) = parseRun(q) ?: return error("bad_request", "scope=app needs app; kind is secrets|configs|both; mode is ${MODES.joinToString("|")}")
        val r = b.syncRun(scope, mode)
        return JSONObject().put("reportId", r.id).put("report", SyncReports.json(r))
    }

    private class AppBackend(private val ctx: Context) : Backend {
        override fun connect(refresh: Boolean): Triple<String, JSONArray, JSONArray> {
            val cache = if (refresh) null else ProfileScan.cached(ctx)
            val (asOf, provs) = if (cache != null) cache.optString("asOf") to cache.getJSONArray("providers")
                else ProfileScan.refresh(ctx).let { it.asOf to JSONArray(it.providers.map { p -> ProfileScan.providerJson(p) }) }
            val card = ProfileIdentity.load(ctx)
            val ids = JSONArray()
            card.proofs.forEach { p -> ids.put(JSONObject().put("provider", p.family).put("id", p.identity).put("label", p.identity + " via " + ProfileIdentity.label(p.family)).put("provedBy", ProfileIdentity.label(p.family)).put("evidence", p.evidence)) }
            return Triple(asOf, ids, provs)
        }
        override fun rescan(provider: String): Pair<String, JSONObject>? {
            val r = ProfileScan.refresh(ctx)
            return r.providers.firstOrNull { it.id == provider }?.let { r.asOf to ProfileScan.providerJson(it) }
        }
        override fun actionsOf(provider: String): List<String>? {
            val cache = ProfileScan.cached(ctx) ?: ProfileScan.refresh(ctx).let { ProfileScan.cached(ctx) } ?: return null
            val a = cache.optJSONArray("providers") ?: return null
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("provider") == provider }?.optJSONArray("actions")?.let { x -> (0 until x.length()).map { x.optString(it) } }
        }
        override fun signInPage(provider: String): String = if (provider == "github" || provider == "gitea") "page:me-profile/connect-signin-way" else "page:me-profile/connect-signin-provider"
        override fun syncState(): JSONObject {
            val snap = SyncRun.snapshot(ctx, SyncMarkers.load(ctx))
            val lines = SyncReports.overview(snap.rows, snap.apps) { app, lane -> SyncLast.get(ctx, app, lane) }
            return SyncReports.stateJson(lines, SyncReports.last(ctx), java.time.Instant.now().toString())
        }
        override fun syncRun(scope: SyncRun.Scope, mode: String): SyncReports.Report = synchronized(ProfileIpc) {
            val client = RepoWorkspaceClient(ctx); val markers = SyncMarkers.load(ctx)
            if (mode == "dryRun") SyncRun.dryRun(ctx, client, markers, scope) else SyncRun.runWithReport(ctx, client, markers, scope, mode)
        }
    }
}

/** The lane markers the Sync tab declares (data/ui/me-profile/sync.json::secret_markers), for the IPC route and the tab alike. */
object SyncMarkers {
    fun load(ctx: Context): List<String> = runCatching {
        syncMarkers(JSONArray(CloudMeApiData.text(ctx, "me-profile/sync.json")).getJSONObject(0))
    }.getOrDefault(emptyList())
}
