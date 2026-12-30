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
