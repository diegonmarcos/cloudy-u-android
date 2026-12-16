package com.diegonmarcos.superapp.appstore

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * #2141 STALE-WHILE-REVALIDATE, as pure rules shared by every remote view of the Cloud page (Workflow's Repos / Commits / Actions,
 * Releases' status, Drive's cloud half). A view holds one [Shown]: the last data it has (from the persistent [RemoteCache] at first, then
 * from the network), when that data was confirmed ([Shown.at]), and the real error of the last refresh. THE INVARIANT: a failed refresh
 * never removes data; it only adds [Shown.error], which the view draws as a banner beside the data. An error-only page exists only when
 * there has never been any data.
 */
internal object StoreStale {
    class Shown<T>(
        val value: T? = null,
        /** epoch seconds the data was last confirmed by its source */
        val at: Long? = null,
        /** the real error of the last refresh, in [FeedViewer.explain]'s words (quota carries when it refills); null = the last refresh worked */
        val error: String? = null,
        val busy: Boolean = false,
        /** the data on screen is the persisted copy and the live read has not answered (yet) */
        val fromCache: Boolean = false,
    ) {
        fun copy(value: T? = this.value, at: Long? = this.at, error: String? = this.error, busy: Boolean = this.busy, fromCache: Boolean = this.fromCache) =
            Shown(value, at, error, busy, fromCache)
    }

    /** The persisted answer arrived: draw it at once (nothing replaces data that is already on screen). */
    fun <T> cached(prev: Shown<T>, got: GhActions.Stamped<T>?): Shown<T> =
        if (got == null || prev.value != null) prev else Shown(got.value, got.at, prev.error, prev.busy, fromCache = true)

    /** The live refresh ended. Success replaces the data and clears the error; failure KEEPS the data and records the error. */
    fun <T> live(prev: Shown<T>, r: Result<GhActions.Stamped<T>>, explain: (Throwable) -> String): Shown<T> =
        r.fold({ Shown(it.value, it.at, null, false, false) }, { Shown(prev.value, prev.at, explain(it), false, prev.fromCache) })

    fun clockText(epochSeconds: Long, tz: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("HH:mm", Locale.ENGLISH).also { it.timeZone = tz }.format(Date(epochSeconds * 1000))

    /** "as of 09:13 (5 min ago)"; "not read yet" before any data. */
    fun asOf(now: Long, at: Long?, tz: TimeZone = TimeZone.getDefault()): String =
        if (at == null) "not read yet" else "as of ${clockText(at, tz)} (${GhActions.ago(now, at)})"

    /** The status line over a view: the as-of text, and what is going on. */
    fun line(s: Shown<*>, now: Long, tz: TimeZone = TimeZone.getDefault()): String = buildString {
        append(asOf(now, s.at, tz))
        if (s.busy) append(if (s.fromCache) " · saved copy, refreshing…" else " · refreshing…")
        else if (s.error != null) append(" · refresh failed")
    }

    /** The non-blocking banner, or null when the last refresh worked. With data: says the data on screen is the last good read. */
    fun banner(s: Shown<*>, now: Long, tz: TimeZone = TimeZone.getDefault()): String? {
        val e = s.error ?: return null
        return if (s.value != null) "Showing the last good read, ${asOf(now, s.at, tz)}. $e" else e
    }
}
