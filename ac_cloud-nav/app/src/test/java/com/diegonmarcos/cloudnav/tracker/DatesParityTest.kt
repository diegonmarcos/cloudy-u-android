package com.diegonmarcos.cloudnav.tracker

import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinTimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** #2490 the Explored and tracker calendar arithmetic on kotlinx-datetime answers what java.time answered. */
class DatesParityTest {
    // clock changes, one that skips midnight (Santiago), half and quarter hour offsets, and both sides of UTC
    private val zones = listOf("UTC", "Europe/Berlin", "America/Santiago", "America/Havana", "Asia/Kolkata", "Asia/Kathmandu", "Australia/Lord_Howe", "America/St_Johns").map(ZoneId::of)
    private val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2028 }.toList()

    @Test fun calendarSteps() {
        for (d in days) {
            val k = d.toKotlinLocalDate()
            for (n in listOf(0L, 1L, 6L, 31L, 366L)) {
                assertEquals(d.plusDays(n).toKotlinLocalDate(), k.plusDays(n))
                assertEquals(d.minusDays(n).toKotlinLocalDate(), k.minusDays(n))
                assertEquals(d.plusWeeks(n).toKotlinLocalDate(), k.plusWeeks(n))
                assertEquals(d.minusWeeks(n).toKotlinLocalDate(), k.minusWeeks(n))
                assertEquals(d.plusMonths(n).toKotlinLocalDate(), k.plusMonths(n))
                assertEquals(d.minusMonths(n).toKotlinLocalDate(), k.minusMonths(n))
                assertEquals(d.minusYears(n).toKotlinLocalDate(), k.minusYears(n))
            }
            assertEquals(d.withDayOfMonth(1).toKotlinLocalDate(), k.withDayOfMonth(1))
        }
        val from = days.first()
        for (d in days) assertEquals(ChronoUnit.DAYS.between(from, d).toInt() + 1, AggregatesStore.windowDates(from.toKotlinLocalDate(), d.toKotlinLocalDate()).first.size)
    }

    @Test fun dayEdgesAndWallTimes() {
        for (zone in zones) for (d in days) {
            val k = d.toKotlinLocalDate(); val kz = zone.toKotlinTimeZone()
            val start = d.atStartOfDay(zone).toInstant().toEpochMilli()
            assertEquals("$zone $d", start, k.startMs(kz))
            assertEquals("$zone $d", k, dateOf(start, kz))
            assertEquals("$zone $d", k.minusDays(1), dateOf(start - 1, kz))
            for (h in listOf(0, 1, 2, 3, 12, 23)) assertEquals("$zone $d $h", d.atTime(h, 30).atZone(zone).toInstant().toEpochMilli(), k.epochMs(h, 30, kz))
        }
    }

    @Test fun exportTimestamps() {
        for (zone in zones) {
            var ms = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
            val end = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()
            var i = 0
            while (ms < end) {
                // whole minutes, whole seconds and milliseconds: each prints a different shape
                for (at in listOf(ms, ms + 7_000, ms + 7_050, ms + 5)) {
                    assertEquals(Instant.ofEpochMilli(at).atZone(zone).toOffsetDateTime().toString(), isoOffset(at, zone.toKotlinTimeZone()))
                }
                ms += 3_540_000L; i++
            }
        }
    }
}
