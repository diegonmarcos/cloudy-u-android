package com.diegonmarcos.cloudnews

import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The page's demo calendar: 24 events over the next three weeks, in five calendars. */
internal object DemoCalendar {
    /** id, label, colour. */
    val CALENDARS = listOf(
        "work|Work|#4C8DFF", "personal|Personal|#34C77B", "family|Family|#F2994A", "holidays|Holidays|#EB5757", "fitness|Fitness|#9B6CF0",
    )
    val TITLES = listOf(
        "Team sync", "Dentist appointment", "Project review", "Grocery run", "Yoga class", "Flight departure", "Client call", "Birthday dinner",
        "Doctor checkup", "Book club", "Car service", "Parent-teacher meeting", "Quarterly planning", "Home repair visit", "Coffee with Sam",
        "Gym session", "Conference, day one", "Conference, day two", "Public holiday", "Volunteer shift", "Movie night", "Weekend hike",
        "Photography walk", "Budget review",
    )
    val LOCATIONS = listOf(
        "Main office", "123 Oak St", "Community center", "Downtown clinic", "", "Terminal 2", "Riverside park", "The old bistro", "City library",
        "North gym", "", "", "Conference hall A", "Home", "Cafe Luna",
    )
}

private const val DAY_MS = 86_400_000L

internal fun startOf(e: JsonObject): Long =
    ((e["start"] ?: e["startUtcMillis"]) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L

/** The local day [now] + the offset, at a UTC hour of it: the page's own arithmetic. */
internal fun demoEvents(now: Long, zone: TimeZone): List<JsonObject> = List(24) { i ->
    val (calendar, label, color) = DemoCalendar.CALENDARS[i % DemoCalendar.CALENDARS.size].split('|')
    val day = Instant.fromEpochMilliseconds(now + (i * 20 / 24 + i % 3) * DAY_MS).toLocalDateTime(zone).date
    val allDay = i % 7 == 3
    val start = LocalDateTime(day.year, day.month, day.day, if (allDay) 0 else 8 + i * 3 % 10, if (allDay) 0 else i * 11 % 60)
        .toInstant(TimeZone.UTC).toEpochMilliseconds()
    val end = start + if (allDay) DAY_MS else (30 + i % 4 * 30) * 60_000L
    buildJsonObject {
        put("id", "mock-evt-${i + 1}")
        put("calendarId", calendar)
        put("calendarLabel", label)
        put("color", color)
        put("title", DemoCalendar.TITLES[i % DemoCalendar.TITLES.size])
        put("location", DemoCalendar.LOCATIONS[i % DemoCalendar.LOCATIONS.size])
        put("start", start.toString())
        put("end", end.toString())
        put("allDay", allDay)
    }
}.sortedBy(::startOf)
