package com.diegonmarcos.superapp.appstore

import java.util.TimeZone

/**
 * #2141 Workflow > Apps: each app's OWN Ship workflow status, CACHE-FIRST. One [Row] per app holds the latest run and the last
 * successful run of that workflow (GitHub's per-workflow endpoints, never the repo-wide last-200 list, which other workflows crowd out),
 * the time they were confirmed, and the error of the last refresh. THE INVARIANT: a failed or rate-limited refresh never replaces good data;
 * it only adds [Row.error], drawn as a small note beside the cached value. The data is persisted by [RemoteCache] (ETag, fetch time), so a
 * row paints at once on open and after a process restart.
 */
internal object AppShip {
    /** [latest]/[ok] as last read; [at] when GitHub last confirmed them; [error] why the last refresh failed (null = it worked); [read] a successful read happened (so null runs mean "never built"). */
    class Row(val latest: GhActions.Run?, val ok: GhActions.Run?, val at: Long?, val error: String?, val read: Boolean) {
        val never: Boolean get() = read && latest == null
    }

    const val TTL_S = 300L

    /** The persisted answer for [file] (no network), or null when this device never read it. */
    fun cached(file: String): Row? {
        val s = runCatching { GhActions.reading(true) { GhActions.shipRuns(file) } }.getOrNull() ?: return null
        return Row(s.value.latest, s.value.ok, s.at, null, true)
    }

    /** One refresh over the network. Success replaces; failure keeps [prev]'s data and records the explained error. */
    fun refresh(prev: Row?, file: String): Row {
        val r = runCatching { GhActions.reading(false) { GhActions.shipRuns(file) } }
        return merge(prev, r.map { Row(it.value.latest, it.value.ok, it.at, null, true) }, file)
    }

    /** The merge rule alone (pure): [got] is the outcome of a refresh. */
    fun merge(prev: Row?, got: Result<Row>, file: String): Row = got.fold({ it }, { e ->
        val why = if (e is SourceResolver.HttpStatus && e.code == 404 && !e.quota) "workflow file $file was not found on GitHub" else FeedViewer.explain(e)
        Row(prev?.latest, prev?.ok, prev?.at, why, prev?.read ?: false)
    })

    /** A copy of [row] carrying [error] and nothing else changed (the refresh was skipped, e.g. the quota is closed). */
    fun withError(row: Row?, error: String) = Row(row?.latest, row?.ok, row?.at, error, row?.read ?: false)

    /** True when [file]'s cached read is younger than [ttl]: a timer cycle skips it (a manual refresh does not ask). */
    fun fresh(file: String, now: Long, ttl: Long = TTL_S): Boolean =
        RemoteCache.get(GhActions.shipLatestUrl(file))?.let { now - it.fetchedAt < ttl } ?: false

    private fun runWord(r: GhActions.Run) = if (r.status == "completed") r.conclusion ?: "completed" else r.status

    /** The right-hand word of the row: the latest run's state, or why there is none. Never "no run in the last N runs". */
    fun headline(row: Row?): String = when {
        row == null -> "reading…"
        row.latest != null -> runWord(row.latest)
        row.never -> "never built"
        else -> "not read yet"
    }

    /** The last-successful line; the same fields as before (date, run, queued, built). */
    fun lastOkText(row: Row?, tz: TimeZone = TimeZone.getDefault()): String {
        val ok = row?.ok
        return when {
            ok != null -> "last successful build ${ok.updatedAt?.let { GhActions.dateTime(it, tz) } ?: "—"} (run #${ok.number}) · queued ${GhActions.duration(if (ok.createdAt != null && ok.startedAt != null) ok.startedAt - ok.createdAt else null)} · built ${GhActions.duration(if (ok.startedAt != null && ok.updatedAt != null) ok.updatedAt - ok.startedAt else null)}"
            row == null -> "reading…"
            row.never -> "never built: this Ship workflow has no run on main yet"
            row.read -> "no successful build yet (its latest run did not succeed)"
            else -> "not read yet"
        }
    }

    /** The small as-of / error note beside the cached values, or null when there is nothing to add. */
    fun note(row: Row?, tz: TimeZone = TimeZone.getDefault()): String? {
        if (row == null) return null
        val stamp = row.at?.let { "as of ${StoreStale.clockText(it, tz)}" }
        return listOfNotNull(stamp, row.error?.let { "refresh failed: $it" }).joinToString(" · ").ifEmpty { null }
    }
}
