package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.devtools.PageLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2103 P2 (interim, until FCM) the background receive: one long-poll pull from the durable cursor notifies what is new to this device and
 * not mine, once; a first run only takes the baseline; the notification opens THAT chat (the `page:` link Topics already opens).
 */
class TopicsReceiveTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val api = FakeFeed()
    private val store = MemStore()
    private fun feed() = FeedBackend(api, decl, store, { "tok" to "" }, { "g" }, { })
    private val seen = mutableListOf<List<String>>()
    private val notify: (String, String, String, String) -> Unit = { t, s, x, c -> seen += listOf(t, s, x, c) }

    @Test fun aFirstRunTakesTheBaselineAndNotifiesNothing() {
        api.text("old1", "history", "running"); api.text("old2", "more history", null)
        assertEquals(0, TopicsReceiveWorker.receive(feed(), notify, 0))
        assertTrue(seen.isEmpty()); assertEquals(2L, store.cursor)
    }

    @Test fun newItemsAreNotifiedOnceAndNeverMine() {
        api.text("old1", "history", "running")
        TopicsReceiveWorker.receive(feed(), notify, 0)
        api.text("n1", "deploy finished", "running"); api.text("n2", "a question for you", null)
        api.add(com.diegonmarcos.superapp.chat.FeedItem(0, "mine", 500, 1, "owner", "dm", "", null, null, null, "me", "my own words"))
        assertEquals(2, TopicsReceiveWorker.receive(feed(), notify, 0))
        val running = FeedBackend.FEED_PREFIX + decl.channelName(decl.groups[0].g, "running")
        val label = decl.groups[0].topics.first { it.t == "running" }.l
        assertEquals(listOf("${decl.groups[0].gn} $label", decl.dmLabel, "deploy finished", running), seen[0])
        assertEquals(listOf(decl.dmLabel, "a question for you", FeedBackend.DM_ID), listOf(seen[1][0], seen[1][2], seen[1][3]))
        seen.clear()
        assertEquals("the same items are never notified twice", 0, TopicsReceiveWorker.receive(feed(), notify, 0)); assertTrue(seen.isEmpty())
    }

    @Test fun aPollVoteOnAKnownItemIsNotANewMessage() {
        api.poll("p1", "approvals")
        TopicsReceiveWorker.receive(feed(), notify, 0)
        api.poll("p1", "approvals", chosen = listOf(0))
        assertEquals(0, TopicsReceiveWorker.receive(feed(), notify, 0))
    }

    /** #2200 the private mesh is token-free: with no Cloud Account bearer the background pull still reads (the first run only takes the baseline). */
    @Test fun withoutTheBearerTheTokenFreeMeshIsStillRead() {
        api.text("n1", "x", null)
        assertEquals(0, FeedBackend(api, decl, store, { "" to FeedBackend.NOT_DELIVERED }, { "g" }, { }).pull(0).size)
        assertTrue(api.reads.isNotEmpty())
    }

    /** The link a notification carries is the one SiOpen turns into the Topics row of that chat. */
    @Test fun theNotificationOpensThatChat() {
        api.text("m1", "x", "running")
        val f = feed(); f.connect()
        val link = TopicsReceiveWorker.linkOf(f)
        val running = FeedBackend.FEED_PREFIX + decl.channelName(decl.groups[0].g, "running")
        assertEquals(SiOpen.Row(TopicsView.DM_KEY), SiOpen.rowOf(PageLink.parse(link(FeedBackend.DM_ID))))
        assertEquals(SiOpen.Row(decl.groups[0].g, "running"), SiOpen.rowOf(PageLink.parse(link(running))))
        assertEquals(SiOpen.Row(TopicsView.OTHER_PREFIX + "town square/1"), SiOpen.rowOf(PageLink.parse(link("town square/1"))))
    }

    @Test fun aFailedRunRetriesUpToItsCap() {
        assertEquals(androidx.work.ListenableWorker.Result.success(), TopicsReceiveWorker.retryOrStop(true, 0, 3))
        assertEquals(androidx.work.ListenableWorker.Result.retry(), TopicsReceiveWorker.retryOrStop(false, 1, 3))
        assertEquals(androidx.work.ListenableWorker.Result.failure(), TopicsReceiveWorker.retryOrStop(false, 2, 3))
    }

    @Test fun theJobIsDeclaredWithItsStore() {
        val jobs = Data.buildJson().getJSONObject("background_network").getJSONArray("jobs")
        val j = (0 until jobs.length()).map { jobs.getJSONObject(it) }.single { it.getString("id") == TopicsReceiveWorker.JOB }
        assertEquals("feed-items", j.getString("store")); assertTrue(j.getString("why").isNotBlank())
    }
}
