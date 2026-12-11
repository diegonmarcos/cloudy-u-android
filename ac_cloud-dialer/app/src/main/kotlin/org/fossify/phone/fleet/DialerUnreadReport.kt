package org.fossify.phone.fleet

import android.content.Context
import android.provider.CallLog
import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.devtools.UnreadReport

/**
 * #2093 Cloud Dialer's unread report for the fleet door (`unread/report`): the call log's NEW missed calls and voicemails, per contact (the name the
 * log cached for the number, else the number itself), exact counts and the newest time. Nothing from the notification shade. [build] is pure
 * (DialerUnreadReportTest); [read] only fetches the rows (READ_CALL_LOG, which this app already holds).
 */
object DialerUnreadReport {
    /** The row-tap links this report names (and MainActivity opens): `page:call/<who>` = the Recents tab narrowed to that contact, `page:calls` = the Recents tab. */
    const val CALL_PAGE = "call"
    const val CALLS_PAGE = "calls"

    /** One unread log entry: who ([name] may be blank), the number, the kind and when. */
    data class Entry(val name: String, val number: String, val voicemail: Boolean, val date: Long)

    fun build(entries: List<Entry>, now: Long): UnreadReport.Report {
        fun rows(list: List<Entry>, kind: String) = list.groupBy { it.name.ifBlank { it.number }.ifBlank { "Unknown number" } }
            .map { (who, es) -> UnreadReport.Row(who, es.size, es.maxOf { it.date }, kind, PageLink.target(CALL_PAGE, who)) }
            .sortedWith(compareByDescending<UnreadReport.Row> { it.unread }.thenBy { it.name })
        val groups = listOf(
            UnreadReport.Group("Missed calls", "calls", rows(entries.filter { !it.voicemail }, "missed"), PageLink.target(CALLS_PAGE)),
            UnreadReport.Group("Voicemail", "calls", rows(entries.filter { it.voicemail }, "voicemail"), PageLink.target(CALLS_PAGE)),
        )
        return UnreadReport.Report("cloud-dialer", "Cloud Dialer: the call log's new missed calls and voicemail", now, groups)
    }

    fun read(ctx: Context): List<Entry> {
        val out = ArrayList<Entry>()
        ctx.contentResolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
            "${CallLog.Calls.NEW} = 1 AND ${CallLog.Calls.TYPE} IN (?, ?)", arrayOf(CallLog.Calls.MISSED_TYPE.toString(), CallLog.Calls.VOICEMAIL_TYPE.toString()),
            "${CallLog.Calls.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) out += Entry(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getInt(2) == CallLog.Calls.VOICEMAIL_TYPE, c.getLong(3))
        }
        return out
    }
}
