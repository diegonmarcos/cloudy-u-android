package com.diegonmarcos.cloudnav.tracker

import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinTimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/** #2490 the Steps rules on kotlinx-datetime answer what java.time answered: zones with clock changes (one at midnight) and year ends. */
class StepsTimeParityTest {
    private val zones = listOf("UTC", "Europe/Berlin", "America/Santiago", "Asia/Kolkata").map(ZoneId::of)
    private val days = generateSequence(LocalDate.of(2020, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2028 }.toList()

    @Test fun weeks() {
        for (d in days) {
            val k = d.toKotlinLocalDate()
            assertEquals(d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toKotlinLocalDate(), StepStats.weekStart(k))
            assertEquals("$d", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), StepStats.isoWeek(k))
        }
    }

    @Test fun clockTimeAndDayOfAnInstant() {
        val hm = DateTimeFormatter.ofPattern("HH:mm")
        for (zone in zones) {
            var ms = Instant.parse("2025-03-01T00:00:00Z").toEpochMilli()
            val end = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli()
            while (ms < end) {
                val j = Instant.ofEpochMilli(ms).atZone(zone)
                assertEquals(hm.format(j), StepsFormat.time(ms, zone.toKotlinTimeZone()))
                val perDay = StepStats.perDay(listOf(StepSlice(ms, ms + 1, 5)), zone.toKotlinTimeZone())
                assertEquals(setOf(j.toLocalDate().toKotlinLocalDate()), perDay.keys)
                ms += 3_540_000L   // 59 minutes: every hour of every day is crossed
            }
        }
    }

    @Test fun dayPartWindowsAcrossClockChanges() {
        for (zone in zones) {
            for (d in days.filter { it.year == 2026 }) {
                for (part in DayPart.entries) {
                    val target = d.atStartOfDay(zone).plusHours(part.targetHour.toLong()).toInstant().toEpochMilli()
                    val first = d.atStartOfDay(zone).plusHours(part.fromHour.toLong()).toInstant().toEpochMilli()
                    val past = d.atStartOfDay(zone).plusHours(part.toHour.toLong()).toInstant().toEpochMilli()
                    fun picked(ts: Long) = DayPlacePicker.pick(d.toKotlinLocalDate(), zone.toKotlinTimeZone(), listOf(PlaceFix(ts, 1.0, 1.0)))[part]?.ts
                    assertEquals("$zone $d $part", target, picked(target))
                    assertEquals("$zone $d $part", first, picked(first))
                    assertEquals("$zone $d $part", null, picked(past))
                }
            }
        }
    }

    @Test fun numbersAndDistancesReadAsBefore() {
        for (v in listOf(0L, 7L, 999L, 1_000L, 12_345L, 1_234_567L)) assertEquals("%,d".format(java.util.Locale.US, v), StepsFormat.n(v))
        for (m in listOf(1_000.0, 1_240.0, 2_100.0, 123_456.0)) assertEquals("%.1f km".format(java.util.Locale.US, m / 1000), StepsFormat.distance(m))
    }

    /** Java rounds the shortest decimal half up, so 1,150 m is "1.2 km" although the double 1.15 sits below the tie. */
    @Test fun tiesReadAsBefore() {
        val us = java.util.Locale.US
        assertEquals("1.2 km", StepsFormat.distance(1_150.0))
        for (m in 1_000..200_000 step 10) assertEquals("$m m", "%.1f km".format(us, m / 1000.0), StepsFormat.distance(m.toDouble()))
        val ties = (-2_000..2_000).map { it / 2_000.0 } + listOf(-0.0, 0.05, 9.95, 99.995, 999.9995, 1.005, 2.675, 8.345, 1e-9, -4e-7, 1.5e7, 1.2345678915e9)
        for (v in ties) for (decimals in 0..6) assertEquals("$v at $decimals", "%.${decimals}f".format(us, v), fixed(v, decimals))
    }
}
