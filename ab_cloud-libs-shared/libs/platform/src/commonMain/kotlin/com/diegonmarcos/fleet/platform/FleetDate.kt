package com.diegonmarcos.fleet.platform

/**
 * #2216 S4, promoted unchanged from Cloud C3 C3Date (#2207 stage B): a calendar date (proleptic Gregorian, no zone) with the slice of java.time.LocalDate the pages use, so the Analytics windows and the Infra expiry
 * maths are shared with the wasm page. Month and year steps clamp to the end of the month like LocalDate's; [now] reads the platform zone through [FleetClock].
 */
class FleetDate private constructor(val toEpochDay: Long) : Comparable<FleetDate> {
    /** ISO day of week, Monday = 1 .. Sunday = 7. */
    class DayOfWeek(val value: Int)

    private val ymd: Triple<Long, Int, Int> get() = civilFromDays(toEpochDay)
    val year: Int get() = ymd.first.toInt()
    val monthValue: Int get() = ymd.second
    val dayOfMonth: Int get() = ymd.third
    val dayOfYear: Int get() = (toEpochDay - of(year, 1, 1).toEpochDay).toInt() + 1
    val dayOfWeek: DayOfWeek get() = DayOfWeek(((toEpochDay + 3).mod(7L) + 1).toInt())

    fun plusDays(n: Long): FleetDate = FleetDate(toEpochDay + n)
    fun minusDays(n: Long): FleetDate = plusDays(-n)
    fun plusMonths(n: Long): FleetDate {
        val total = year.toLong() * 12 + (monthValue - 1) + n
        val y = total.floorDiv(12L).toInt(); val m = total.mod(12L).toInt() + 1
        return of(y, m, minOf(dayOfMonth, lengthOfMonth(y, m)))
    }
    fun minusMonths(n: Long): FleetDate = plusMonths(-n)
    fun plusYears(n: Long): FleetDate = plusMonths(n * 12)
    fun minusYears(n: Long): FleetDate = plusYears(-n)
    fun withDayOfMonth(d: Int): FleetDate = of(year, monthValue, d)
    fun withDayOfYear(d: Int): FleetDate = of(year, 1, 1).plusDays((d - 1).toLong())
    fun isBefore(o: FleetDate): Boolean = toEpochDay < o.toEpochDay

    override fun compareTo(other: FleetDate): Int = toEpochDay.compareTo(other.toEpochDay)
    override fun equals(other: Any?): Boolean = other is FleetDate && other.toEpochDay == toEpochDay
    override fun hashCode(): Int = toEpochDay.hashCode()
    override fun toString(): String = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"

    companion object {
        private fun leap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
        private fun lengthOfMonth(y: Int, m: Int) = when (m) { 2 -> if (leap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }

        private fun civilFromDays(days: Long): Triple<Long, Int, Int> {
            val z = days + 719_468
            val era = z.floorDiv(146_097L)
            val doe = z - era * 146_097
            val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            return Triple(yoe + era * 400 + (if (m <= 2) 1 else 0), m, d)
        }

        /** Throws like LocalDate.of for a day or month out of range. */
        fun of(year: Int, month: Int, day: Int): FleetDate {
            require(month in 1..12) { "month $month" }
            require(day in 1..lengthOfMonth(year, month)) { "day $day of $year-$month" }
            val y = (if (month <= 2) year - 1 else year).toLong()
            val era = y.floorDiv(400L)
            val yoe = y - era * 400
            val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return FleetDate(era * 146_097 + doe - 719_468)
        }

        fun ofEpochDay(d: Long): FleetDate = FleetDate(d)

        /** The date in the platform zone now. */
        fun now(): FleetDate = FleetDate((FleetClock.nowMs() + FleetClock.offsetMs(FleetClock.nowMs())).floorDiv(86_400_000L))

        /** yyyy-MM-dd; throws IllegalArgumentException otherwise (as LocalDate.parse throws). */
        fun parse(s: String): FleetDate {
            val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(s) ?: throw IllegalArgumentException("not an ISO date: $s")
            return of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
    }
}
