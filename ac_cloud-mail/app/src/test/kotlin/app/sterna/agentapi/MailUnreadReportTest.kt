package app.sterna.agentapi

import app.sterna.core.data.db.UnreadFolderRow
import app.sterna.agentapi.MailUnreadReport.Acc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2093 Cloud Mail's unread report: names not ids, exact counts past 200, the server's counter when nothing is cached, the folder deep link.
 * Planted defects (each must turn the matching check red): a report that shows an id as a name, one that caps at 200, one that drops the server counter.
 */
class MailUnreadReportTest {
    private fun row(acc: String, id: String, name: String, role: String, server: Int, cached: Int, newest: Long = 5L) = UnreadFolderRow(acc, id, name, role, server, cached, newest)
    private val accounts = listOf(Acc("3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77", "diego@example.org"), Acc("b", "Work"))
    private val rows = listOf(
        row("3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77", "mbx-inbox-id", "Inbox", "inbox", 0, 1342),
        row("3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77", "mbx-news", "Newsletters", "", 87, 0),
        row("3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77", "mbx-empty", "Archive", "archive", 0, 0),
        row("b", "x1", "Inbox", "inbox", 4, 3),
    )

    private fun violations(rep: com.diegonmarcos.superapp.devtools.UnreadReport.Report, idsToHide: Set<String>): List<String> {
        val bad = ArrayList<String>()
        for (g in rep.groups) {
            if (g.name in idsToHide) bad += "group named by id ${g.name}"
            for (r in g.rows) {
                if (r.name in idsToHide || r.name.startsWith("mbx-")) bad += "row named by id ${r.name}"
                if (r.unread == 200) bad += "row capped at 200: ${r.name}"
            }
        }
        return bad
    }

    @Test fun `exact counts past 200 by account and folder name`() {
        val rep = MailUnreadReport.build(rows, accounts, 10L)
        assertEquals(listOf("diego@example.org", "Work"), rep.groups.map { it.name })
        val inbox = rep.groups[0].rows.first { it.name == "Inbox" }
        assertEquals(1342, inbox.unread)
        assertEquals(87, rep.groups[0].rows.first { it.name == "Newsletters" }.unread)
        assertEquals(1342 + 87 + 3, rep.unread)
        assertEquals(emptyList<String>(), violations(rep, accounts.map { it.id }.toSet()))
    }

    @Test fun `the folder row opens that folder by an encoded account and mailbox`() {
        val r = MailUnreadReport.build(listOf(row("a b", "m/1", "Inbox", "inbox", 0, 2)), listOf(Acc("a b", "A")), 1L).groups[0].rows[0]
        assertEquals("folder/a%20b/m%2F1", r.target)
        assertEquals("inbox", r.kind)
    }

    @Test fun `planted defects are caught`() {
        val capped = MailUnreadReport.build(rows, accounts, 1L).let { rep -> rep.copy(groups = rep.groups.map { g -> g.copy(rows = g.rows.map { it.copy(unread = minOf(it.unread, 200)) }) }) }
        assertTrue(violations(capped, emptySet()).any { it.startsWith("row capped") })
        val ided = MailUnreadReport.build(rows, accounts, 1L).let { rep -> rep.copy(groups = rep.groups.map { it.copy(name = "3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77") }) }
        assertTrue(violations(ided, accounts.map { it.id }.toSet()).isNotEmpty())
        assertFalse(MailUnreadReport.unreadOf(row("a", "m", "Inbox", "inbox", 87, 0)) == 0)
        assertEquals(87, MailUnreadReport.unreadOf(row("a", "m", "Inbox", "inbox", 87, 0)))
    }
}
