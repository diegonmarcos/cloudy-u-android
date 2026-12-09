package app.sterna.ui.message

import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * #2064 step 10: the reader's "Add to a Task" and "Add to Event". Both hand the open message to Cloud Tasks, prefilled,
 * with a link back (`cloudmail://message/<account>/<id>`, answered by [app.sterna.CloudMailLink]) and the reference
 * Cloud Tasks stores as a MAIL attachment (`mail:<account>/<id>`, exactly its `MailLink.build`). Nothing here needs a
 * network: the facts come from the message on screen.
 *
 * The builders return a plain [Spec] so every extra is unit-testable on the JVM; [toIntent] is the only Android part.
 */
object TaskIntents {
    /** Cloud Tasks' new task contract (ac_cloud-tasks MainActivity filter, `offerTask`). */
    const val ACTION_NEW_TASK = "com.diegonmarcos.cloud.action.NEW_TASK"
    const val EXTRA_MAIL_REF = "com.diegonmarcos.cloud.extra.MAIL_REF"
    const val EXTRA_MAIL_SUBJECT = "com.diegonmarcos.cloud.extra.MAIL_SUBJECT"
    const val EXTRA_MAIL_SENDER = "com.diegonmarcos.cloud.extra.MAIL_SENDER"
    const val EXTRA_TITLE = "title"
    const val EXTRA_DETAILS = "details"
    const val EXTRA_DESCRIPTION = "description"
    const val EXTRA_ORGANIZER = "organizer"
    const val EXTRA_BEGIN = "beginTime"
    /** `CalendarContract.Events.CONTENT_URI`, as text so the builder stays JVM-pure. */
    const val EVENTS_URI = "content://com.android.calendar/events"
    const val ACTION_INSERT = "android.intent.action.INSERT"
    const val MAX_TITLE = 200
    const val MAX_DETAILS = 2000
    const val MAX_PREVIEW = 500

    /** What the reader knows about the message on screen. */
    data class MailFacts(
        val accountId: String,
        val emailId: String,
        val subject: String,
        val senderName: String?,
        val senderAddress: String?,
        val preview: String?,
    )

    data class Spec(val action: String, val data: String?, val pkg: String?, val extras: Map<String, Any>)

    /** Percent-encoding of one path segment, `+` never standing for a space (Cloud Tasks decodes with URLDecoder). */
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun mailRef(accountId: String, emailId: String): String = "mail:" + enc(accountId) + "/" + enc(emailId)
    fun mailLink(accountId: String, emailId: String): String = "cloudmail://message/" + enc(accountId) + "/" + enc(emailId)

    private fun from(m: MailFacts): String {
        val name = m.senderName?.trim().orEmpty()
        val addr = m.senderAddress?.trim().orEmpty()
        return when {
            name.isNotEmpty() && addr.isNotEmpty() -> "$name <$addr>"
            else -> name.ifEmpty { addr }
        }
    }

    private fun detailsOf(m: MailFacts, withLink: Boolean): String = buildString {
        val f = from(m)
        if (f.isNotEmpty()) append("From: ").append(f)
        val p = m.preview?.trim().orEmpty().take(MAX_PREVIEW)
        if (p.isNotEmpty()) { if (isNotEmpty()) append('\n'); append(p) }
        if (withLink) { if (isNotEmpty()) append("\n\n"); append(mailLink(m.accountId, m.emailId)) }
    }.take(MAX_DETAILS)

    private fun mailExtras(m: MailFacts): Map<String, Any> = buildMap {
        put(EXTRA_MAIL_REF, mailRef(m.accountId, m.emailId))
        put(EXTRA_MAIL_SUBJECT, m.subject.take(MAX_TITLE))
        m.senderAddress?.trim()?.takeIf { it.isNotEmpty() }?.let { put(EXTRA_MAIL_SENDER, it) }
    }

    /** "Add to a Task": Cloud Tasks opens its New task sheet prefilled; nothing is saved until the user confirms there. */
    fun newTask(m: MailFacts, pkg: String, fallbackTitle: String): Spec = Spec(
        action = ACTION_NEW_TASK,
        data = null,
        pkg = pkg,
        extras = buildMap {
            put(EXTRA_TITLE, m.subject.trim().ifEmpty { fallbackTitle }.take(MAX_TITLE))
            put(EXTRA_DETAILS, detailsOf(m, withLink = false))
            putAll(mailExtras(m))
        },
    )

    /**
     * "Add to Event": the calendar insert contract Cloud Tasks already answers (`EventIntents.fromIntent`), starting at the
     * next full hour (no end: one hour by default there). [pkg] null = any calendar app (the fallback when Cloud Tasks is
     * not installed); the link back is in the description either way, so the feature degrades, it does not break.
     */
    fun newEvent(m: MailFacts, pkg: String?, nowMs: Long, zone: ZoneId, fallbackTitle: String): Spec = Spec(
        action = ACTION_INSERT,
        data = EVENTS_URI,
        pkg = pkg,
        extras = buildMap {
            put(EXTRA_TITLE, m.subject.trim().ifEmpty { fallbackTitle }.take(MAX_TITLE))
            put(EXTRA_DESCRIPTION, detailsOf(m, withLink = true))
            m.senderAddress?.trim()?.takeIf { it.isNotEmpty() }?.let { put(EXTRA_ORGANIZER, it) }
            put(EXTRA_BEGIN, nextFullHour(nowMs, zone))
            putAll(mailExtras(m))
        },
    )

    fun nextFullHour(nowMs: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()

    fun toIntent(s: Spec): Intent {
        val i = Intent(s.action)
        s.data?.let { i.data = Uri.parse(it) }
        s.pkg?.let { i.setPackage(it) }
        for ((k, v) in s.extras) when (v) {
            is Long -> i.putExtra(k, v)
            is Int -> i.putExtra(k, v)
            is Boolean -> i.putExtra(k, v)
            else -> i.putExtra(k, v.toString())
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
