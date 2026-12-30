package com.diegonmarcos.cloudagenda.data

import android.content.Intent
import com.diegonmarcos.cloudagenda.time.toShared
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The "Add to calendar" Intent (CalendarContract.Events): its extras, read without the provider (no calendar permission). */
object EventIntents {
    const val EXTRA_BEGIN = "beginTime"
    const val EXTRA_END = "endTime"
    const val EXTRA_ALL_DAY = "allDay"
    const val EXTRA_LOCATION = "eventLocation"
    const val EXTRA_DESCRIPTION = "description"
    const val EXTRA_TITLE = "title"
    const val EXTRA_RRULE = "rrule"
    const val EXTRA_TZ = "eventTimezone"
    const val EXTRA_ORGANIZER = "organizer"

    fun isInsert(i: Intent): Boolean = (i.action == Intent.ACTION_INSERT || i.action == Intent.ACTION_EDIT) &&
        (i.type?.endsWith("/event") == true || i.data?.path?.startsWith("/events") == true && i.data?.authority == "com.android.calendar" || i.data?.let { it.scheme == "content" && it.authority == "com.android.calendar" } == true)

    /** [defaultZone] reads a timed event with no eventTimezone extra (the phone's zone). A missing end is one hour (a day when all-day). */
    fun fromIntent(i: Intent, defaultZone: ZoneId = ZoneId.systemDefault()): ImportedEvent? {
        if (!isInsert(i)) return null
        val ex = i.extras
        val allDay = when (val v = ex?.get(EXTRA_ALL_DAY)) { is Boolean -> v; is String -> v.equals("true", true); is Number -> v.toInt() != 0; else -> false }
        fun millis(k: String, d: Long): Long = when (val v = ex?.get(k)) { is Number -> v.toLong(); is String -> v.trim().toLongOrNull() ?: d; else -> d }
        val zone = if (allDay) ZoneOffset.UTC else ex?.getString(EXTRA_TZ)?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: defaultZone
        val title = ex?.getString(EXTRA_TITLE).orEmpty().ifBlank { ex?.getString(Intent.EXTRA_SUBJECT).orEmpty() }
        val now = System.currentTimeMillis()
        val b = millis(EXTRA_BEGIN, now)
        val e = if (i.hasExtra(EXTRA_END)) millis(EXTRA_END, b) else b + if (allDay) 86_400_000L else 3_600_000L
        val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(b), zone)
        var end = LocalDateTime.ofInstant(Instant.ofEpochMilli(maxOf(e, b)), zone)
        // An all-day end is the midnight AFTER the last day (CalendarContract): the last day is the day before.
        if (allDay && end.isAfter(start)) end = end.minusDays(1)
        val guests = (ex?.get(Intent.EXTRA_EMAIL)).let { v ->
            when (v) { is Array<*> -> v.map { it.toString() }; is String -> v.split(',', ';'); is Collection<*> -> v.map { it.toString() }; else -> emptyList() }
        }.map { it.trim() }.filter { it.isNotEmpty() }
        return ImportedEvent(
            title = title, start = start.toShared(), end = end.toShared(), zone = if (allDay) "" else zone.id, allDay = allDay,
            location = ex?.getString(EXTRA_LOCATION).orEmpty(), description = ex?.getString(EXTRA_DESCRIPTION).orEmpty(),
            organizer = ex?.getString(EXTRA_ORGANIZER).orEmpty(), attendees = guests, rrule = ex?.getString(EXTRA_RRULE).orEmpty(),
            mailRef = MailIntents.mailRefOf(ex?.getString(MailIntents.EXTRA_MAIL_REF)).orEmpty(),
            mailLabel = MailIntents.mailLabel(ex?.getString(MailIntents.EXTRA_MAIL_SUBJECT) ?: title, ex?.getString(MailIntents.EXTRA_MAIL_SENDER)),
        )
    }
}
