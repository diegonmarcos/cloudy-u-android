package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import com.diegonmarcos.superapp.boards.InboxItem
import com.diegonmarcos.superapp.boards.UnreadReport
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2017 The unread report and the empty board draw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BoardsReport2017ComposeTest : com.diegonmarcos.superapp.ui.KitPageHarness() {
    private fun it(acc: String, f: String, unread: Boolean) = InboxItem("m", "Cloud Mail", "s", "p", 1_000L, unread, "t", fleet = true, account = acc, folder = f)

    @Test fun `the report shows the total and expands an app into account and folder`() {
        val report = UnreadReport.build(listOf(it("a@x", "Inbox", true), it("a@x", "Inbox", true), it("a@x", "Spam", true)))
        compose.setContent { UnreadReportView(report, now = 61_000L) }
        compose.onNodeWithTag(BoardReportTags.TOTAL).assertIsDisplayed()
        compose.onNodeWithTag(BoardReportTags.app("m")).assertIsDisplayed()
        compose.onNodeWithTag(BoardReportTags.account("m", "a@x")).assertDoesNotExist()
        compose.onNodeWithTag(BoardReportTags.app("m")).performClick()
        compose.onNodeWithTag(BoardReportTags.account("m", "a@x")).assertIsDisplayed()
        compose.onNodeWithTag(BoardReportTags.folder("m", "a@x", "Inbox")).assertIsDisplayed()
    }

    @Test fun `an unnamed account says the source does not give it`() {
        val report = UnreadReport.build(listOf(InboxItem("p", "Chat", "s", "p", 1_000L, true, "t")))
        compose.setContent { UnreadReportView(report, now = 2_000L) }
        compose.onNodeWithTag(BoardReportTags.app("p")).performClick()
        compose.onNodeWithText("This source does not name accounts: its messages are counted together.").assertIsDisplayed()
    }

    @Test fun `the empty board shows its honest note`() {
        compose.setContent { BoardEmptyBody("No source yet.") }
        compose.onNodeWithTag(BoardReportTags.EMPTY).assertIsDisplayed()
        compose.onNodeWithText("No source yet.").assertIsDisplayed()
    }

    @Test fun `age of the newest unread`() {
        assertEquals("-", unreadAge(0L, 5_000L)); assertEquals("just now", unreadAge(1_000L, 5_000L))
    }
}
