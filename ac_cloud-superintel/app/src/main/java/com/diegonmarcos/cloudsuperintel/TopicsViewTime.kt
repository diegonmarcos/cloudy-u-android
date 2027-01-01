package com.diegonmarcos.cloudsuperintel

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The time a row shows: HH:mm today, "MMM d" this year, "d MMM yyyy" before; blank for 0. */
fun TopicsView.timeLabel(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.ENGLISH): String {
    if (atMs <= 0L) return ""
    val at = Instant.ofEpochMilli(atMs).atZone(zone); val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    return when {
        at.toLocalDate() == now.toLocalDate() -> DateTimeFormatter.ofPattern("HH:mm", locale).format(at)
        at.year == now.year -> DateTimeFormatter.ofPattern("MMM d", locale).format(at)
        else -> DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(at)
    }
}

/** The date chip over a day's messages: "Today", or "December 9" (with the year when not this one). */
fun TopicsView.dayLabel(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.ENGLISH, today: String = "Today"): String {
    val at = Instant.ofEpochMilli(atMs).atZone(zone); val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    return when {
        at.toLocalDate() == now.toLocalDate() -> today
        at.year == now.year -> DateTimeFormatter.ofPattern("MMMM d", locale).format(at)
        else -> DateTimeFormatter.ofPattern("MMMM d, yyyy", locale).format(at)
    }
}
