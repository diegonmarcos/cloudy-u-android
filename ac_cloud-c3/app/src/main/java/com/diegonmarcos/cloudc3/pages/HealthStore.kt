package com.diegonmarcos.cloudc3.pages

import android.content.Context
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.GitHubFeedLoad

/**
 * #2155 the phone's [HealthReads]: the copies in app preferences, the c3 API read on the mesh with no token (OpsClient legs, [ApiFleetLive]), and the
 * test workflows' runs from GitHub's public API ([GitHubFeed], its own fifteen-minute cache keeps the anonymous quota).
 */
object HealthStore : HealthReads() {
    private const val OLD_DROPPED = "old_report_keys_dropped"

    /** The store the fleet manifest declares for the Health answers (c3_health_report): the same file the report before #2155 kept its answers in, same `b:<path>` / `t:<path>` keys. */
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("c3_health_report", Context.MODE_PRIVATE)

    fun keeper(ctx: Context): HealthKeep = object : HealthKeep {
        override fun kept(path: String): HealthBoard.Read? = prefs(ctx).let { p -> p.getString("b:$path", null)?.let { HealthBoard.Read(it, p.getLong("t:$path", 0L)) } }
        override fun keep(path: String, body: String, at: Long) = prefs(ctx).edit().putString("b:$path", body).putLong("t:$path", at).apply()
        override fun live(): FleetLive = ApiFleetLive(ctx)
        override suspend fun workflow(file: String): Pair<String?, String?> {
            val f = GitHubFeedLoad.workflowRuns(ctx, EnginesModel.INFRA_OWNER, EnginesModel.INFRA_NAME, file, 10)
            return f.body to if (f.status == GitHubFeed.Status.OK && f.body != null) null else "${f.status.name}: GitHub was not read from this phone"
        }
    }

    fun prime(ctx: Context, paths: List<String>) {
        val p = prefs(ctx)
        // once: the keys only the report before #2155 wrote (per-check history, the phone's probe runs) leave the file
        if (!p.getBoolean(OLD_DROPPED, false)) {
            val ed = p.edit()
            p.all.keys.filter { it.startsWith("h:") || it == "phone_runs" }.forEach { ed.remove(it) }
            ed.putBoolean(OLD_DROPPED, true).apply()
        }
        prime(keeper(ctx), paths)
    }

    /** Ask every source of [paths] that is due ([force] = all of them). */
    suspend fun refresh(ctx: Context, paths: List<String>, force: Boolean) = refresh(keeper(ctx), paths, force)
}
