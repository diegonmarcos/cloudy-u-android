package com.diegonmarcos.fleet.platform

import kotlin.time.Clock.System as ClockSystem
import kotlin.time.TimeSource

/**
 * #2216 S4, promoted unchanged from Cloud C3 C3Clock (#2207 stage B): the wall-clock texts the pages print (HH:mm, HH:mm:ss) without java.text, so they are shared with the wasm page. The platform's UTC offset
 * is installed once by the shell (Android: MainActivity, the device zone; the wasm page: the browser's); UTC until one is installed.
 */
object FleetClock {
    private val start = TimeSource.Monotonic.markNow()

    /** Wall-clock epoch millis. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun nowMs(): Long = ClockSystem.now().toEpochMilliseconds()

    /** Monotonic millis since the first call (what SystemClock.uptimeMillis was used for: gaps between taps). */
    fun uptimeMs(): Long = start.elapsedNow().inWholeMilliseconds

    var offsetMs: (Long) -> Long = { 0L }

    private fun two(n: Long) = n.toString().padStart(2, '0')

    private fun secondOfDay(atMs: Long): Long = ((atMs + offsetMs(atMs)) / 1000).mod(86_400L)

    fun hm(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) }

    fun hms(atMs: Long): String = secondOfDay(atMs).let { two(it / 3600) + ":" + two(it % 3600 / 60) + ":" + two(it % 60) }

    /** HH:mm:ss in the zone [off] names. */
    fun hms(atMs: Long, off: (Long) -> Long): String = ((atMs + off(atMs)) / 1000).mod(86_400L).let { two(it / 3600) + ":" + two(it % 3600 / 60) + ":" + two(it % 60) }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** Proleptic Gregorian (year, month 1-12, day 1-31) of a day count since 1970-01-01 (Howard Hinnant's civil_from_days). */
    private fun civil(days: Long): Triple<Long, Int, Int> {
        val z = days + 719_468
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Triple(yoe + era * 400 + (if (m <= 2) 1 else 0), m, d)
    }

    private fun local(atMs: Long, off: (Long) -> Long) = atMs + off(atMs)

    /** HH:mm in the zone [off] names (the platform's by default). */
    fun hm(atMs: Long, off: (Long) -> Long): String = local(atMs, off).let { l -> two((l / 1000).floorDiv(3600L).mod(24L)) + ":" + two((l / 1000).floorDiv(60L).mod(60L)) }

    /** yyyy-MM-dd HH:mm:ss. */
    fun ymdHms(atMs: Long, off: (Long) -> Long = offsetMs): String {
        val l = local(atMs, off); val (y, m, d) = civil(l.floorDiv(86_400_000L))
        return "$y-${two(m.toLong())}-${two(d.toLong())} " + hms(atMs, off)
    }

    /** yyyyMMdd-HHmm. */
    fun compactStamp(atMs: Long, off: (Long) -> Long = offsetMs): String {
        val l = local(atMs, off); val (y, m, d) = civil(l.floorDiv(86_400_000L))
        return "$y${two(m.toLong())}${two(d.toLong())}-" + hm(atMs, off).replace(":", "")
    }

    /** d MMM yyyy (English month names). */
    fun dMonY(atMs: Long, off: (Long) -> Long = offsetMs): String {
        val l = local(atMs, off); val (y, m, d) = civil(l.floorDiv(86_400_000L))
        return "$d ${MONTHS[m - 1]} $y"
    }

    /** d MMM yyyy HH:mm. */
    fun dMonYHm(atMs: Long, off: (Long) -> Long = offsetMs): String = dMonY(atMs, off) + " " + hm(atMs, off)

    /** An HTTP date ("Wed, 21 Oct 2026 07:28:00 GMT") as epoch millis; null when it is not one. The zone word is read as GMT (what a Retry-After carries). */
    fun parseHttpDate(s: String): Long? = runCatching {
        val m = Regex("""^[A-Za-z]{3}, (\d{1,2}) ([A-Za-z]{3}) (\d{4}) (\d{2}):(\d{2}):(\d{2}) \S+$""").matchEntire(s.trim()) ?: return null
        val mo = MONTHS.indexOfFirst { it.equals(m.groupValues[2], ignoreCase = true) }.takeIf { it >= 0 } ?: return null
        val y = m.groupValues[3].toLong(); val d = m.groupValues[1].toLong()
        val yy = if (mo + 1 <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (mo + 1 + (if (mo + 1 > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val days = era * 146_097 + doe - 719_468
        ((days * 24 + m.groupValues[4].toLong()) * 60 + m.groupValues[5].toLong()) * 60_000 + m.groupValues[6].toLong() * 1000
    }.getOrNull()
}
