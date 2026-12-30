package com.diegonmarcos.cloudnews

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The News tab's words, the same as the page's (held by FeedTabParityTest). */
object FeedText {
    const val TITLE = "News"
    const val RSS = "RSS"
    const val TWEETS = "Tweets"
    const val CARDS = "Cards"
    const val TRENDS = "Trends"
    const val MORE = "More…"
    const val CHANNELS = "Channels"
    const val SEARCH = "Search channels…"
    const val NO_MATCH = "No channels match."
    const val LOADING = "Loading…"
    const val EMPTY_SETTLED = "No articles for this channel."
    const val EMPTY = "No articles yet."
    const val LOAD_MORE = "Load more"
    const val DEMO_BANNER = "Demo data — not real headlines."
    const val DEMO_OFF = "Turn off"
    const val REFRESH_FAILED = "Refresh finished with "
    const val SWITCH_SOURCE_FAILED = "Could not switch source"
    const val SWITCH_CHANNEL_FAILED = "Could not switch channel"
    const val ALL_DONE = "All caught up"
    const val DONE_LEAD = "You’ve gone through all "
    const val DONE_TAIL = " articles in this channel."
    const val PREVIOUS = "Previous"
    const val NEXT = "Next"
    const val SAVE = "Save"
    const val SAVED = "Saved ✓"
    const val CALENDAR = "Calendar"
    const val ADD_CALENDAR = "Add calendar"
    const val SHEET_TITLE = "Add to calendar"
    const val SHEET_FOUND_LEAD = "Found “"
    const val SHEET_FOUND_TAIL = "” in the headline — check it below."
    const val SHEET_NOT_FOUND = "No date found in the headline. Defaulted to when it was published — pick the right one."
    const val DATE = "Date"
    const val TIME = "Time"
    const val ALL_DAY = "All day"
    const val CANCEL = "Cancel"
    const val ADD = "Add"
    const val UNAVAILABLE = "Not available for this source"
    const val UNAVAILABLE_LEAD = "Tone and timeline data are only available from the self-hosted GDELT source. "
    const val UNAVAILABLE_TAIL = " does not provide it — switch source in Configs to see trends."
    const val TONE_OVER_TIME = "Tone over time"
    const val TONE_DISTRIBUTION = "Tone distribution"
    const val NO_TIMELINE_CAP = "This source doesn’t provide timeline data."
    const val NO_TIMELINE = "No timeline data."
    const val NO_TONE_CAP = "This source doesn’t provide tone data."
    const val NO_TONE = "No tone data for this topic yet."
    const val POSITIVE = "Most positive"
    const val NEGATIVE = "Most negative"
}

/** The page's localStorage keys the tab reads and writes. */
object FeedKeys {
    const val VIEW = "cn.feedView"
    const val DEMO = "cn.demoMode"
    const val RECENTS = "cn.recentChannels"
}

/** Channel counts at or below this are a plain pill row; above, the active one, the recents and More. */
const val CHANNEL_INLINE_MAX = 12
const val CHANNEL_RECENTS_MAX = 5
const val FEED_PAGE = 50

data class FeedChannel(val id: String, val label: String, val group: String)

data class FeedSource(
    val id: String, val label: String, val capabilities: List<String>, val channels: List<FeedChannel>,
    val kind: String = "", val requiresMesh: Boolean = false,
)

data class FeedTopic(
    val topic: String, val label: String, val articleCount: Int = 0, val avgTone: Double = 0.0, val enabled: Boolean = true,
)

data class TrendPoint(val date: String, val value: Double)

data class ToneRow(val url: String, val title: String, val tone: Double, val domain: String)

private fun JsonElement?.field(key: String): String = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.content.orEmpty()

private fun JsonElement?.rows(): List<JsonObject> = (this as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

fun sourcesOf(raw: String): List<FeedSource> = bridgeAnswer(raw).rows().map { s ->
    FeedSource(
        id = s.field("id"),
        label = s.field("label"),
        capabilities = (s["capabilities"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
        channels = s["channels"].rows().map { FeedChannel(it.field("id"), it.field("label"), it.field("group")) },
        kind = s.field("kind"),
        requiresMesh = s.field("requiresMesh") == "true",
    )
}

/** The `id` of `activeSource()` / `activeChannel()`. */
fun idOf(raw: String): String = bridgeAnswer(raw).field("id")

fun topicsOf(raw: String): List<FeedTopic> = bridgeAnswer(raw).rows().map {
    FeedTopic(it.field("topic"), it.field("label"), it.field("articleCount").toIntOrNull() ?: 0, it.field("avgTone").toDoubleOrNull() ?: 0.0, it.field("enabled") != "false")
}

fun timelineOf(raw: String): List<TrendPoint> = bridgeAnswer(raw).rows().map { TrendPoint(it.field("date"), it.field("value").toDoubleOrNull() ?: 0.0) }

fun toneRowsOf(raw: String): List<ToneRow> =
    bridgeAnswer(raw).rows().map { ToneRow(it.field("url"), it.field("title"), it.field("tone").toDoubleOrNull() ?: 0.0, it.field("domain")) }

/** `{ok, error}` answers: throws with the reason when the engine said no. */
fun requireOk(raw: String) {
    val answer = bridgeAnswer(raw)
    check(answer.field("ok") != "false") { answer.field("error") }
}

/** Above [CHANNEL_INLINE_MAX]: the active channel, then the source's recents, unknown ids dropped. */
fun channelShortlist(channels: List<FeedChannel>, active: String, recents: List<String>): List<FeedChannel> {
    val byId = channels.associateBy { it.id }
    return (listOf(active) + recents).distinct().mapNotNull { byId[it] }
}

private fun recentsObject(stored: String?): JsonObject = runCatching { Json.parseToJsonElement(stored ?: "{}") as JsonObject }.getOrElse { JsonObject(emptyMap()) }

fun recentsOf(stored: String?, source: String): List<String> =
    (recentsObject(stored)[source] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }

fun pushRecent(stored: String?, source: String, channel: String): String {
    val list = (listOf(channel) + recentsOf(stored, source).filter { it != channel }).take(CHANNEL_RECENTS_MAX)
    val all = recentsObject(stored).toMutableMap()
    all[source] = buildJsonArray { list.forEach { add(JsonPrimitive(it)) } }
    return JsonObject(all).toString()
}

/** The picker's rows: filtered by label or id, sectioned by group in first-seen order (one unnamed section without groups). */
fun pickerSections(channels: List<FeedChannel>, query: String): List<Pair<String, List<FeedChannel>>> {
    val q = query.trim().lowercase()
    val items = channels.filter { q.isEmpty() || q in it.label.lowercase() || q in it.id.lowercase() }
    if (items.isEmpty()) return emptyList()
    return items.groupBy { it.group }.toList()
}

/** A channel's cache is stale after the refresh interval; anything unknown counts as stale. */
fun cacheStale(config: String, status: String, now: Long): Boolean {
    val every = runCatching { bridgeAnswer(config).field("refreshSeconds").toLong() }.getOrNull() ?: return true
    val last = runCatching { bridgeAnswer(status).field("lastFetch").toLong() }.getOrNull() ?: return true
    return every <= 0L || last <= 0L || now - last > every * 1000
}

/** What `refreshStatus()` says: still running, and the failures of the finished run. */
data class RefreshState(val running: Boolean, val failure: String?)

fun refreshStateOf(raw: String): RefreshState {
    val s = bridgeAnswer(raw) as? JsonObject
    val failed = s.field("failed").toIntOrNull() ?: 0
    val messages = (s?.get("messages") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(" ")
    val failure = if (failed == 0) {
        null
    } else {
        FeedText.REFRESH_FAILED + "$failed failure" + (if (failed == 1) "" else "s") + if (messages.isNotEmpty()) ": $messages" else "."
    }
    return RefreshState(s.field("running") == "true", failure)
}

/** (most positive, most negative): up to five of each, never more than half the rows but at least one. */
fun toneExtremes(rows: List<ToneRow>): Pair<List<ToneRow>, List<ToneRow>> {
    val sorted = rows.sortedByDescending { it.tone }
    val half = (rows.size / 2).coerceIn(1, 5)
    return sorted.take(half) to sorted.takeLast(half).reversed()
}

private val MONTH_KEYS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val WEEKDAY_KEYS = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")

/** A date read out of a headline: [matched] is shown back so a bad guess is obvious. */
data class ParsedDate(val ms: Long, val allDay: Boolean, val matched: String)

private val CLOCK_12 = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""")
private val CLOCK_24 = Regex("""\b(\d{1,2}):(\d{2})\b""")
private val ISO_DAY = Regex("""(\d{4})-(\d{2})-(\d{2})""")

private fun clockOf(s: String): Pair<Int, Int>? {
    CLOCK_12.find(s)?.let { m ->
        val hour = m.groupValues[1].toInt() % 12 + if (m.groupValues[3] == "pm") 12 else 0
        return hour to (m.groupValues[2].toIntOrNull() ?: 0)
    }
    val m = CLOCK_24.find(s) ?: return null
    val (h, min) = m.groupValues[1].toInt() to m.groupValues[2].toInt()
    return if (h < 24 && min < 60) h to min else null
}

/** Day [day] of a month, overflowing into the next one as the page's `new Date(y, m, d)` does. */
private fun dayIn(year: Int, month: Int, day: Int): LocalDate = LocalDate(year, month, 1).plus(day - 1, DateTimeUnit.DAY)

private fun finish(day: LocalDate, time: Pair<Int, Int>?, matched: String, zone: TimeZone): ParsedDate {
    val (h, min) = time ?: (0 to 0)
    // hours past 23 roll into the next day, as the page's Date does
    val at = LocalDateTime(day.year, day.month, day.day, 0, 0).toInstant(zone).toEpochMilliseconds() + (h * 60L + min) * 60_000
    return ParsedDate(at, time == null, matched)
}

private data class DayHit(val year: Int?, val month: Int, val day: Int, val matched: String)

private fun monthDayOf(s: String): DayHit? {
    val name = "(" + MONTH_KEYS.joinToString("|") + ")[a-z]*"
    val day = """(\d{1,2})(?!\d)(?:st|nd|rd|th)?"""
    Regex("""$name\.?\s+$day(?:,?\s*(\d{4}))?""").find(s)?.let { m ->
        return DayHit(m.groupValues[3].toIntOrNull(), MONTH_KEYS.indexOf(m.groupValues[1]) + 1, m.groupValues[2].toInt(), m.value)
    }
    val m = Regex("""$day\s+(?:of\s+)?$name\.?(?:,?\s*(\d{4}))?""").find(s) ?: return null
    return DayHit(m.groupValues[3].toIntOrNull(), MONTH_KEYS.indexOf(m.groupValues[2]) + 1, m.groupValues[1].toInt(), m.value)
}

/** No year in the headline: the nearest reading around the publish date, leaning forward. */
private fun yearFor(month: Int, day: Int, ref: Long, refYear: Int, zone: TimeZone): Int {
    val candidate = dayIn(refYear, month, day)
    val at = LocalDateTime(candidate.year, candidate.month, candidate.day, 0, 0).toInstant(zone).toEpochMilliseconds()
    val days = (at - ref) / 86_400_000.0
    return when {
        days < -120 -> refYear + 1
        days > 300 -> refYear - 1
        else -> refYear
    }
}

private fun relativeDay(s: String, today: LocalDate, time: Pair<Int, Int>?, zone: TimeZone): ParsedDate? {
    fun word(w: String) = Regex("""\b$w\b""").containsMatchIn(s)
    if (word("tomorrow")) return finish(today.plus(1, DateTimeUnit.DAY), time, "tomorrow", zone)
    if (word("tonight")) return finish(today, time ?: (20 to 0), "tonight", zone)
    if (word("today")) return finish(today, time, "today", zone)
    val todayIndex = today.dayOfWeek.isoDayNumber % 7
    return WEEKDAY_KEYS.indices.firstNotNullOfOrNull { i ->
        val hit = Regex("""\b(?:next\s+|this\s+)?${WEEKDAY_KEYS[i]}\b""").find(s)?.value ?: return@firstNotNullOfOrNull null
        var delta = (i - todayIndex + 7) % 7
        if (hit.startsWith("next")) delta += 7
        finish(today.plus(delta, DateTimeUnit.DAY), time, hit.trim(), zone)
    }
}

/** The page's parseEventDate: ISO, then "March 21" / "21 March", then tomorrow, tonight, today and weekday names. */
fun parseEventDate(text: String, refMs: Long, zone: TimeZone): ParsedDate? {
    val s = text.lowercase()
    val today = Instant.fromEpochMilliseconds(refMs).toLocalDateTime(zone).date
    val time = clockOf(s)
    val iso = ISO_DAY.find(s)
    val hit = if (iso != null) {
        DayHit(iso.groupValues[1].toInt(), iso.groupValues[2].toInt(), iso.groupValues[3].toInt(), iso.value)
    } else {
        monthDayOf(s) ?: return relativeDay(s, today, time, zone)
    }
    if (hit.month !in 1..12 || hit.day !in 1..31) return null
    val year = hit.year ?: yearFor(hit.month, hit.day, refMs, today.year, zone)
    return finish(dayIn(year, hit.month, hit.day), time, hit.matched, zone)
}

/** The saved event an article becomes; the id is stable per article, so one story is on the calendar once. */
fun calendarEventJson(url: String, title: String, domain: String, startMs: Long, allDay: Boolean): String = buildJsonObject {
    put("id", "news:$url")
    put("calendarId", "news")
    put("calendarLabel", "News")
    put("color", "#e0803c")
    put("title", title.ifEmpty { "(untitled)" })
    put("location", domain)
    put("startUtcMillis", startMs)
    put("endUtcMillis", startMs + if (allDay) 86_400_000L else 3_600_000L)
    put("allDay", allDay)
}.toString()
