package com.diegonmarcos.cloudagenda.time

import com.diegonmarcos.fleet.platform.FleetCalendar
import com.diegonmarcos.fleet.platform.FleetClock

actual fun nowMillis(): Long = FleetClock.nowMs()

actual fun systemZoneId(): String = FleetCalendar.systemZone()

actual fun zoneOffsetSeconds(zoneId: String, epochSecond: Long): Long = FleetCalendar.offsetMs(zoneId, epochSecond * 1000L) / 1000L
