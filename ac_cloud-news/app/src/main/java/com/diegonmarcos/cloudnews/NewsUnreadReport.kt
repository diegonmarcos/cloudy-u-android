package com.diegonmarcos.cloudnews

import android.content.Context
import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.devtools.UnreadReport
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * #2093 Cloud News' report for the fleet door (`unread/report`), the data of the SuperApp's Notify > Boards > Inboxes RSS table. Cloud News keeps no
 * per-article read mark (it is a reader over cached feeds), so "unread" is stated for what it is: the cached articles that arrived AFTER the last time
 * the app was left ([markSeen], MainActivity.onStop), per channel of the active source, exact (no window). The first ever report counts none and
 * starts the clock. [build] and [parseSeen] are pure (NewsUnreadReportTest); [read] asks the news engine through the same [NewsBridge] the page uses.
 */
object NewsUnreadReport {
    private const val PREFS = "news_unread"
    private const val KEY_SEEN = "seen_ms"
    private const val ALL = "__all::channels__"
    private val SEEN: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

    /** One channel and the `seendate` of each of its cached articles. */
    data class Channel(val id: String, val label: String, val seendates: List<String>)

    /** The time of a GDELT/RSS `seendate` (`yyyyMMdd'T'HHmmss'Z'`, UTC), or 0 when it does not parse. */
    fun parseSeen(s: String): Long = runCatching { LocalDateTime.parse(s, SEEN).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrDefault(0L)

    fun build(sourceLabel: String, channels: List<Channel>, since: Long, now: Long, note: String = ""): UnreadReport.Report {
        val rows = channels.filter { it.id != ALL && !it.id.startsWith("__") }.map { c ->
            val fresh = c.seendates.map(::parseSeen).filter { it > since }
            UnreadReport.Row(c.label.ifBlank { c.id }, fresh.size, fresh.maxOrNull() ?: 0L, "feed", PageLink.target("channel", c.id))
        }.filter { it.unread > 0 }.sortedWith(compareByDescending<UnreadReport.Row> { it.unread }.thenBy { it.name })
        return UnreadReport.Report("cloud-news", "Cloud News: cached articles newer than the last time the app was left", now,
            listOf(UnreadReport.Group(sourceLabel, "feed", rows, "")), note)
    }

    fun markSeen(ctx: Context, now: Long = System.currentTimeMillis()) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_SEEN, now).apply()
    }

    fun read(ctx: Context): UnreadReport.Report? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val since = prefs.getLong(KEY_SEEN, 0L)
        if (since == 0L) { markSeen(ctx, now); return build("Cloud News", emptyList(), now, now, "First report: counting starts now.") }
        val bridge = NewsBridge(ctx)
        val sources = runCatching { JSONArray(bridge.sources()) }.getOrNull() ?: return null
        val active = runCatching { JSONObject(bridge.activeSource()).optString("id") }.getOrDefault("")
        val src = (0 until sources.length()).map { sources.getJSONObject(it) }.firstOrNull { it.optString("id") == active } ?: sources.optJSONObject(0) ?: return null
        val chans = src.optJSONArray("channels") ?: JSONArray()
        val channels = (0 until chans.length()).map { chans.getJSONObject(it) }.map { c ->
            val arts = runCatching { JSONArray(bridge.articles(c.optString("id"), "1000")) }.getOrNull() ?: JSONArray()
            Channel(c.optString("id"), c.optString("label"), (0 until arts.length()).map { arts.getJSONObject(it).optString("seendate") })
        }
        return build(src.optString("label", "Cloud News"), channels, since, now)
    }
}
