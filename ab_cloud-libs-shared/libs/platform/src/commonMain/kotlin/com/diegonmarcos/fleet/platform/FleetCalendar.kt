package com.diegonmarcos.fleet.platform

import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant

/**
 * #2361 named time zones and date-time texts over kotlinx-datetime, beside [FleetDate] (the calendar date) and [FleetClock] (now): what the screens used
 * java.time.ZoneId, Instant, LocalDateTime and OffsetDateTime for. An instant is epoch millis. Non-Gregorian calendars are not here: the only app that
 * prints them (Cloud Calc) already shares them in ac_cloud-calc/tools/src/commonMain (Calendars.kt, UmmAlQura.kt).
 * Twin: platformZoneData() (the browser loads the IANA zone database).
 */
object FleetCalendar {
    private const val DAY_MS = 86_400_000L

    private fun zone(id: String): TimeZone { platformZoneData(); return TimeZone.of(id) }

    /** The device's zone id. */
    fun systemZone(): String { platformZoneData(); return TimeZone.currentSystemDefault().id }

    /** The UTC offset of [zoneId] at [atMs], in millis (daylight saving included). Throws for an unknown id, as ZoneId.of does. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun offsetMs(zoneId: String, atMs: Long): Long = zone(zoneId).offsetAt(Instant.fromEpochMilliseconds(atMs)).totalSeconds * 1000L

    fun dateAt(atMs: Long, zoneId: String): FleetDate = FleetDate.ofEpochDay((atMs + offsetMs(zoneId, atMs)).floorDiv(DAY_MS))

    /** Seconds since local midnight in [zoneId]. */
    fun secondOfDay(atMs: Long, zoneId: String): Int = ((atMs + offsetMs(zoneId, atMs)).mod(DAY_MS) / 1000).toInt()

    /** The instant of a wall-clock time in [zoneId]. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun millisOf(date: FleetDate, hour: Int, minute: Int, second: Int, zoneId: String): Long =
        LocalDateTime.parse("$date" + "T" + two(hour) + ":" + two(minute) + ":" + two(second)).toInstant(zone(zoneId)).toEpochMilliseconds()

    /** An ISO instant with Z or an offset ("2026-01-02T03:04:05.5+01:00") as epoch millis; null when it is not one. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun parseInstant(text: String): Long? = runCatching { Instant.parse(text).toEpochMilliseconds() }.getOrNull()

    /** An ISO date-time without offset, read in [zoneId]; null when it is not one. */
    @OptIn(kotlin.time.ExperimentalTime::class)
    fun parseLocal(text: String, zoneId: String): Long? {
        val zone = zone(zoneId)
        return runCatching { LocalDateTime.parse(text).toInstant(zone).toEpochMilliseconds() }.getOrNull()
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')
}

internal expect fun platformZoneData()
