package com.diegonmarcos.cloudcalc.tools

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

/*
 * #2350 the calendar facts the tools maths read off a day, over kotlinx-datetime, under the names the maths already used.
 * English names, as java.time's TextStyle.FULL with Locale.ENGLISH printed them.
 */
internal val LocalDate.monthValue: Int get() = month.number
internal fun LocalDate.toEpochDay(): Long = toEpochDays().toLong()
internal fun ofEpochDay(n: Long): LocalDate = LocalDate.fromEpochDays(n.toInt())
internal fun LocalDate.plusDays(n: Long): LocalDate = plus(n, DateTimeUnit.DAY)
internal fun LocalDate.minusDays(n: Long): LocalDate = minus(n, DateTimeUnit.DAY)
internal fun isLeapYear(y: Int): Boolean = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
internal val LocalDate.isLeapYear: Boolean get() = isLeapYear(year)
internal fun LocalDate.lengthOfYear(): Int = if (isLeapYear) 366 else 365

private fun title(name: String): String = name.lowercase().replaceFirstChar { it.uppercase() }
internal fun monthName(m: Int): String = title(kotlinx.datetime.Month.entries[m - 1].name)
internal fun LocalDate.monthName(): String = title(month.name)
internal fun LocalDate.weekdayName(): String = title(dayOfWeek.name)

/** ISO 8601 (week-based year, week): the week belongs to the year of its Thursday. */
internal fun LocalDate.isoWeek(): Pair<Int, Int> {
    val thursday = plusDays(4L - dayOfWeek.isoDayNumber)
    return thursday.year to (thursday.dayOfYear - 1) / 7 + 1
}
