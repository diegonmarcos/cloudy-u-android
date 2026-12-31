package com.diegonmarcos.cloudagenda.time

/*
 * The dates of the app, one set of types on every target (#2490). Common code cannot see a platform typealias, so these are
 * real classes; only the clock and the time zones are platform functions.
 */

expect fun nowMillis(): Long

/** The device's zone id. */
expect fun systemZoneId(): String

/** Seconds east of UTC in [zoneId] at [epochSecond]; throws for an unknown id. */
expect fun zoneOffsetSeconds(zoneId: String, epochSecond: Long): Long

private const val DAY_SECONDS = 86_400L
private const val DAYS_TO_1970 = 719_468L
private const val DAYS_PER_ERA = 146_097L

private fun lengthOfMonth(year: Int, month: Int): Int = when (month) {
    2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's days_from_civil). */
private fun daysOf(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = y.floorDiv(400L)
    val yoe = y - era * 400
    val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * DAYS_PER_ERA + doe - DAYS_TO_1970
}

/** ISO day of week, Monday = 1 .. Sunday = 7. */
data class DayOfWeek(val value: Int)

/** A calendar date, no zone: the slice of java.time.LocalDate the app uses, with the same names. */
class LocalDate private constructor(private val epochDay: Long) : Comparable<LocalDate> {
    val year: Int
    val monthValue: Int
    val dayOfMonth: Int

    init {
        val z = epochDay + DAYS_TO_1970
        val era = z.floorDiv(DAYS_PER_ERA)
        val doe = z - era * DAYS_PER_ERA
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        dayOfMonth = (doy - (153 * mp + 2) / 5 + 1).toInt()
        monthValue = (if (mp < 10) mp + 3 else mp - 9).toInt()
        year = (yoe + era * 400 + (if (monthValue <= 2) 1 else 0)).toInt()
    }

    val dayOfWeek: DayOfWeek get() = DayOfWeek(((epochDay + 3).mod(7L) + 1).toInt())

    fun toEpochDay(): Long = epochDay
    fun plusDays(n: Long): LocalDate = LocalDate(epochDay + n)
    fun minusDays(n: Long): LocalDate = LocalDate(epochDay - n)

    /** The same day [n] months away, clamped to that month's end (java.time's rule). */
    fun plusMonths(n: Long): LocalDate {
        val m = YearMonth(year, monthValue).plusMonths(n)
        return m.atDay(minOf(dayOfMonth, m.lengthOfMonth()))
    }

    fun isBefore(o: LocalDate): Boolean = epochDay < o.epochDay
    fun isAfter(o: LocalDate): Boolean = epochDay > o.epochDay
    fun atStartOfDay(): LocalDateTime = LocalDateTime.ofEpochSecond(epochDay * DAY_SECONDS)

    override fun compareTo(other: LocalDate): Int = epochDay.compareTo(other.epochDay)
    override fun equals(other: Any?): Boolean = other is LocalDate && other.epochDay == epochDay
    override fun hashCode(): Int = epochDay.hashCode()
    override fun toString(): String =
        "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"

    companion object {
        private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})""")

        val MAX: LocalDate = LocalDate(daysOf(999_999_999, 12, 31))

        /** Throws for a month or day out of range. */
        fun of(year: Int, month: Int, day: Int): LocalDate {
            require(month in 1..12) { "month $month" }
            require(day in 1..lengthOfMonth(year, month)) { "day $day of $year-$month" }
            return LocalDate(daysOf(year, month, day))
        }

        fun ofEpochDay(day: Long): LocalDate = LocalDate(day)

        /** yyyy-MM-dd; throws otherwise. */
        fun parse(s: String): LocalDate {
            val (y, m, d) = requireNotNull(ISO.matchEntire(s)) { "not an ISO date: $s" }.destructured
            return of(y.toInt(), m.toInt(), d.toInt())
        }

        /** Today in the device's zone. */
        fun now(): LocalDate {
            val second = nowMillis().floorDiv(1000L)
            return LocalDate((second + zoneOffsetSeconds(systemZoneId(), second)).floorDiv(DAY_SECONDS))
        }
    }
}

data class YearMonth(val year: Int, val monthValue: Int) {
    init {
        require(monthValue in 1..12) { "month $monthValue" }
    }

    fun atDay(day: Int): LocalDate = LocalDate.of(year, monthValue, day)
    fun lengthOfMonth(): Int = lengthOfMonth(year, monthValue)
    fun atEndOfMonth(): LocalDate = atDay(lengthOfMonth())
    fun plusYears(n: Long): YearMonth = YearMonth(year + n.toInt(), monthValue)
    fun plusMonths(n: Long): YearMonth {
        val total = year * 12L + (monthValue - 1) + n
        return YearMonth(total.floorDiv(12L).toInt(), total.mod(12L).toInt() + 1)
    }

    override fun toString(): String = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}"

    companion object {
        fun of(year: Int, month: Int): YearMonth = YearMonth(year, month)
        fun from(d: LocalDate): YearMonth = YearMonth(d.year, d.monthValue)
    }
}

/** A wall-clock date and time to the second, no zone. */
class LocalDateTime private constructor(private val second: Long) : Comparable<LocalDateTime> {
    private val date: LocalDate get() = LocalDate.ofEpochDay(second.floorDiv(DAY_SECONDS))
    private val secondOfDay: Int get() = second.mod(DAY_SECONDS).toInt()

    val year: Int get() = date.year
    val monthValue: Int get() = date.monthValue
    val dayOfMonth: Int get() = date.dayOfMonth
    val hour: Int get() = secondOfDay / 3600
    val minute: Int get() = secondOfDay % 3600 / 60
    val secondOfMinute: Int get() = secondOfDay % 60

    fun toLocalDate(): LocalDate = date

    /** Seconds since 1970-01-01T00:00 of this wall clock read as UTC. */
    fun epochSecond(): Long = second

    fun plusSeconds(n: Long): LocalDateTime = LocalDateTime(second + n)
    fun plusHours(n: Long): LocalDateTime = plusSeconds(n * 3600)
    fun plusDays(n: Long): LocalDateTime = plusSeconds(n * DAY_SECONDS)
    fun minusDays(n: Long): LocalDateTime = plusDays(-n)
    fun isBefore(o: LocalDateTime): Boolean = second < o.second
    fun isAfter(o: LocalDateTime): Boolean = second > o.second

    override fun compareTo(other: LocalDateTime): Int = second.compareTo(other.second)
    override fun equals(other: Any?): Boolean = other is LocalDateTime && other.second == second
    override fun hashCode(): Int = second.hashCode()
    override fun toString(): String =
        "${date}T${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}:${secondOfMinute.toString().padStart(2, '0')}"

    companion object {
        fun of(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): LocalDateTime {
            require(hour in 0..23 && minute in 0..59 && second in 0..59) { "time $hour:$minute:$second" }
            return LocalDateTime(LocalDate.of(year, month, day).toEpochDay() * DAY_SECONDS + hour * 3600 + minute * 60 + second)
        }

        fun ofEpochSecond(second: Long): LocalDateTime = LocalDateTime(second)
    }
}
