package com.diegonmarcos.cloudnews

import com.diegonmarcos.superapp.news.core.GdeltArticle
import com.diegonmarcos.superapp.news.core.SavedEvent
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The Saved tab's words, the same as the page's (held by SavedTabParityTest). */
object SavedText {
    const val TITLE = "Saved"
    const val EVENTS = "Saved events"
    const val ARTICLES = "Saved articles"
    const val PREVIOUS = "Previous month"
    const val NEXT = "Next month"
    const val PICK_DAY = "Tap a marked day to see its saved events."
    const val NO_EVENTS = "No saved events on this day."
    const val NO_ARTICLES = "No saved articles yet. Tap the bookmark icon on any article to save it."
    const val SAVE = "Save article"
    const val ALL_DAY = "All day"
    const val LOAD_FAILED = "Couldn’t load this from the bridge: "
    const val TOGGLE_FAILED = "Could not update saved state"
    val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    val DOW = listOf("S", "M", "T", "W", "T", "F", "S")
    val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
}

/** An answer of [NewsHost.call], or the bridge's error. */
fun bridgeAnswer(raw: String): JsonElement {
    val e = Json.parseToJsonElement(raw)
    val error = ((e as? JsonObject)?.get("error") as? JsonPrimitive)?.content
    if (!error.isNullOrBlank()) error(error)
    return e
}

fun savedArticlesOf(raw: String): List<GdeltArticle> =
    (bridgeAnswer(raw) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { GdeltArticle.fromJson(it) }
        .sortedByDescending { parseSeenDate(it.seendate) ?: 0L }

fun savedEventsOf(raw: String): List<SavedEvent> =
    (bridgeAnswer(raw) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { SavedEvent.fromJson(it) }

/** Whether the active source measures tone: a source that does not shows no chip rather than a false neutral. */
fun hasTone(sources: String, active: String): Boolean {
    val list = (bridgeAnswer(sources) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    val id = ((bridgeAnswer(active) as? JsonObject)?.get("id") as? JsonPrimitive)?.content
    val source = list.firstOrNull { (it["id"] as? JsonPrimitive)?.content == id } ?: list.firstOrNull()
    return (source?.get("capabilities") as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.content == "tone" }
}

private val GDELT_DATE = Regex("""^(\d{4})(\d{2})(\d{2})T?(\d{2})(\d{2})(\d{2})Z?$""")

/** GDELT's `yyyyMMddTHHmmssZ` (UTC), epoch millis or ISO-8601; null when unreadable. */
fun parseSeenDate(s: String): Long? {
    val t = s.trim()
    GDELT_DATE.matchEntire(t)?.let { m ->
        val (y, mo, d, h, mi, sec) = m.destructured
        return runCatching { LocalDateTime(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), sec.toInt()).toInstant(UtcOffset.ZERO).toEpochMilliseconds() }.getOrNull()
    }
    if (t.isNotEmpty() && t.all { it.isDigit() }) return t.toLongOrNull()
    return runCatching { Instant.parse(t).toEpochMilliseconds() }.getOrNull()
}

fun relTime(ms: Long?, now: Long): String {
    if (ms == null) return ""
    val mins = maxOf(0L, now - ms) / 60_000
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 24 * 60 -> "${mins / 60}h ago"
        else -> "${mins / (24 * 60)}d ago"
    }
}

/** The page's five tone buckets, 0 (strong negative) to 4 (strong positive). */
fun toneBucket(tone: Double): Int = when {
    tone <= -3.5 -> 0
    tone <= -1.0 -> 1
    tone < 1.0 -> 2
    tone < 3.5 -> 3
    else -> 4
}

/** Signed, one decimal: the number is always shown beside the colour. */
fun toneLabel(tone: Double): String {
    val tenths = kotlin.math.round(kotlin.math.abs(tone) * 10).toLong()
    return (if (tone < 0 && tenths != 0L) "-" else "+") + "${tenths / 10}.${tenths % 10}"
}

fun secureImageUrl(url: String): String = if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

data class CalendarCell(val date: LocalDate, val inMonth: Boolean)

/** A full Sunday-first six-row grid, so the height does not jump from month to month. */
fun calendarCells(year: Int, month: Int): List<CalendarCell> {
    val first = LocalDate(year, month, 1)
    val start = first.minus(first.dayOfWeek.isoDayNumber % 7, DateTimeUnit.DAY)
    return List(42) { i -> start.plus(i, DateTimeUnit.DAY).let { CalendarCell(it, it.month.number == month && it.year == year) } }
}

fun dayOf(ms: Long, zone: TimeZone): LocalDate = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone).date

fun dayHeading(d: LocalDate): String = "${SavedText.WEEKDAYS[d.dayOfWeek.isoDayNumber - 1]}, ${SavedText.MONTHS[d.month.number - 1]} ${d.day}"

fun eventTime(e: SavedEvent, zone: TimeZone): String {
    if (e.allDay) return SavedText.ALL_DAY
    if (e.startUtcMillis == 0L) return ""
    fun two(n: Int) = n.toString().padStart(2, '0')
    val s = Instant.fromEpochMilliseconds(e.startUtcMillis).toLocalDateTime(zone)
    val day = "${SavedText.WEEKDAYS[s.dayOfWeek.isoDayNumber - 1].take(3)}, ${SavedText.MONTHS[s.month.number - 1].take(3)} ${s.day}"
    val from = "$day · ${two(s.hour)}:${two(s.minute)}"
    if (e.endUtcMillis <= e.startUtcMillis) return from
    val end = Instant.fromEpochMilliseconds(e.endUtcMillis).toLocalDateTime(zone)
    return "$from–${two(end.hour)}:${two(end.minute)}"
}

/** `#rgb`..`#rrggbbaa` as 0xAARRGGBB; anything else is the page's grey. */
fun eventColor(color: String): Long {
    var h = color.removePrefix("#")
    if (!color.startsWith("#") || h.any { it.digitToIntOrNull(16) == null }) return 0xFF8B9096
    if (h.length == 3 || h.length == 4) h = h.map { "$it$it" }.joinToString("")
    return when (h.length) {
        6 -> 0xFF000000 or h.toLong(16)
        8 -> h.toLong(16).let { ((it and 0xFF) shl 24) or (it shr 8) }
        else -> 0xFF8B9096
    }
}

/** The page's deterministic colour hash of a name. */
fun domainHash(s: String): UInt = s.fold(0u) { h, c -> h * 31u + c.code.toUInt() }
