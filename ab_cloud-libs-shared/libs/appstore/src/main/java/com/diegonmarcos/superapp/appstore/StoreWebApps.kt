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
        /** #2454 why the caches / the data could not be read; "" = they were read. */
        val cacheError: String = "", val dataError: String = "",
    ) {
        val outdated get() = state == "outdated"
        val stateLabel get() = if (cacheError.isNotEmpty()) "not available" else when (state) { "current" -> "current"; "outdated" -> "outdated"; "not_cached" -> "not cached"; else -> "not published" }
    }

    data class Status(val at: Long, val busy: String, val error: String, val rows: List<Row>)

    fun parse(json: String): Status {
        val o = JSONObject(json)
        val apps = o.optJSONArray("apps")
        val rows = (0 until (apps?.length() ?: 0)).map { i ->
            val a = apps!!.getJSONObject(i)
            val p = a.optJSONObject("published")
            Row(a.getString("id"), p?.optString("version").orEmpty(), p?.optString("commit").orEmpty(), p?.optString("published_at").orEmpty(),
                a.optBoolean("cached"), a.optString("cached_commit"), a.optLong("cached_at"),
                a.optLong("wasm_bytes") + a.optLong("asset_bytes"), a.optLong("data_bytes"), a.optLong("total_bytes"), a.optString("state"),
                a.optString("cache_error"), a.optString("data_error"))
        }
        return Status(o.optLong("at"), o.optString("busy"), o.optString("error"), rows)
    }

    /** The Apps tab's four filters: All, Updates (outdated), Missing (not cached), Installed (cached). */
    fun inFilter(r: Row, filter: Int): Boolean = when (filter) {
        1 -> r.outdated
        2 -> !r.cached && r.cacheError.isEmpty()
        3 -> r.cached
        else -> true
    }

    fun totals(rows: List<Row>, human: (Long) -> String): String {
        val unread = rows.count { it.cacheError.isNotEmpty() || it.dataError.isNotEmpty() }
        return "${rows.size} apps · cached ${rows.count { it.cached }} · outdated ${rows.count { it.outdated }} · ${human(rows.sumOf { it.totalBytes })}" +
            (if (unread > 0) " · $unread not available" else "")
    }

    /** #2454 one column of the one-line row, left to right; its width is [StoreDensity.WEB_COLUMNS] at the same index. */
    enum class Col(val head: String, val numeric: Boolean = false) {
        DOT(""), APP("App"), STATE("State"), PUB("Pub."), DATE("Date"), CACHED("Cached"),
        WASM("Wasm", true), DATA("Data", true), TOTAL("Total", true), CHEVRON("")
    }

    private const val NONE = "—"
    private const val UNREAD = "n/a"

    /** The row's text per column. [human] formats a byte count; the column drops its space and trailing B ("11.0M"). */
    fun cells(r: Row, open: Boolean, human: (Long) -> String): Map<Col, String> {
        fun size(n: Long, unread: Boolean) = if (unread) UNREAD else if (n == 0L) "0" else human(n).replace(" ", "").removeSuffix("B")
        return mapOf(
            Col.DOT to if (r.cached) "●" else "◯",
            Col.APP to r.id,
            Col.STATE to r.stateLabel,
            Col.PUB to if (r.commit.isEmpty()) NONE else r.version,
            Col.DATE to r.publishedAt.drop(5).take(5).ifEmpty { NONE },
            Col.CACHED to if (r.cacheError.isNotEmpty()) UNREAD else if (!r.cached) NONE else r.cachedCommit.take(6),
            Col.WASM to size(r.codeBytes, r.cacheError.isNotEmpty()),
            Col.DATA to size(r.dataBytes, r.dataError.isNotEmpty()),
            Col.TOTAL to size(r.totalBytes, r.cacheError.isNotEmpty() || r.dataError.isNotEmpty()),
            Col.CHEVRON to if (open) "⌄" else "›",
        )
    }

    /** The details row: every value in full, including what a column cuts. [time] formats the cache's write time. */
    fun details(r: Row, human: (Long) -> String, time: (Long) -> String): List<String> {
        fun size(n: Long, why: String) = if (why.isEmpty()) human(n) else "not available ($why)"
        val published = if (r.commit.isEmpty()) "not published" else "published ${r.version} ${r.publishedAt.take(10)} · ${r.commit.take(8)}"
        val cached = if (r.cacheError.isNotEmpty()) "cache not available (${r.cacheError})"
            else if (!r.cached) "not cached" else "cached ${r.cachedCommit.take(8)} ${time(r.updatedAt)}"
        return listOf(
            "${r.id} · ${r.stateLabel}", published, cached,
            "wasm+assets ${size(r.codeBytes, r.cacheError)} · data ${size(r.dataBytes, r.dataError)} · " +
                "total ${size(r.totalBytes, r.cacheError.ifEmpty { r.dataError })}",
        )
    }

    /** The page's header: when the figures were really measured. */
    fun measured(at: Long, now: Long, clock: (Long) -> String, ago: (Long, Long) -> String): String =
        if (at <= 0L) "not measured yet"
        else "measured ${clock(at / 1000)} (${ago(now / 1000, at / 1000)}) · after every web app open"
}
