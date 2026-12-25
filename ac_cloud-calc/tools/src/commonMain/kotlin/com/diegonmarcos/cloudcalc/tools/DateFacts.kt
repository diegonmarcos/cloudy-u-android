package com.diegonmarcos.cloudcalc.tools

import com.diegonmarcos.cloudcalc.num.fmt
import kotlinx.datetime.LocalDate

/** #1377 Calc ▸ Tools ▸ Time & Date ▸ Date: the facts of one day. */
object DateFacts {
    fun full(d: LocalDate): String = d.weekdayName() + ", " + d.day + " " + d.monthName() + " " + d.year
    fun dayOfYear(d: LocalDate): String = "${d.dayOfYear} of ${d.lengthOfYear()}"
    fun isoWeek(d: LocalDate): String = "W%02d of %d".fmt(d.isoWeek().second, d.isoWeek().first)
    fun quarter(d: LocalDate): String = "Q${(d.monthValue - 1) / 3 + 1}"
    fun daysLeft(d: LocalDate): Int = d.lengthOfYear() - d.dayOfYear
    fun nextLeap(year: Int): Int = generateSequence(year + 1) { it + 1 }.first { isLeapYear(it) }
    fun leap(d: LocalDate): String = if (d.isLeapYear) "Yes" else "No (next ${nextLeap(d.year)})"
}
