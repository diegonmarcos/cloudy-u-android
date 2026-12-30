package com.diegonmarcos.clocktools

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.offsetAt
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/*
 * #2490 the few time operations the rules need, over kotlinx-datetime, so they compile for the phone and the browser. A wall
 * time inside a DST gap moves forward by the gap and one inside an overlap takes the earlier offset, as java.time did.
 */

fun localAt(ms: Long, zone: TimeZone): LocalDateTime = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)

fun dateAt(ms: Long, zone: TimeZone): LocalDate = localAt(ms, zone).date

/** The instant of [minuteOfDay] on [date] in [zone]. */
fun epochMs(date: LocalDate, minuteOfDay: Int, zone: TimeZone): Long =
    LocalDateTime(date, LocalTime(minuteOfDay / 60, minuteOfDay % 60)).toInstant(zone).toEpochMilliseconds()

fun startOfDayMs(date: LocalDate, zone: TimeZone): Long = date.atStartOfDayIn(zone).toEpochMilliseconds()

fun offsetSeconds(zone: TimeZone, ms: Long): Int = zone.offsetAt(Instant.fromEpochMilliseconds(ms)).totalSeconds

/** [ms] moved on by [minutes] of [zone]'s wall clock (a range keeps its end time across a DST change). */
fun plusWallMinutes(ms: Long, minutes: Int, zone: TimeZone): Long {
    val t = localAt(ms, zone)
    val total = t.hour * 60 + t.minute + minutes
    val date = t.date.plus(total.floorDiv(1440), DateTimeUnit.DAY)
    val wall = LocalTime(total.mod(1440) / 60, total.mod(60), t.second, t.nanosecond)
    return LocalDateTime(date, wall).toInstant(zone).toEpochMilliseconds()
}

/** A number of at least two digits, zero-padded. */
internal fun two(n: Int): String = n.toString().padStart(2, '0')

internal fun two(n: Long): String = n.toString().padStart(2, '0')
