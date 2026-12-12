package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2103 the app wired to the feed's server halves: P3 "Load older" reads the relay's history before the oldest item the phone holds,
 * P8 search asks the feed's own server search (and Cloud Chat's, newest first), P4 marking a chat read also sets the server's read mark.
 * The HTTP calls are libs:chat C3BotFeedClient's (C3BotFeedTest: routes, the bearer on every leg, fallback, no bearer = no call).
 */
class FeedServerHalvesTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val api = FakeFeed()
    private val store = MemStore()
    private fun backend() = FeedBackend(api, decl, store, { "tok" to "" }, { "g1" }, { })

    /** Items 1..n exist only on the relay (the phone never read them); later ones are read normally. */
    private fun serverHistory(n: Int, topic: String? = null) {
        repeat(n) { api.text("old$it", "old $it", topic) }
        api.serverOnly += api.items.toList(); api.items.clear()
    }

    @Test fun loadOlderReadsTheServerHistoryBeforeTheOldestItemThePhoneHolds() {
        serverHistory(3)
        api.text("n1", "new 1", null); api.text("n2", "new 2", null)
        val b = backend(); b.connect()
        assertEquals(listOf("new 1", "new 2"), b.posts(FeedBackend.DM_ID, 2).map { it.message })
        assertTrue("enough on the phone: no server call", api.olderCalls.isEmpty())
        assertEquals(listOf("old 0", "old 1", "old 2", "new 1", "new 2"), b.posts(FeedBackend.DM_ID, 10).map { it.message })
        assertEquals(listOf(4L), api.olderCalls.toList())
    }

    @Test fun whenTheServerHasNothingOlderItIsNotAskedAgainForTheSameCursor() {
        api.text("x1", "a", "running"); api.text("n1", "dm", null)
        val b = backend(); b.connect()
        b.posts(FeedBackend.DM_ID, 10); b.posts(FeedBackend.DM_ID, 10)
        assertTrue("oldest seq 1: nothing can be older", api.olderCalls.isEmpty())
        val c = FakeFeed(); val b2 = FeedBackend(c, decl, MemStore(), { "tok" to "" }, { "g1" }, { })
        c.text("y0", "pad", "running"); c.text("y1", "pad", "running"); c.serverOnly += c.items.toList(); c.items.clear()
        c.text("y2", "dm", null); b2.connect()
        c.serverOnly.clear()   // the relay dropped them (its 2000-item window): the page comes back empty
        b2.posts(FeedBackend.DM_ID, 10); b2.posts(FeedBackend.DM_ID, 10)
        assertEquals(listOf(3L), c.olderCalls.toList())
    }

    @Test fun aServerThatCannotServeOlderHistoryKeepsWhatThePhoneHas() {
        serverHistory(2)
        api.text("n1", "new", null)
        val b = backend(); b.connect()
        api.down = FeedException(0, "x")
        assertEquals(listOf("new"), b.posts(FeedBackend.DM_ID, 10).map { it.message })
    }

    @Test fun searchAsksTheFeedServerOverItsWholeHistory() {
        serverHistory(2)
        api.text("n1", "the needle is here", null)
        val b = backend(); b.connect()
        api.serverOnly += api.serverOnly[0].copy(id = "deep", text = "an old needle")
        assertEquals(listOf("the needle is here", "an old needle"), b.search("NEEDLE").map { it.message })
        assertEquals(1, api.searchCalls)
    }

    @Test fun markingAChatReadSetsTheServerMarkToItsNewestItem() {
        api.text("d1", "dm 1", null); api.text("r1", "run", "running"); api.text("d2", "dm 2", null)
        val b = backend(); b.connect()
        b.markRead(FeedBackend.DM_ID)
        assertEquals(Triple<String?, Int?, Long>(null, null, 3L), api.marks.last())
        val running = b.publicChannels().first { it.name.endsWith("running") }
        b.markRead(running.id)
        assertEquals(Triple<String?, Int?, Long>("-100", null, 2L), api.marks.last())
    }
}
