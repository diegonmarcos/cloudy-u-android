package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.agent.MailLink
import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.cloudagenda.time.systemZoneId
import com.diegonmarcos.cloudagenda.time.zoneOffsetSeconds

/**
 * #2064 Cloud Mail's reader menu: "Add to a Task" ([ACTION_NEW_TASK]) and "Add to Event" (the calendar INSERT that
 * [EventIntents] reads, plus [EXTRA_MAIL_REF]). Both carry the mail's reference (`mail:<account>/<id>`, [MailLink]),
 * which becomes a MAIL attachment: tapping it returns to the message (Links.openMail, `cloudmail://message/...`).
 *
 * Inputs are plain text from another app: length capped, a reference that is not a mail link is dropped.
 */
object MailIntents {
    const val ACTION_NEW_TASK = "com.diegonmarcos.cloud.action.NEW_TASK"
    const val EXTRA_MAIL_REF = "com.diegonmarcos.cloud.extra.MAIL_REF"
    const val EXTRA_MAIL_SUBJECT = "com.diegonmarcos.cloud.extra.MAIL_SUBJECT"
    const val EXTRA_MAIL_SENDER = "com.diegonmarcos.cloud.extra.MAIL_SENDER"
    const val EXTRA_TITLE = "title"
    const val EXTRA_DETAILS = "details"
    const val EXTRA_DUE = "due"
    const val MAX_TITLE = 200
    const val MAX_DETAILS = 2000
    const val MAX_LABEL = 200
    const val MAX_REF = 2048

    /** A task offered by another app, not yet saved: the New task sheet shows it and saves only on confirm. */
    data class IncomingTask(
        val title: String,
        val details: String,
        val due: LocalDate?,
        val mailRef: String?,
        val mailLabel: String,
    )

    /** A valid mail reference, or null (not a `mail:` link, too long, undecodable). */
    fun mailRefOf(raw: String?): String? {
        val r = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_REF } ?: return null
        return runCatching { MailLink.parse(r) }.getOrNull()?.let { r }
    }

    fun mailLabel(subject: String?, sender: String?): String =
        (subject?.trim().orEmpty().ifEmpty { sender?.trim().orEmpty() }).take(MAX_LABEL)

    /** Pure form of fromIntent (the APK): the action and the string / long extras. */
    fun taskOf(action: String?, extras: Map<String, Any?>, zone: String = systemZoneId()): IncomingTask? {
        if (action != ACTION_NEW_TASK) return null
        val title = (extras[EXTRA_TITLE] as? String)?.trim().orEmpty().take(MAX_TITLE)
        val details = (extras[EXTRA_DETAILS] as? String).orEmpty().take(MAX_DETAILS)
        val ref = mailRefOf(extras[EXTRA_MAIL_REF] as? String)
        if (title.isEmpty() && ref == null) return null
        val due = when (val d = extras[EXTRA_DUE]) {
            is Number -> dateOf(d.toLong(), zone)
            is String -> d.trim().toLongOrNull()?.let { dateOf(it, zone) }
            else -> null
        }
        val label = mailLabel(extras[EXTRA_MAIL_SUBJECT] as? String ?: title, extras[EXTRA_MAIL_SENDER] as? String)
        return IncomingTask(title = title.ifEmpty { label }, details = details, due = due, mailRef = ref, mailLabel = label)
    }

    private fun dateOf(ms: Long, zone: String): LocalDate {
        val second = ms.floorDiv(1000L)
        return LocalDate.ofEpochDay((second + zoneOffsetSeconds(zone, second)).floorDiv(86_400L))
    }

    /** The task the sheet saves: the mail attached as a MAIL attachment, the due date as the deadline. */
    fun toTask(t: IncomingTask, id: String, listId: String, title: String, details: String, attachmentId: String): Task = Task(
        id = id, listId = listId, name = title.trim().take(MAX_TITLE).ifBlank { "(no title)" }, details = details.take(MAX_DETAILS),
        dateDeadline = t.due?.toString(),
        attachments = t.mailRef?.let { listOf(Attachment(attachmentId, AttachmentKind.MAIL, it, t.mailLabel.ifBlank { "Mail" })) }.orEmpty(),
    )
}
