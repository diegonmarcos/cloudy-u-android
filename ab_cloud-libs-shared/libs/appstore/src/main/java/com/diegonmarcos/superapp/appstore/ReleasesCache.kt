package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.Fleet
import org.json.JSONObject

/**
 * #2141 The Releases page's data (each fleet app's installed / update-available / missing state, the answer of the registries and release
 * assets) kept on disk in [RemoteCache] with its fetched-at time, so the page draws the last known statuses the moment it opens ("as of
 * 09:13 (5 min ago)") while the live pass refreshes them. A failed check (offline, registry refused, doze) never overwrites a known status
 * with its error: [keep] says when the previous status stands, and the page shows the error beside it. An Error state is never persisted.
 */
internal object ReleasesCache {
    const val KEY = "releases-states"

    class Restored(val states: Map<String, Fleet.State>, val at: Long)

    private val live = LinkedHashMap<String, Fleet.State>()
    @Volatile private var lastAt = 0L

    fun encode(states: Map<String, Fleet.State>, at: Long): String {
        val o = JSONObject().put("at", at)
        val m = JSONObject()
        for ((id, s) in states) {
            val j = when (s) {
                is Fleet.State.Installed -> JSONObject().put("k", "installed").put("vn", s.versionName).put("vc", s.versionCode).put("sha", s.sha12)
                is Fleet.State.UpdateAvailable -> JSONObject().put("k", "update").put("vn", s.versionName ?: JSONObject.NULL).put("rd", s.remoteDigest12).put("src", s.source)
                is Fleet.State.Missing -> JSONObject().put("k", "missing")
                is Fleet.State.Blocked -> JSONObject().put("k", "blocked")
                is Fleet.State.Error -> continue
            }
            m.put(id, j.put("b", s.bytes))
        }
        return o.put("states", m).toString()
    }

    fun decode(text: String): Restored? = runCatching {
        val o = JSONObject(text)
        val m = o.getJSONObject("states")
        val out = LinkedHashMap<String, Fleet.State>()
        for (id in m.keys()) {
            val j = m.getJSONObject(id); val b = j.optLong("b", 0L)
            val s: Fleet.State = when (j.getString("k")) {
                "installed" -> Fleet.State.Installed(j.optString("vn"), j.optLong("vc"), j.optString("sha"), b)
                "update" -> Fleet.State.UpdateAvailable(if (j.isNull("vn")) null else j.optString("vn"), j.optString("rd"), b, j.optString("src"))
                "missing" -> Fleet.State.Missing(b)
                "blocked" -> Fleet.State.Blocked()
                else -> continue
            }
            out[id] = s
        }
        Restored(out, o.getLong("at"))
    }.getOrNull()

    /** The persisted statuses, or null when none were ever saved. */
    fun restore(): Restored? = RemoteCache.get(KEY)?.let { e -> decode(e.body)?.let { Restored(it.states, e.fetchedAt) } }

    /** One app's fresh status: remembered and the whole table rewritten (small: a line per app). Error states are not recorded. */
    @Synchronized fun record(id: String, s: Fleet.State, now: Long = System.currentTimeMillis() / 1000) {
        if (s is Fleet.State.Error) return
        if (live.isEmpty()) restore()?.let { live.putAll(it.states) }
        live[id] = s; lastAt = now
        RemoteCache.put(KEY, null, encode(live, now), now)
    }

    /** True when a failed check [fresh] must not replace the status [previous] that is already known (an Error never replaces a real status). */
    fun keep(previous: Fleet.State?, fresh: Fleet.State): Boolean = fresh is Fleet.State.Error && previous != null && previous !is Fleet.State.Error

    /** Test hook: forget the in-memory table. */
    @Synchronized fun reset() { live.clear(); lastAt = 0L }
}
