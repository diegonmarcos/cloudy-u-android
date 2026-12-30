package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate

/* #2490 what the app asked of java.time, over libs:platform's FleetDate and FleetClock (FinDatesParityTest holds them against java.time). */

private const val DAY_SECONDS = 86_400L
private const val DAY_MS = 86_400_000L

fun FleetDate.isAfter(other: FleetDate): Boolean = toEpochDay > other.toEpochDay

/** The UTC day of an epoch second. */
fun utcDate(epochSeconds: Long): FleetDate = FleetDate.ofEpochDay(epochSeconds.floorDiv(DAY_SECONDS))

/** Today in UTC. */
fun utcToday(): FleetDate = FleetDate.ofEpochDay(FleetClock.nowMs().floorDiv(DAY_MS))

/** "yyyy-MM-dd HH:mm" of an epoch second, in UTC. */
fun utcMinute(epochSeconds: Long): String {
    val s = epochSeconds.mod(DAY_SECONDS)
    return "${utcDate(epochSeconds)} ${(s / 3600).toString().padStart(2, '0')}:${(s % 3600 / 60).toString().padStart(2, '0')}"
}

private val LOCAL = Regex("""^(\d{4}-\d{2}-\d{2})[Tt](\d{2}):(\d{2})(?::(\d{2})(?:\.\d{0,9})?)?$""")
private val OFFSET = Regex("""^(.+?)([Zz]|[+-]\d{2}:\d{2}(?::\d{2})?)$""")
private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

/** "yyyy-MM-ddTHH:mm[:ss]" as seconds on a zoneless time line (what LocalDateTime.parse read, to the second); throws when it is not one. */
fun localSeconds(text: String): Long {
    val m = requireNotNull(LOCAL.matchEntire(text)) { "not an ISO date-time: $text" }
    val hour = m.groupValues[2].toInt()
    val minute = m.groupValues[3].toInt()
    val second = m.groupValues[4].ifEmpty { "0" }.toInt()
    require(hour < 24 && minute < 60 && second < 60) { "time of $text" }
    return FleetDate.parse(m.groupValues[1]).toEpochDay * DAY_SECONDS + hour * 3600L + minute * 60L + second
}

/** An ISO date-time with Z or an offset ("2026-10-30T08:30:00-04:00") as its UTC epoch second; throws when it is not one. */
fun offsetSeconds(text: String): Long {
    val m = requireNotNull(OFFSET.matchEntire(text)) { "no offset: $text" }
    val zone = m.groupValues[2]
    if (zone.equals("Z", ignoreCase = true)) return localSeconds(m.groupValues[1])
    val parts = zone.drop(1).split(':').map { it.toInt() }
    val minutes = parts[1]
    val seconds = parts.getOrElse(2) { 0 }
    val offset = parts[0] * 3600L + minutes * 60L + seconds
    require(minutes < 60 && seconds < 60 && offset <= 18 * 3600L) { "offset of $text" }
    return localSeconds(m.groupValues[1]) - (if (zone[0] == '-') -offset else offset)
}

/** "yyyy-MM-ddTHH:mmZ" of an epoch second. */
fun utcStamp(epochSeconds: Long): String = utcMinute(epochSeconds).replace(' ', 'T') + "Z"

/** "d-MMMM-yyyy" with an English month as yyyy-MM-dd, "" when it is not a date; a day past the month's end is its last day, as java.time's smart resolver has it. */
fun englishDate(day: Int, month: String, year: Int): String {
    val m = MONTHS.indexOf(month) + 1
    if (m == 0 || day !in 1..31) return ""
    var d = day
    while (d > 28 && runCatching { FleetDate.of(year, m, d) }.isFailure) d--
    return FleetDate.of(year, m, d).toString()
}

/** Today in the device's zone (FleetClock's offset). */
fun localToday(): FleetDate = FleetClock.nowMs().let { FleetDate.ofEpochDay((it + FleetClock.offsetMs(it)).floorDiv(DAY_MS)) }
