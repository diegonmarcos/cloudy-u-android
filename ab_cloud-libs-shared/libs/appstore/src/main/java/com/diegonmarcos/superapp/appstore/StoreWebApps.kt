package com.diegonmarcos.superapp.appstore

import org.json.JSONObject

/**
 * #2359 Cloud > Releases > WebApps, the data half (pure): the status the SuperApp's web-apps provider answers (libs:webengine
 * WebAppsModel, the same JSON this reads in its test), as rows, filters and header totals.
 */
object StoreWebApps {
    const val SUPERAPP = "com.diegonmarcos.superapp"
    const val AUTHORITY = "$SUPERAPP.webapps"
    const val OPEN_BASE = "https://diegonmarcos.github.io/cloud-web/apps/"

    data class Row(
        val id: String, val version: String, val commit: String, val publishedAt: String, val cached: Boolean, val cachedCommit: String,
        val updatedAt: Long, val codeBytes: Long, val dataBytes: Long, val totalBytes: Long, val state: String,
    ) {
        val outdated get() = state == "outdated"
        val stateLabel get() = when (state) { "current" -> "current"; "outdated" -> "outdated"; "not_cached" -> "not cached"; else -> "not published" }
    }

    data class Status(val at: Long, val busy: String, val error: String, val rows: List<Row>)

    fun parse(json: String): Status {
        val o = JSONObject(json)
        val apps = o.optJSONArray("apps")
        val rows = (0 until (apps?.length() ?: 0)).map { i ->
            val a = apps!!.getJSONObject(i)
            val p = a.optJSONObject("published")
            Row(a.getString("id"), p?.optString("version").orEmpty(), p?.optString("commit").orEmpty(), p?.optString("published_at").orEmpty(),
                a.optBoolean("cached"), a.optString("cached_commit"), a.optLong("updated_at"),
                a.optLong("wasm_bytes") + a.optLong("asset_bytes"), a.optLong("data_bytes"), a.optLong("total_bytes"), a.optString("state"))
        }
        return Status(o.optLong("at"), o.optString("busy"), o.optString("error"), rows)
    }

    /** The Apps tab's four filters: All, Updates (outdated), Missing (not cached), Installed (cached). */
    fun inFilter(r: Row, filter: Int): Boolean = when (filter) {
        1 -> r.outdated
        2 -> !r.cached
        3 -> r.cached
        else -> true
    }

    fun totals(rows: List<Row>, human: (Long) -> String): String =
        "${rows.size} apps · cached ${rows.count { it.cached }} · outdated ${rows.count { it.outdated }} · ${human(rows.sumOf { it.totalBytes })}"
}
