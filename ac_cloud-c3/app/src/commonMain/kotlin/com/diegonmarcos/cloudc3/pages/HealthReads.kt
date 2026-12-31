package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Where the Health answers live on one platform: the kept copies and the two live sources. */
interface HealthKeep {
    fun kept(path: String): HealthBoard.Read?
    fun keep(path: String, body: String, at: Long)
    /** c3-infra-api, for every source that is not GitHub's. */
    fun live(): FleetLive
    /** One test workflow's runs from GitHub's public API: the body (null when none) and why it is not fresh (null when it is). */
    suspend fun workflow(file: String): Pair<String?, String?>
}

/**
 * #2155 What the five Health pages share: every source's last answer ([reads], by path, [HealthBoard.sources]), kept across page switches and
 * across launches. CACHE FIRST: [prime] shows the kept copy with the time it was taken, [refresh] then asks again; a failed refresh keeps the
 * copy and records the real error beside it ([HealthBoard.Read.error]), it never blanks a page and never passes an old answer off as new.
 */
open class HealthReads {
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
    private val ttlMs = 45_000L
    private val maxKept = 400_000
    private val workflowPrefix = HealthBoard.GITHUB + "actions/workflows/"
    private val answered = HashMap<String, Long>()

    /** The kept copy of every source of [paths] that has no read yet. */
    fun prime(keep: HealthKeep, paths: List<String>) {
        val kept = paths.filter { it !in reads }.mapNotNull { path -> keep.kept(path)?.let { path to it } }
        if (kept.isNotEmpty()) reads = reads + kept
    }

    private fun put(keep: HealthKeep, path: String, body: String?, error: String?) {
        val now = C3Clock.nowMs()
        val prev = reads[path]
        // a fresh answer; a kept answer that came with a failure (the feed's own stale copy); or no answer, where the previous copy stays
        val next = when {
            body != null && error == null -> HealthBoard.Read(body, now)
            body != null -> HealthBoard.Read(body, prev?.at ?: 0L, error)
            else -> HealthBoard.Read(prev?.body, prev?.at ?: 0L, error ?: "not read")
        }
        reads = reads + (path to next)
        answered[path] = now
        if (body != null && error == null && body.length < maxKept) runCatching { keep.keep(path, body, now) }
    }

    /** Ask every source of [paths] that is due ([force] = all of them); each answer lands in [reads] as it arrives. */
    suspend fun refresh(keep: HealthKeep, paths: List<String>, force: Boolean) {
        val now = C3Clock.nowMs()
        val due = paths.filter { force || now - (answered[it] ?: 0L) >= ttlMs }
        if (due.isEmpty()) return
        running += 1
        busy = true
        try {
            val src = keep.live()
            coroutineScope {
                val api = due.filter { !it.startsWith(HealthBoard.GITHUB) }.map { path ->
                    async {
                        when (val r = src.get(path)) {
                            is FleetLive.Result.Body -> put(keep, path, r.text, null)
                            is FleetLive.Result.Failed -> put(keep, path, null, r.why)
                        }
                    }
                }
                val catalog = async { runCatching { ContainersSource.refresh(src) } }
                val workflows = async {
                    due.filter { it.startsWith(workflowPrefix) }.forEachIndexed { n, path ->
                        if (n > 0) delay(GitHubFeed.STAGGER_MS)
                        val (text, why) = keep.workflow(path.removePrefix(workflowPrefix).removeSuffix("/runs"))
                        put(keep, path, text, why)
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
