package com.diegonmarcos.cloudlib.webengine

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2359 what the measurement page read (caches, sizes, data) plus each published manifest, as the status Cloud Store reads over IPC.
 * The state comes from the REAL cache: an app is current only when a complete cache of the published commit is on the device.
 */
object WebAppsModel {
    const val CURRENT = "current"
    const val OUTDATED = "outdated"
    const val NOT_CACHED = "not_cached"
    const val NOT_PUBLISHED = "not_published"

    fun state(publishedCommit: String?, cachedCommit: String?): String = when {
        publishedCommit.isNullOrBlank() -> NOT_PUBLISHED
        cachedCommit.isNullOrBlank() -> NOT_CACHED
        cachedCommit == publishedCommit -> CURRENT
        else -> OUTDATED
    }

    /** [raw] = measure.html's reply; [previous] = the last status (keeps the published side of an app whose manifest could not be asked). */
    fun status(raw: JSONObject, previous: JSONObject?, at: Long): JSONObject {
        val before = HashMap<String, JSONObject>()
        previous?.optJSONArray("apps")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { before[it.getString("id")] = it } }
        val out = JSONArray()
        val apps = raw.optJSONArray("apps") ?: JSONArray()
        for (i in 0 until apps.length()) {
            val a = apps.getJSONObject(i)
            val id = a.getString("id")
            val manifest = a.optJSONObject("manifest")
            val published = manifest?.let { m ->
                var bytes = 0L
                m.optJSONArray("files")?.let { f -> for (k in 0 until f.length()) bytes += f.getJSONObject(k).optLong("size") }
                JSONObject().put("version", m.optString("version")).put("commit", m.optString("commit"))
                    .put("published_at", m.optString("published_at")).put("bytes", bytes)
            } ?: before[id]?.optJSONObject("published").takeIf { a.optBoolean("offline") }
            var cached: JSONObject? = null
            var wasm = 0L
            var assets = 0L
            val caches = a.optJSONArray("caches") ?: JSONArray()
            for (k in 0 until caches.length()) {
                val c = caches.getJSONObject(k)
                wasm += c.optLong("wasm"); assets += c.optLong("assets")
                val done = c.optJSONObject("complete") ?: continue
                if (cached == null || done.optLong("updated_at") > cached.optLong("updated_at")) cached = done
            }
            val data = a.optLong("data")
            val commit = cached?.optString("commit")
            out.put(JSONObject().put("id", id).put("published", published ?: JSONObject.NULL)
                .put("cached", cached != null).put("cached_commit", commit ?: "").put("cached_at", cached?.optLong("updated_at") ?: 0L)
                .put("wasm_bytes", wasm).put("asset_bytes", assets).put("data_bytes", data).put("total_bytes", wasm + assets + data)
                .put("state", state(published?.optString("commit"), commit))
                .put("cache_error", a.optString("cache_error")).put("data_error", a.optString("data_error")))
        }
        return JSONObject().put("v", 1).put("at", at).put("usage_bytes", raw.optLong("usage")).put("apps", out)
    }
}
