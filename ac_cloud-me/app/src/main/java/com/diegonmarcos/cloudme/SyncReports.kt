package com.diegonmarcos.cloudme

import android.content.Context
import com.diegonmarcos.superapp.profile.AccountDrift
import com.diegonmarcos.superapp.profile.SyncEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2153 round 2: what the Sync tab shows and the IPC routes return. A [Report] is the result of a dry run or a real run, per app and lane: the field PATHS that were
 * (or would be) pushed to the app, pulled back to the repo or held back, never a value. [SyncLast] remembers when each app's lane last ended in sync. [Overview] is the
 * per-app list (count, state, last sync per lane). Pure rules are JVM-tested (SyncReportsTest); the prefs stores are the only Android parts.
 */
object SyncReports {
    data class LaneReport(val push: List<String>, val pull: List<String>, val held: List<String>, val inSync: Int, val attention: Int)
    data class AppReport(val app: String, val label: String, val secrets: LaneReport, val configs: LaneReport)
    data class Report(val id: String, val mode: String, val scope: String, val at: String, val ok: Boolean, val lines: List<String>, val apps: List<AppReport>)

    /** The plan narrowed to a scope (a lane, an app, a direction): push = repo to the apps, pull = a newer device value back to the repo. */
    fun narrow(plan: SyncEngine.Plan, rows: List<SyncEngine.Row>, scope: SyncRun.Scope): SyncEngine.Plan {
        val allowed = rows.filter { scope.allows(it) }.map { it.path }.toSet()
        return plan.copy(push = if (scope.push) plan.push.filter { it in allowed } else emptyList(), pull = if (scope.pull) plan.pull.filter { it in allowed } else emptyList(),
            heldBack = plan.heldBack.filter { it in allowed })
    }

    fun scopeText(s: SyncRun.Scope): String =
        (if (s.app == null) "every app" else s.app) + " · " + (s.lanes?.joinToString("+") { it.name.lowercase() } ?: "secrets+configs") +
            (if (!s.push) " · device to repo only" else if (!s.pull) " · repo to apps only" else "")

    fun build(mode: String, scope: String, lines: List<String>, rows: List<SyncEngine.Row>, apps: List<AccountDrift.App>, plan: SyncEngine.Plan, ok: Boolean, at: String = java.time.Instant.now().toString()): Report {
        fun lane(app: String, l: SyncEngine.Lane): LaneReport {
            val mine = rows.filter { it.app == app && it.lane == l }
            val paths = mine.map { it.path }.toSet()
            return LaneReport(plan.push.filter { it in paths }, plan.pull.filter { it in paths }, plan.heldBack.filter { it in paths },
                mine.count { it.state == SyncEngine.State.IN_SYNC }, mine.count { it.state != SyncEngine.State.IN_SYNC })
        }
        val perApp = SyncEngine.perApp(rows, apps).map { AppReport(it.app, it.label, lane(it.app, SyncEngine.Lane.SECRETS), lane(it.app, SyncEngine.Lane.CONFIGS)) }
        return Report("r" + at.filter { it.isDigit() }.take(14), mode, scope, at, ok, lines, perApp)
    }

    /** One line per app and lane with something to say ("Cloud Mail · secrets: push 3 (mail.imap.password, ...), 1 held back"). */
    fun appLines(r: Report): List<String> = r.apps.flatMap { a ->
        listOf("secrets" to a.secrets, "configs" to a.configs).mapNotNull { (n, l) ->
            if (l.push.isEmpty() && l.pull.isEmpty() && l.held.isEmpty()) null
            else a.label + " · " + n + ": " + listOfNotNull(
                l.push.takeIf { it.isNotEmpty() }?.let { "push ${it.size} (${it.take(4).joinToString(", ")}${if (it.size > 4) ", ..." else ""})" },
                l.pull.takeIf { it.isNotEmpty() }?.let { "pull ${it.size} (${it.take(4).joinToString(", ")}${if (it.size > 4) ", ..." else ""})" },
                l.held.takeIf { it.isNotEmpty() }?.let { "${it.size} held back" }).joinToString(", ")
        }
    }

    private fun laneJson(l: LaneReport) = JSONObject().put("push", JSONArray(l.push)).put("pull", JSONArray(l.pull)).put("held", JSONArray(l.held)).put("inSync", l.inSync).put("attention", l.attention)
    private fun laneOf(o: JSONObject?) = LaneReport(strs(o?.optJSONArray("push")), strs(o?.optJSONArray("pull")), strs(o?.optJSONArray("held")), o?.optInt("inSync") ?: 0, o?.optInt("attention") ?: 0)
    private fun strs(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }

    fun json(r: Report): JSONObject = JSONObject().put("id", r.id).put("mode", r.mode).put("scope", r.scope).put("at", r.at).put("ok", r.ok).put("lines", JSONArray(r.lines))
        .put("apps", JSONArray(r.apps.map { JSONObject().put("app", it.app).put("label", it.label).put("secrets", laneJson(it.secrets)).put("configs", laneJson(it.configs)) }))

    fun fromJson(o: JSONObject): Report = Report(o.optString("id"), o.optString("mode"), o.optString("scope"), o.optString("at"), o.optBoolean("ok"), strs(o.optJSONArray("lines")),
        (0 until (o.optJSONArray("apps")?.length() ?: 0)).mapNotNull { o.optJSONArray("apps")?.optJSONObject(it) }.map { AppReport(it.optString("app"), it.optString("label"), laneOf(it.optJSONObject("secrets")), laneOf(it.optJSONObject("configs"))) })

    private const val PREFS = "sync_reports"
    private const val KEEP = 8

    fun save(ctx: Context, r: Report): Report {
        runCatching {
            val have = all(ctx).filter { it.id != r.id }
            val arr = JSONArray((listOf(r) + have).take(KEEP).map { json(it) })
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("reports", arr.toString()).apply()
        }
        return r
    }

    /** The last reports, newest first. */
    fun all(ctx: Context): List<Report> = runCatching {
        val a = JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("reports", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { fromJson(it) }
    }.getOrDefault(emptyList())

    fun last(ctx: Context): Report? = all(ctx).firstOrNull()
    fun byId(ctx: Context, id: String): Report? = all(ctx).firstOrNull { it.id == id }

    // ---- the per-app overview ------------------------------------------------------------------------------------------------------------

    data class LaneLine(val count: Int, val state: String, val lastSync: String, val cell: SyncEngine.Cell)
    data class AppLine(val app: String, val label: String, val secrets: LaneLine, val configs: LaneLine)

    /** Pure: a lane's one-word state: drift beats missing beats newer-on-device; in_sync only when every observed field is; none when the app reported nothing. */
    fun stateOf(c: SyncEngine.Cell): String = when {
        c.total == 0 -> "none"
        c.drifted > 0 -> "drift"
        c.missing > 0 -> "missing"
        c.newer > 0 -> "newer_on_device"
        else -> "in_sync"
    }

    fun overview(rows: List<SyncEngine.Row>, apps: List<AccountDrift.App>, lastSync: (String, SyncEngine.Lane) -> String): List<AppLine> =
        SyncEngine.perApp(rows, apps).map { a ->
            AppLine(a.app, a.label, LaneLine(a.secrets.total, stateOf(a.secrets), lastSync(a.app, SyncEngine.Lane.SECRETS), a.secrets),
                LaneLine(a.configs.total, stateOf(a.configs), lastSync(a.app, SyncEngine.Lane.CONFIGS), a.configs))
        }

    fun stateJson(lines: List<AppLine>, last: Report?, asOf: String): JSONObject {
        fun lane(l: LaneLine) = JSONObject().put("count", l.count).put("state", l.state).put("lastSync", l.lastSync)
        return JSONObject().put("asOf", asOf)
            .put("apps", JSONArray(lines.map { JSONObject().put("app", it.app).put("label", it.label).put("secrets", lane(it.secrets)).put("configs", lane(it.configs)) }))
            .put("lastReport", last?.let { json(it) } ?: JSONObject.NULL)
    }
}

/** #2153 when each app's lane last ended in sync: one plain prefs file of `app|lane` to an ISO time. */
object SyncLast {
    private const val PREFS = "sync_last"
    fun get(ctx: Context, app: String, lane: SyncEngine.Lane): String = runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("$app|${lane.name}", "") ?: "" }.getOrDefault("")
    fun remember(ctx: Context, keys: Collection<Pair<String, SyncEngine.Lane>>, now: String = java.time.Instant.now().toString()) {
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply { keys.forEach { (a, l) -> putString("$a|${l.name}", now) } }.apply() }
    }
}
