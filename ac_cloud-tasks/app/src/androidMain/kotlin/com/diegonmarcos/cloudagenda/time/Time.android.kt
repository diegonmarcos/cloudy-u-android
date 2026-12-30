package com.diegonmarcos.cloudagenda.time

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

actual fun nowMillis(): Long = System.currentTimeMillis()

actual fun systemZoneId(): String = ZoneId.systemDefault().id

actual fun zoneOffsetSeconds(zoneId: String, epochSecond: Long): Long =
    ZoneId.of(zoneId).rules.getOffset(Instant.ofEpochSecond(epochSecond)).totalSeconds.toLong()

// ── java.time at the APK's edges: the pickers, the Intent reader and the localised names ──

fun LocalDate.toJava(): java.time.LocalDate = java.time.LocalDate.ofEpochDay(toEpochDay())

fun java.time.LocalDate.toShared(): LocalDate = LocalDate.ofEpochDay(toEpochDay())

fun LocalDateTime.toJava(): java.time.LocalDateTime = java.time.LocalDateTime.ofEpochSecond(epochSecond(), 0, ZoneOffset.UTC)

fun java.time.LocalDateTime.toShared(): LocalDateTime = LocalDateTime.ofEpochSecond(toEpochSecond(ZoneOffset.UTC))

val LocalDate.month: java.time.Month get() = java.time.Month.of(monthValue)

val YearMonth.month: java.time.Month get() = java.time.Month.of(monthValue)

fun DayOfWeek.getDisplayName(style: TextStyle, locale: Locale): String = java.time.DayOfWeek.of(value).getDisplayName(style, locale)
