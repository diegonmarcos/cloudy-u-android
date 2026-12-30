package com.diegonmarcos.clocktools

import java.time.DayOfWeek
import java.time.ZoneId
import kotlinx.datetime.toKotlinTimeZone

/*
 * #2490 libs:clock-tools-core is kotlinx-datetime now (it compiles for the browser too); the Android half holds java.time
 * values (ClockEngine.zone, the locale's week), so these hand them to the same rules. Nothing is decided here.
 */

private fun DayOfWeek.common(): kotlinx.datetime.DayOfWeek = kotlinx.datetime.DayOfWeek.entries[value - 1]

fun ClockLogic.plan(d: ClockData, now: Long, zone: ZoneId, ringMs: Long): List<ClockLogic.Wakeup> = plan(d, now, zone.toKotlinTimeZone(), ringMs)

fun ClockLogic.fire(d: ClockData, key: String, now: Long, zone: ZoneId, ringMs: Long): ClockLogic.Fired = fire(d, key, now, zone.toKotlinTimeZone(), ringMs)

fun ClockLogic.nextAlarm(d: ClockData, now: Long, zone: ZoneId): Pair<Alarm, Long>? = nextAlarm(d, now, zone.toKotlinTimeZone())

fun ClockLogic.sleepWindow(d: ClockData, now: Long, zone: ZoneId): Pair<Long, Long>? = sleepWindow(d, now, zone.toKotlinTimeZone())

fun ClockLogic.dayBit(d: DayOfWeek): Int = dayBit(d.common())

fun ClockLogic.week(first: DayOfWeek): List<DayOfWeek> = week(first.common()).map { DayOfWeek.of(it.ordinal + 1) }

fun ClockLogic.daysText(days: Int, first: DayOfWeek, short: (DayOfWeek) -> String): String =
    daysText(days, first.common()) { short(DayOfWeek.of(it.ordinal + 1)) }

fun NextCard.restores(d: ClockData, now: Long, zone: ZoneId): Boolean = restores(d, now, zone.toKotlinTimeZone())

fun NextCard.of(d: ClockData, now: Long, zone: ZoneId): NextCard.Next? = of(d, now, zone.toKotlinTimeZone())

fun NextCard.dayOffset(n: NextCard.Next, now: Long, zone: ZoneId): Long = dayOffset(n, now, zone.toKotlinTimeZone())

fun NextCard.skip(d: ClockData, id: Long, now: Long, zone: ZoneId): ClockData = skip(d, id, now, zone.toKotlinTimeZone())

fun ClockCalendar.sync(a: Alarm, sink: CalendarSink, now: Long, zone: ZoneId): Alarm = sync(a, sink, now, zone.toKotlinTimeZone())
