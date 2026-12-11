package app.sterna.agentapi

import app.sterna.core.data.db.UnreadFolderRow
import com.diegonmarcos.superapp.devtools.UnreadReport
import java.net.URLEncoder

/**
 * #2093 Cloud Mail's unread report for the fleet door (`unread/report`, libs:devtools [UnreadReport]): per ACCOUNT (its name, else its login) and per
 * FOLDER (its real name), the exact unread count, never a message window and never an id as a name. A folder counts its cached unread rows, or the
 * server's own counter when none is cached (the folder list's rule). Pure: [build] takes what the stores returned (MailUnreadReportTest).
 */
object MailUnreadReport {
    /** (local account id, the name to show). */
    data class Acc(val id: String, val label: String)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The row's unread: the cached count when the folder has cached unread rows, else the server's counter. */
    fun unreadOf(r: UnreadFolderRow): Int = if (r.cachedUnread > 0) r.cachedUnread else r.serverUnread.coerceAtLeast(0)

    fun build(rows: List<UnreadFolderRow>, accounts: List<Acc>, now: Long): UnreadReport.Report {
        val by = rows.groupBy { it.accountId }
        val known = accounts.map { it.id }.toSet()
        val groups = accounts.map { a ->
            UnreadReport.Group(a.label.ifBlank { a.id }, "account", (by[a.id].orEmpty()).map { r ->
                UnreadReport.Row(r.name.ifBlank { r.role.ifBlank { "Folder" } }, unreadOf(r), r.newest, if (r.role == "inbox") "inbox" else "folder",
                    "folder/${enc(a.id)}/${enc(r.mailboxId)}")
            }.sortedWith(compareByDescending<UnreadReport.Row> { it.unread }.thenBy { it.name }), "")
        } + by.filterKeys { it !in known }.map { (id, rs) ->
            // folders of an account the store no longer lists: shown under a generic name, never the id
            UnreadReport.Group("Removed account", "account", rs.map { UnreadReport.Row(it.name.ifBlank { "Folder" }, unreadOf(it), it.newest, "folder", "") }, "")
        }
        return UnreadReport.Report("cloud-mail", "Cloud Mail: the mailboxes and cached messages of every account", now, groups)
    }
}
