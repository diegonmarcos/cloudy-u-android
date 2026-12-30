package com.diegonmarcos.cloudagenda.time

import com.diegonmarcos.fleet.platform.FleetDate
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** The browser's twin of the APK's java.time aliases: the slice the shared code uses, over libs:platform's [FleetDate]. */
class LocalDate private constructor(private val d: FleetDate) : Comparable<LocalDate> {
    class DayOfWeek(val value: Int)

    val year: Int get() = d.year
    val monthValue: Int get() = d.monthValue
    val dayOfMonth: Int get() = d.dayOfMonth
    val dayOfWeek: DayOfWeek get() = DayOfWeek(d.dayOfWeek.value)

    fun toEpochDay(): Long = d.toEpochDay
    fun plusDays(n: Long): LocalDate = LocalDate(d.plusDays(n))
    fun minusDays(n: Long): LocalDate = LocalDate(d.minusDays(n))
    fun isBefore(o: LocalDate): Boolean = d < o.d
    fun isAfter(o: LocalDate): Boolean = d > o.d

    override fun compareTo(other: LocalDate): Int = d.compareTo(other.d)
    override fun equals(other: Any?): Boolean = other is LocalDate && other.d == d
    override fun hashCode(): Int = d.hashCode()
    override fun toString(): String = d.toString()

    companion object {
        val MAX: LocalDate = LocalDate(FleetDate.of(999_999_999, 12, 31))
        fun of(year: Int, month: Int, day: Int): LocalDate = LocalDate(FleetDate.of(year, month, day))
        fun parse(s: String): LocalDate = LocalDate(FleetDate.parse(s))
        fun now(): LocalDate = LocalDate(FleetDate.now())
    }
}

data class YearMonth(val year: Int, val monthValue: Int) {
    fun atDay(day: Int): LocalDate = LocalDate.of(year, monthValue, day)
    fun lengthOfMonth(): Int = (plusMonths(1).atDay(1).toEpochDay() - atDay(1).toEpochDay()).toInt()
    fun atEndOfMonth(): LocalDate = atDay(lengthOfMonth())
    fun plusYears(n: Long): YearMonth = YearMonth(year + n.toInt(), monthValue)
    fun plusMonths(n: Long): YearMonth {
        val total = year * 12L + (monthValue - 1) + n
        return YearMonth(total.floorDiv(12L).toInt(), total.mod(12L).toInt() + 1)
    }

    companion object {
        fun of(year: Int, month: Int): YearMonth = YearMonth(year, month)
        fun from(d: LocalDate): YearMonth = YearMonth(d.year, d.monthValue)
    }
}

@OptIn(ExperimentalTime::class)
fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
