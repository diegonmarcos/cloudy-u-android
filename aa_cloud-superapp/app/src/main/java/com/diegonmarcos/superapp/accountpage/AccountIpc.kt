package com.diegonmarcos.superapp.accountpage

import com.diegonmarcos.superapp.devtools.FleetIpcWire
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cloud Account page, the IPC half: what the Connect and Sync views ask Cloud Me > Profile for, over the fleet IPC door
 * (`content://com.diegonmarcos.cloudme.fleet`, method fleet.ipc.v1, FleetIpc.call). Cloud Me owns the data; this app keeps
 * nothing of its own except a cache of the last answer so the page paints at once ("as of" stamp, never silent).
 *
 * The contract (Cloud Me side, ac_cloud-me PROFILE-IPC.md; routes are /api/profile/<op>, parameters in the query, `refresh=1` forces a read):
 *  - profile.connect.state (read-only) -> { asOf, identities:[{provider,id,label,provedBy,evidence}],
 *                                            providers:[{provider,kind,status,reason,ids,actions}] }
 *  - profile.connect.run {provider, action} -> the updated provider entry, or {needsUi:true, intent}
 *  - profile.sync.state (read-only) -> { asOf, apps:[{app, secrets:{count,state,lastSync}, configs:{count,state,lastSync}}], lastReport }
 *  - profile.sync.run {scope: all|app, app?, kind: secrets|configs|both, mode: sync|dryRun|push|pull} -> a report
 *  - an error is {error, reason}
 *
 * Everything here is pure (no android.*): [Transport] and [Cache] are the two seams, so a JVM test drives the whole client with a fake.
 */
object AccountIpc {
    const val CLOUD_ME_PKG = "com.diegonmarcos.cloudme"

    /** The routes by the contract's names. The fleet route table spells a route group/op, so each is also tried with `/` (see [opsOf]). */
    const val CONNECT_STATE = "profile/connect.state"
    const val CONNECT_RUN = "profile/connect.run"
    const val SYNC_STATE = "profile/sync.state"
    const val SYNC_RUN = "profile/sync.run"

    /** The route as Cloud Me serves it (ac_cloud-me PROFILE-IPC.md): group `profile`, op `connect.state` etc.; parameters are the query string. */
    fun opsOf(route: String): List<String> = listOf(route)

    /** The request fields of a Sync run, as the contract names them. */
    val SYNC_SCOPES = listOf("all", "app")
    val SYNC_KINDS = listOf("secrets", "configs", "both")
    val SYNC_MODES = listOf("sync", "dryRun", "push", "pull")

    /** One provider call: [status] is HTTP-like (200 ok, 403 refused, 404 no such route, 503 nobody there, 504 no answer). */
    interface Transport {
        /** Is Cloud Me on this phone at all? PackageManager only. */
        fun installed(): Boolean
        /** BLOCKING. [body] is the JSON request of a run route. */
        fun ask(op: String, query: Map<String, String>, body: String?): FleetIpcWire.Reply
    }

    /** The last good answer of a route and when it was taken. */
    interface Cache {
        fun get(key: String): Pair<String, Long>?
        fun put(key: String, body: String, atMs: Long)
    }

    // ------------------------------------------------------------------ models

    data class Identity(val provider: String, val id: String, val label: String, val provedBy: String, val evidence: String)

    data class ProviderEntry(
        val provider: String, val label: String, val kind: String, val status: String, val reason: String,
        val ids: List<String>, val actions: List<String>,
    )

    data class ConnectState(val asOf: String, val identities: List<Identity>, val providers: List<ProviderEntry>)

    data class SyncSide(val count: Int, val state: String, val lastSync: String)

    data class SyncApp(val app: String, val label: String, val secrets: SyncSide, val configs: SyncSide)

    data class SyncState(val asOf: String, val apps: List<SyncApp>, val lastReport: String)

    /** What a run that needs Cloud Me's own screen asks us to open: either a shortcut target in Cloud Me ("page:me-profile/connect") or an explicit intent. */
    data class NeedsUi(val shortcut: String, val action: String, val component: String, val data: String, val extras: Map<String, String>)

    // ------------------------------------------------------------------ outcomes

    enum class Why { NOT_INSTALLED, REFUSED, OUTDATED, NO_ANSWER, CLOUD_ME_ERROR, UNREADABLE }

    /** A real reason, never a bare "failed": [reason] is Cloud Me's own when it gave one. */
    data class Failure(val why: Why, val reason: String, val error: String = "")

    sealed interface Result<out T> {
        /** [fromCache] = the stamp is the cached answer's. [staleReason] is set when a refresh failed and the cache is shown instead. */
        data class Ok<T>(val value: T, val fromCache: Boolean, val cachedAtMs: Long, val staleReason: Failure? = null) : Result<T>
        data class Err(val failure: Failure) : Result<Nothing>
    }

    sealed interface Run {
        data class Done(val body: JSONObject) : Run
        data class Open(val ui: NeedsUi) : Run
        data class Err(val failure: Failure) : Run
    }

    // ------------------------------------------------------------------ pure parsing

    /** `{error, reason}` -> the failure; null when [o] is not an error answer. */
    fun errorOf(o: JSONObject): Failure? {
        if (!o.has("error")) return null
        val e = o.optString("error")
        if (e.isBlank() || e == "false" || e == "null") return null
        return Failure(Why.CLOUD_ME_ERROR, o.optString("reason").ifBlank { e }, e)
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        when (val v = a.opt(i)) { is String -> v; is JSONObject -> v.optString("id").ifBlank { v.optString("name") }.ifBlank { null }; null, JSONObject.NULL -> null; else -> v.toString() }
    }

    /** The stamp as shown: a number is epoch millis or seconds, anything else is kept as Cloud Me wrote it. */
    fun stamp(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is Number -> java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(if (v.toLong() < 100_000_000_000L) v.toLong() * 1000 else v.toLong()))
        else -> v.toString()
    }

    fun parseConnect(body: String): ConnectState {
        val o = JSONObject(body)
        errorOf(o)?.let { throw FailureException(it) }
        val ids = o.optJSONArray("identities")
        val provs = o.optJSONArray("providers")
        return ConnectState(
            asOf = stamp(o.opt("asOf")),
            identities = if (ids == null) emptyList() else (0 until ids.length()).mapNotNull { i -> ids.optJSONObject(i) }.map {
                Identity(it.optString("provider"), it.optString("id"), it.optString("label"), it.optString("provedBy"), it.optString("evidence"))
            },
            providers = if (provs == null) emptyList() else (0 until provs.length()).mapNotNull { i -> provs.optJSONObject(i) }.map { parseProvider(it) },
        )
    }

    fun parseProvider(it: JSONObject) = ProviderEntry(
        it.optString("provider"), it.optString("label"), it.optString("kind"), it.optString("status"), it.optString("reason"),
        strings(it.optJSONArray("ids")), strings(it.optJSONArray("actions")),
    )

    private fun side(o: JSONObject?) = SyncSide(o?.optInt("count", 0) ?: 0, o?.optString("state").orEmpty(), stamp(o?.opt("lastSync")))

    fun parseSync(body: String): SyncState {
        val o = JSONObject(body)
        errorOf(o)?.let { throw FailureException(it) }
        val apps = o.optJSONArray("apps")
        val report = o.opt("lastReport")
        return SyncState(
            asOf = stamp(o.opt("asOf")),
            apps = if (apps == null) emptyList() else (0 until apps.length()).mapNotNull { i -> apps.optJSONObject(i) }.map {
                SyncApp(it.optString("app"), it.optString("label"), side(it.optJSONObject("secrets")), side(it.optJSONObject("configs")))
            },
            lastReport = when (report) { null, JSONObject.NULL -> ""; is JSONObject -> reportLines(report).joinToString("\n"); else -> report.toString() },
        )
    }

    /** A sync report as short lines: scalar fields as `key: value`, objects and arrays summarised, nothing secret is ever in a report. */
    fun reportLines(r: JSONObject): List<String> = r.optJSONObject("report")?.let { reportLines(it) } ?: r.optJSONArray("lines")?.let { a ->
        listOf("mode: ${r.optString("mode")}, scope: ${r.optString("scope")}, ok: ${r.opt("ok")}") + (0 until a.length()).map { a.optString(it) }
    } ?: r.keys().asSequence().map { k ->
        when (val v = r.opt(k)) {
            is JSONObject -> "$k: " + v.keys().asSequence().joinToString(", ") { "$it=${v.opt(it)}" }
            is JSONArray -> "$k: ${v.length()}" + (0 until minOf(v.length(), 5)).joinToString("") { "\n  - ${v.opt(it)}" }
            else -> "$k: $v"
        }
    }.toList()

    fun parseNeedsUi(o: JSONObject): NeedsUi? {
        if (!o.optBoolean("needsUi", false)) return null
        val i = o.opt("intent")
        if (i is JSONObject) {
            val ex = i.optJSONObject("extras")
            return NeedsUi(
                shortcut = i.optString("value").ifBlank { i.optString("shortcut_action") }.ifBlank { i.optString("target") },
                action = i.optString("action"),
                component = i.optString("component").ifBlank { i.optString("activity") },
                data = i.optString("data").ifBlank { i.optString("uri") },
                extras = if (ex == null) emptyMap() else ex.keys().asSequence().associateWith { ex.optString(it) },
            )
        }
        return NeedsUi(shortcut = (i as? String).orEmpty(), action = "", component = "", data = "", extras = emptyMap())
    }

    /** The request of a Sync run; null with the reason when the combination is not one the contract allows. */
    fun syncRequest(scope: String, app: String?, kind: String, mode: String): Pair<JSONObject?, String> {
        if (scope !in SYNC_SCOPES) return null to "unknown scope $scope"
        if (kind !in SYNC_KINDS) return null to "unknown kind $kind"
        if (mode !in SYNC_MODES) return null to "unknown mode $mode"
        if (scope == "app" && app.isNullOrBlank()) return null to "scope app needs an app"
        val o = JSONObject().put("scope", scope).put("kind", kind).put("mode", mode)
        if (scope == "app") o.put("app", app)
        return o to ""
    }

    class FailureException(val failure: Failure) : Exception(failure.reason)

    // ------------------------------------------------------------------ the client

    /** Words for a refused / absent / silent Cloud Me. Cloud Me's own `reason` always wins over these. */
    fun reasonLine(why: Why): String = when (why) {
        Why.NOT_INSTALLED -> "Cloud Me is not installed: Connect and Sync show Cloud Me's data"
        Why.REFUSED -> "Cloud Me refused the request (this build is not signed with the fleet key)"
        Why.OUTDATED -> "Cloud Me is too old to share its Profile (no profile routes): update Cloud Me"
        Why.NO_ANSWER -> "Cloud Me did not answer in time: open it once so it can start"
        Why.UNREADABLE -> "Cloud Me answered something this page cannot read: update both apps"
        Why.CLOUD_ME_ERROR -> "Cloud Me reported an error"
    }

    /** Pure: an IPC reply to a body or a failure. */
    fun classify(r: FleetIpcWire.Reply): Pair<String?, Failure?> {
        if (r.ok) return r.body to null
        errorBodyOf(r.body)?.let { return null to it }
        val why = when (r.status) {
            403 -> Why.REFUSED
            404 -> Why.OUTDATED
            503 -> Why.NOT_INSTALLED
            504 -> Why.NO_ANSWER
            else -> Why.NO_ANSWER
        }
        val extra = if (r.status in listOf(403, 404, 503, 504)) "" else " (${r.status} ${r.note})".replace(" ( )", "")
        return null to Failure(why, reasonLine(why) + extra)
    }

    private fun errorBodyOf(body: String): Failure? = runCatching { errorOf(JSONObject(body)) }.getOrNull()

    class Client(private val transport: Transport, private val cache: Cache, private val now: () -> Long = System::currentTimeMillis) {

        /** BLOCKING: one route, trying each spelling while the answer is a 404. */
        private fun fetch(route: String, query: Map<String, String> = emptyMap(), body: String? = null): Pair<String?, Failure?> {
            if (!transport.installed()) return null to Failure(Why.NOT_INSTALLED, reasonLine(Why.NOT_INSTALLED))
            var last: Pair<String?, Failure?> = null to Failure(Why.NO_ANSWER, reasonLine(Why.NO_ANSWER))
            for (op in opsOf(route)) {
                val r = runCatching { transport.ask(op, query, body) }.getOrElse { FleetIpcWire.Reply(504, "", note = it.javaClass.simpleName) }
                last = classify(r)
                if (last.second == null || r.status != 404) return last
            }
            return last
        }

        private fun <T> state(route: String, key: String, refresh: Boolean, parse: (String) -> T): Result<T> {
            val q = if (refresh) mapOf("refresh" to "1") else emptyMap()
            val cached = cache.get(key)?.let { (b, at) -> runCatching { parse(b) to at }.getOrNull() }
            if (!refresh && cached != null) return Result.Ok(cached.first, true, cached.second)
            val (body, fail) = fetch(route, q)
            if (body != null) {
                val parsed = runCatching { parse(body) }
                parsed.getOrNull()?.let { cache.put(key, body, now()); return Result.Ok(it, false, now()) }
                val f = (parsed.exceptionOrNull() as? FailureException)?.failure ?: Failure(Why.UNREADABLE, reasonLine(Why.UNREADABLE))
                return if (cached != null) Result.Ok(cached.first, true, cached.second, f) else Result.Err(f)
            }
            return if (cached != null) Result.Ok(cached.first, true, cached.second, fail) else Result.Err(fail!!)
        }

        /** The cached Connect state when there is one (no IPC), else asks Cloud Me; [refresh] always asks. */
        fun connectState(refresh: Boolean = false): Result<ConnectState> = state(CONNECT_STATE, "connect", refresh, ::parseConnect)
        fun syncState(refresh: Boolean = false): Result<SyncState> = state(SYNC_STATE, "sync", refresh, ::parseSync)

        /** The cached answer only: what the page paints first, before any IPC. */
        fun cachedConnect(): Result.Ok<ConnectState>? = cache.get("connect")?.let { (b, at) -> runCatching { Result.Ok(parseConnect(b), true, at) }.getOrNull() }
        fun cachedSync(): Result.Ok<SyncState>? = cache.get("sync")?.let { (b, at) -> runCatching { Result.Ok(parseSync(b), true, at) }.getOrNull() }

        private fun run(route: String, req: JSONObject): Run {
            val (body, fail) = fetch(route, req.keys().asSequence().associateWith { req.optString(it) })
            if (body == null) return Run.Err(fail!!)
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return Run.Err(Failure(Why.UNREADABLE, reasonLine(Why.UNREADABLE)))
            errorOf(o)?.let { return Run.Err(it) }
            parseNeedsUi(o)?.let { return Run.Open(it) }
            return Run.Done(o)
        }

        /** Runs [action] of [provider]; on success the Connect cache is refreshed from Cloud Me so the page shows the new status. */
        fun connectRun(provider: String, action: String): Run =
            run(CONNECT_RUN, JSONObject().put("provider", provider).put("action", action)).also { if (it is Run.Done) connectState(refresh = true) }

        fun syncRun(scope: String, app: String?, kind: String, mode: String): Run {
            val (req, why) = syncRequest(scope, app, kind, mode)
            if (req == null) return Run.Err(Failure(Why.CLOUD_ME_ERROR, why))
            return run(SYNC_RUN, req).also { if (it is Run.Done && mode != "dryRun") syncState(refresh = true) }
        }
    }
}
