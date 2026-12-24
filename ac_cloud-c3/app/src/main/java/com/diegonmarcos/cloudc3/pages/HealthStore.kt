package com.diegonmarcos.cloudc3.pages

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.GitHubFeedLoad
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * #2155 What the five Health pages share: every source's last answer ([reads], by path, [HealthBoard.sources]), kept across page switches and
 * across launches. CACHE FIRST: [prime] shows the kept copy with the time it was taken, [refresh] then asks again; a failed refresh keeps the
 * copy and records the real error beside it ([HealthBoard.Read.error]), it never blanks a page and never passes an old answer off as new.
 *
 * The c3 API is read on the mesh with no token (OpsClient legs, [ApiFleetLive]); the test workflows' runs are GitHub's public API ([GitHubFeed],
 * its own fifteen-minute cache keeps the anonymous quota).
 */
object HealthStore {
    var reads by mutableStateOf<Map<String, HealthBoard.Read>>(emptyMap())
        private set
    var busy by mutableStateOf(false)
        private set
    private var running = 0

    /** The row a Summary tap asked the next page to open; the page clears it when it opened the detail. */
    var focus by mutableStateOf<String?>(null)

    /** #2248 the time range of the Infra headroom views (hours), the host they show, and the public name the path profiler traces. */
    var hours by mutableStateOf(24)
    var host by mutableStateOf<String?>(null)
    var target by mutableStateOf<String?>(null)

    /** The banners silenced from the phone: until when (ms), 0 = shown. */
    var infraSilencedUntil by mutableStateOf(0L)
    var netSilencedUntil by mutableStateOf(0L)
    /** The filter row's "Problems only". */
    var problemsOnly by mutableStateOf(false)

    /** The API's own answer to the last Run request, printed as it came. */
    var note by mutableStateOf("")

    /** An answer is asked again after this long (Refresh asks at once). */
    const val TTL_MS = 45_000L
    private const val MAX_KEPT = 400_000
    private const val OLD_DROPPED = "old_report_keys_dropped"
    private const val WORKFLOW_PREFIX = HealthBoard.GITHUB + "actions/workflows/"
    private val answered = HashMap<String, Long>()

    /** The store the fleet manifest declares for the Health answers (c3_health_report): the same file the report before #2155 kept its answers in, same `b:<path>` / `t:<path>` keys. */
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("c3_health_report", Context.MODE_PRIVATE)

    /** The kept copy of every source of [paths] that has no read yet. */
    fun prime(ctx: Context, paths: List<String>) {
        val p = prefs(ctx)
        // once: the keys only the report before #2155 wrote (per-check history, the phone's probe runs) leave the file
        if (!p.getBoolean(OLD_DROPPED, false)) {
            val ed = p.edit()
            p.all.keys.filter { it.startsWith("h:") || it == "phone_runs" }.forEach { ed.remove(it) }
            ed.putBoolean(OLD_DROPPED, true).apply()
        }
        val kept = paths.filter { it !in reads }.mapNotNull { path -> p.getString("b:$path", null)?.let { path to HealthBoard.Read(it, p.getLong("t:$path", 0L)) } }
        if (kept.isNotEmpty()) reads = reads + kept
    }

    private fun put(ctx: Context, path: String, body: String?, error: String?) {
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val prev = reads[path]
        // a fresh answer; a kept answer that came with a failure (the feed's own stale copy); or no answer, where the previous copy stays
        val next = when {
            body != null && error == null -> HealthBoard.Read(body, now)
            body != null -> HealthBoard.Read(body, prev?.at ?: 0L, error)
            else -> HealthBoard.Read(prev?.body, prev?.at ?: 0L, error ?: "not read")
        }
        reads = reads + (path to next)
        answered[path] = now
        if (body != null && error == null && body.length < MAX_KEPT) runCatching { prefs(ctx).edit().putString("b:$path", body).putLong("t:$path", now).apply() }
    }

    /** Ask every source of [paths] that is due ([force] = all of them); each answer lands in [reads] as it arrives. */
    suspend fun refresh(ctx: Context, paths: List<String>, force: Boolean) {
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val due = paths.filter { force || now - (answered[it] ?: 0L) >= TTL_MS }
        if (due.isEmpty()) return
        running += 1
        busy = true
        try {
            val src = ApiFleetLive(ctx)
            coroutineScope {
                val api = due.filter { !it.startsWith(HealthBoard.GITHUB) }.map { path ->
                    async {
                        when (val r = src.get(path)) {
                            is FleetLive.Result.Body -> put(ctx, path, r.text, null)
                            is FleetLive.Result.Failed -> put(ctx, path, null, r.why)
                        }
                    }
                }
                val catalog = async { runCatching { ContainersSource.refresh(src) } }
                val workflows = async {
                    due.filter { it.startsWith(WORKFLOW_PREFIX) }.forEachIndexed { n, path ->
                        if (n > 0) delay(GitHubFeed.STAGGER_MS)
                        val f = GitHubFeedLoad.workflowRuns(ctx, EnginesModel.INFRA_OWNER, EnginesModel.INFRA_NAME, path.removePrefix(WORKFLOW_PREFIX).removeSuffix("/runs"), 10)
                        put(ctx, path, f.body, if (f.status == GitHubFeed.Status.OK && f.body != null) null else "${f.status.name}: GitHub was not read from this phone")
                    }
                }
                api.awaitAll()
                catalog.await()
                workflows.await()
            }
        } finally {
            running -= 1
            busy = running > 0
        }
    }
}
