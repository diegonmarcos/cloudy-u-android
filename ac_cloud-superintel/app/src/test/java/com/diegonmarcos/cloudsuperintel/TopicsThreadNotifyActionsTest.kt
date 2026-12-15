package com.diegonmarcos.cloudsuperintel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2103 P6 the thread view (the root and every answer to it, found through the reply chain) and P2 the Reply / Mark as read actions of a notification. */
class TopicsThreadNotifyActionsTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private fun msg(id: String, replyTo: String = "", at: Long = 0, c: String = "c") = TopicMessage(id, c, "ann", "text $id", at, false, replyTo = replyTo)
    private fun data(vararg ms: TopicMessage) = TopicsData(decl, null, emptyList(), messages = ms.groupBy { it.channelId })

    @Test fun theThreadOfAnyMessageStartsAtItsRootAndHoldsEveryAnswerOldestFirst() {
        val d = data(msg("a", at = 1), msg("b", "a", 5), msg("c2", "b", 9), msg("x", at = 3), msg("d", "a", 7), msg("y", "x", 4))
        for (m in listOf("a", "b", "c2", "d")) assertEquals(listOf("a", "b", "d", "c2"), TopicsView.replyThread(d, d.messages["c"]!!.first { it.id == m }).map { it.id })
        assertEquals(listOf("x", "y"), TopicsView.replyThread(d, d.messages["c"]!!.first { it.id == "y" }).map { it.id })
    }

    @Test fun theReplyChipCountsDirectAndNestedAnswersAndIsZeroForALeaf() {
        val d = data(msg("a", at = 1), msg("b", "a", 5), msg("c2", "b", 9), msg("x", at = 3))
        fun n(id: String) = TopicsView.replyCount(d, d.messages["c"]!!.first { it.id == id })
        assertEquals(2, n("a")); assertEquals(1, n("b")); assertEquals(0, n("c2")); assertEquals(0, n("x"))
    }

    @Test fun aReplyToAnUnloadedMessageIsItsOwnRootAndALoopDoesNotHang() {
        val d = data(msg("a", "gone", 1), msg("p", "q", 2), msg("q", "p", 3))
        assertEquals("a", TopicsView.threadRoot(d, d.messages["c"]!!.first { it.id == "a" }).id)
        assertEquals(2, TopicsView.replyThread(d, d.messages["c"]!!.first { it.id == "p" }).size)
    }

    private val api = FakeFeed()
    private fun feed() = FeedBackend(api, decl, MemStore(), { "tok" to "" }, { "g" }, { })

    @Test fun theReplyActionSendsTheTextToThatChatAsAnAnswerToTheNotifiedPost() {
        api.text("old", "x", null)
        val f = feed(); f.pull(0)
        val ids = mutableListOf<String>()
        api.text("n1", "a question", null)
        TopicsReceiveWorker.receiveWith(f, { _, _, _, _, id -> ids += id }, 0)
        assertEquals(listOf("n1"), ids)
        assertTrue(TopicsNotifyActions.perform(f, TopicsNotifyActions.ACTION_REPLY, FeedBackend.DM_ID, "  yes  ", ids[0]))
        assertEquals(listOf(Triple("yes", null as String?, "n1" as String?)), api.sent)
    }

    @Test fun anEmptyReplyAnUnknownActionOrNoChatDoesNothing() {
        val f = feed()
        assertFalse(TopicsNotifyActions.perform(f, TopicsNotifyActions.ACTION_REPLY, FeedBackend.DM_ID, "   ", ""))
        assertFalse(TopicsNotifyActions.perform(f, "other", FeedBackend.DM_ID, "hi", ""))
        assertFalse(TopicsNotifyActions.perform(f, TopicsNotifyActions.ACTION_REPLY, "", "hi", ""))
        assertTrue(api.sent.isEmpty())
    }

    @Test fun aRefusedReplyReportsFailureSoTheNotificationStays() {
        val f = feed(); api.refuse = true
        assertFalse(TopicsNotifyActions.perform(f, TopicsNotifyActions.ACTION_REPLY, FeedBackend.DM_ID, "hi", ""))
    }

    @Test fun markAsReadMovesTheLocalAndTheServerMark() {
        api.text("old", "x", null)
        val f = feed(); f.pull(0)
        api.text("n1", "hello", null)
        assertEquals(1, f.pull(0).size)
        assertTrue(TopicsNotifyActions.perform(f, TopicsNotifyActions.ACTION_MARK_READ, FeedBackend.DM_ID, "", ""))
        assertEquals("the server mark is set to the newest item", 1, api.marks.size)
        assertEquals(api.items.maxOf { it.seq }, api.marks[0].third)
    }
}
