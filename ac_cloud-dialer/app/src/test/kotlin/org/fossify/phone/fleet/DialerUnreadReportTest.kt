package org.fossify.phone.fleet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2093 Cloud Dialer's unread report: missed calls and voicemail per contact, exact, named (a number only when the log has no name). */
class DialerUnreadReportTest {
    private val entries = listOf(
        DialerUnreadReport.Entry("Ana", "+34600000001", false, 300L),
        DialerUnreadReport.Entry("Ana", "+34600000001", false, 500L),
        DialerUnreadReport.Entry("", "+34911222333", false, 400L),
        DialerUnreadReport.Entry("Ana", "+34600000001", true, 100L),
    ) + (1..260).map { DialerUnreadReport.Entry("Bulk", "+1", false, it.toLong()) }

    @Test fun `missed calls and voicemail per contact with exact counts`() {
        val r = DialerUnreadReport.build(entries, 9L)
        val missed = r.groups.first { it.name == "Missed calls" }
        assertEquals(260, missed.rows.first { it.name == "Bulk" }.unread)
        assertEquals(2, missed.rows.first { it.name == "Ana" }.unread)
        assertEquals(500L, missed.rows.first { it.name == "Ana" }.newest)
        assertEquals("+34911222333", missed.rows.first { it.unread == 1 }.name)
        assertEquals(1, r.groups.first { it.name == "Voicemail" }.rows.single().unread)
        assertEquals(260 + 2 + 1 + 1, r.unread)
    }

    @Test fun `a row names the link that opens its own contact and a group opens the call list`() {
        val r = DialerUnreadReport.build(entries, 9L)
        val missed = r.groups.first { it.name == "Missed calls" }
        assertEquals("call/Ana", missed.rows.first { it.name == "Ana" }.target)
        assertEquals("call/%2B34911222333", missed.rows.first { it.unread == 1 }.target)
        assertEquals("calls", missed.target)
        assertEquals("calls", r.groups.first { it.name == "Voicemail" }.target)
    }

    @Test fun `no entries is an empty report, not an invented count`() {
        assertEquals(0, DialerUnreadReport.build(emptyList(), 1L).unread)
        assertTrue(DialerUnreadReport.build(emptyList(), 1L).groups.all { it.rows.isEmpty() })
    }
}
