package com.diegonmarcos.superapp.wallet

import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** The wallet's dates, in the device's zone: epoch millis in, the English texts the pages print out. */
@OptIn(ExperimentalTime::class)
object WalletDates {
    fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun local(ms: Long): LocalDateTime = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.currentSystemDefault())

    fun day(ms: Long): LocalDate = local(ms).date

    /** [days] from today at [hour]:[minute]. */
    fun at(days: Int, hour: Int, minute: Int): Long =
        LocalDateTime(day(now()).plus(days, DateTimeUnit.DAY), LocalTime(hour, minute)).toInstant(TimeZone.currentSystemDefault()).toEpochMilliseconds()

    private fun short(name: String) = name.take(3).lowercase().replaceFirstChar(Char::uppercase)
    private fun two(n: Int) = n.toString().padStart(2, '0')

    /** "Mar 4" */
    fun monthDay(ms: Long): String = day(ms).let { "${short(it.month.name)} ${it.day}" }

    /** "Wed, Mar 4" */
    fun weekday(ms: Long): String = "${short(day(ms).dayOfWeek.name)}, ${monthDay(ms)}"

    /** "Wed, Mar 4, 2026" */
    fun long(ms: Long): String = "${weekday(ms)}, ${day(ms).year}"

    /** "18:05" */
    fun time(ms: Long): String = local(ms).let { "${two(it.hour)}:${two(it.minute)}" }
}
