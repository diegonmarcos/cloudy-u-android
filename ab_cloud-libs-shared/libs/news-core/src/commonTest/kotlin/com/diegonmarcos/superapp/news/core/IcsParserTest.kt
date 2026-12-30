package com.diegonmarcos.superapp.news.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@OptIn(ExperimentalTime::class)
class IcsParserTest {
    private fun ics(vararg lines: String) = (listOf("BEGIN:VCALENDAR") + lines + "END:VCALENDAR").joinToString("\r\n")

    @Test
    fun zonedUtcAndAllDayEventsKeepEveryField() {
        val events = IcsParser.parse(
            ics(
                "BEGIN:VEVENT", "UID:u1", "SUMMARY:Talk\\, part", " one", "DESCRIPTION:a\\nb", "LOCATION:Berlin",
                "DTSTART;TZID=Europe/Berlin:20260810T190000", "DTEND;TZID=Europe/Berlin:20260810T200000",
                "BEGIN:VALARM", "SUMMARY:alarm", "END:VALARM", "END:VEVENT",
                "BEGIN:VEVENT", "UID:u2", "DTSTART:20260315T130000Z", "END:VEVENT",
                "BEGIN:VEVENT", "UID:u3", "DTSTART;VALUE=DATE:20260101", "END:VEVENT",
                "BEGIN:VEVENT", "UID:bad", "DTSTART:nonsense", "END:VEVENT",
            ),
            "cal",
        )
        assertEquals(listOf("cal:u1", "cal:u2", "cal:u3"), events.map { it.id })
        val talk = events[0]
        assertEquals("Talk, partone", talk.title)
        assertEquals("a\nb", talk.description)
        assertEquals("Berlin", talk.location)
        assertEquals(1786381200000L, talk.startUtcMillis)
        assertEquals(1786381200000L + 3_600_000L, talk.endUtcMillis)
        assertEquals(1773579600000L, events[1].startUtcMillis)
        assertEquals(events[1].startUtcMillis, events[1].endUtcMillis)
        assertTrue(events[2].allDay)
        assertEquals(1767225600000L, events[2].startUtcMillis)
        assertEquals(1767225600000L + 86_400_000L, events[2].endUtcMillis)
    }

    @Test
    fun aSeriesHonoursCountExdateAndOverrides() {
        // The expansion window follows the clock, so the series starts in the current year.
        val year = Clock.System.now().toLocalDateTime(TimeZone.UTC).year
        val events = IcsParser.parse(
            ics(
                "BEGIN:VEVENT", "UID:w", "DTSTART:${year}0105T100000Z", "DTEND:${year}0105T110000Z",
                "RRULE:FREQ=DAILY;INTERVAL=2;COUNT=4", "EXDATE:${year}0107T100000Z", "END:VEVENT",
                "BEGIN:VEVENT", "UID:w", "RECURRENCE-ID:${year}0109T100000Z", "DTSTART:${year}0109T120000Z", "END:VEVENT",
            ),
            "cal",
        )
        assertEquals(3, events.size)
        assertEquals(listOf(4L, 2L), events.zipWithNext { a, b -> (b.startUtcMillis - a.startUtcMillis) / 86_400_000L })
        assertTrue(events.all { it.endUtcMillis - it.startUtcMillis == 3_600_000L })
        assertTrue(events.all { it.id == "cal:w:${it.startUtcMillis}" })
    }

    @Test
    fun weeklyByDayExpandsFromTheStartDayOnward() {
        val year = Clock.System.now().toLocalDateTime(TimeZone.UTC).year
        val events = IcsParser.parse(
            ics("BEGIN:VEVENT", "UID:b", "DTSTART:${year}0105T100000Z", "RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;COUNT=9", "END:VEVENT"),
            "cal",
        )
        assertEquals(List(8) { 1L }, events.zipWithNext { a, b -> (b.startUtcMillis - a.startUtcMillis) / 86_400_000L })
    }
}
