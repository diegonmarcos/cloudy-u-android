package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.cloudagenda.time.LocalDateTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A new id for a row or an attachment. */
@OptIn(ExperimentalUuidApi::class)
fun newEntityId(): String = Uuid.random().toString()

/**
 * #1766 one event handed to Cloud Tasks by another app ("Add to calendar" or an .ics file). [start] / [end] are local
 * date-times in [zone]; an [allDay] event covers the dates [start]..[end] inclusive (ICS DTEND is already folded back
 * by one day). [uid] is the ICS UID (blank for an Intent: it never dedupes).
 */
data class ImportedEvent(
    val uid: String = "",
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val zone: String = "",
    val allDay: Boolean = false,
    val location: String = "",
    val description: String = "",
    val organizer: String = "",
    val attendees: List<String> = emptyList(),
    val rrule: String = "",
    val alarms: List<String> = emptyList(),
    /** #2064 the mail this event was made from (Cloud Mail's Add to Event): `mail:<account>/<id>`, attached as MAIL. */
    val mailRef: String = "",
    val mailLabel: String = "",
) {
    /** The calendar views read dates only (Task.dateTarget / dateDeadline); the time of day and the rest go in the details. */
    fun toTask(id: String, listId: String, old: Task? = null): Task = Task(
        id = id, listId = listId, name = title.ifBlank { "(no title)" }, details = detailsText(),
        dateTarget = start.toLocalDate().toString(), dateDeadline = lastDay().toString(), location = location,
        parentId = old?.parentId, status = old?.status ?: TaskStatus.ACTION, position = old?.position ?: 0,
        tagIds = old?.tagIds ?: emptySet(), attachments = withMail(old?.attachments ?: emptyList()),
    )

    /** #2064 the mail reference joins the attachments once (an update of the same event does not add it twice). */
    private fun withMail(existing: List<Attachment>): List<Attachment> =
        if (mailRef.isBlank() || existing.any { it.kind == AttachmentKind.MAIL && it.uri == mailRef }) existing
        else existing + Attachment(newEntityId(), AttachmentKind.MAIL, mailRef, mailLabel.ifBlank { title.ifBlank { "Mail" } })

    fun lastDay(): LocalDate = end.toLocalDate().let { if (it.isBefore(start.toLocalDate())) start.toLocalDate() else it }

    fun detailsText(): String = buildList {
        add(if (allDay) "All day" else "${stamp(start)} - ${stamp(end)}" + zone.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty())
        if (organizer.isNotBlank()) add("Organizer: $organizer")
        if (attendees.isNotEmpty()) add("Guests: " + attendees.joinToString(", "))
        if (rrule.isNotBlank()) add("Repeats: $rrule")
        if (alarms.isNotEmpty()) add("Reminders: " + alarms.joinToString(", "))
        if (description.isNotBlank()) add("").also { add(description) }
    }.joinToString("\n")

    /** yyyy-MM-dd HH:mm */
    private fun stamp(t: LocalDateTime): String =
        "${t.toLocalDate()} " + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0')
}

/** What to do with an imported event whose UID is already in the store. */
enum class DuplicateChoice { UPDATE, SKIP }
