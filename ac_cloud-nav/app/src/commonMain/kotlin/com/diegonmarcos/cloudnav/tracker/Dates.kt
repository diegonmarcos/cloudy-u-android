package com.diegonmarcos.cloudnav.tracker

import kotlin.math.abs
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.offsetAt
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

// The calendar arithmetic the tracker and Explored pages read their days with, on kotlinx-datetime.

fun LocalDate.plusDays(n: Long): LocalDate = plus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Long): LocalDate = minus(n, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(n: Long): LocalDate = plus(n, DateTimeUnit.WEEK)
fun LocalDate.minusWeeks(n: Long): LocalDate = minus(n, DateTimeUnit.WEEK)
fun LocalDate.plusMonths(n: Long): LocalDate = plus(n, DateTimeUnit.MONTH)
fun LocalDate.minusMonths(n: Long): LocalDate = minus(n, DateTimeUnit.MONTH)
fun LocalDate.minusYears(n: Long): LocalDate = minus(n, DateTimeUnit.YEAR)
fun LocalDate.withDayOfMonth(n: Int): LocalDate = LocalDate(year, month, n)
fun LocalDate.isAfter(other: LocalDate): Boolean = this > other
fun LocalDate.isBefore(other: LocalDate): Boolean = this < other

/** The local calendar day [ms] falls on in [zone]. */
fun dateOf(ms: Long, zone: TimeZone): LocalDate = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone).date

/** The first instant of this day in [zone] (later than 00:00 where the clocks jump over midnight). */
fun LocalDate.startMs(zone: TimeZone): Long = atStartOfDayIn(zone).toEpochMilliseconds()

/** The instant of the wall time [hour]:[minute] on this day in [zone]; a time the clocks skip moves forward by the gap. */
fun LocalDate.epochMs(hour: Int, minute: Int, zone: TimeZone): Long = LocalDateTime(this, LocalTime(hour, minute)).toInstant(zone).toEpochMilliseconds()

private fun two(n: Int) = n.toString().padStart(2, '0')

/** [ms] as local time with its offset, written as the exports always wrote it: no seconds or fraction when zero, "Z" at UTC. */
fun isoOffset(ms: Long, zone: TimeZone): String {
    val at = Instant.fromEpochMilliseconds(ms)
    val t = at.toLocalDateTime(zone)
    val milli = t.nanosecond / 1_000_000
    val seconds = if (t.second == 0 && milli == 0) "" else ":" + two(t.second) + (if (milli == 0) "" else "." + milli.toString().padStart(3, '0'))
    val off = zone.offsetAt(at).totalSeconds
    val a = abs(off)
    val offset = if (off == 0) "Z" else (if (off < 0) "-" else "+") + two(a / 3600) + ":" + two(a / 60 % 60) + (if (a % 60 == 0) "" else ":" + two(a % 60))
    return "${t.date}T${two(t.hour)}:${two(t.minute)}$seconds$offset"
}
