package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.chat.FeedReply
import com.diegonmarcos.superapp.chat.FeedTransport
import org.junit.Assert.fail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2103 the app wired to the feed's server halves: P3 "Load older" reads the relay's history before the oldest item the phone holds,
 * P8 search asks the feed's own server search (and Cloud Chat's, newest first), P4 marking a chat read also sets the server's read mark.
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

    private val page = """{"ok":true,"head":9,"cursor":5,"more":true,"items":[
        {"seq":5,"id":"a","ts":100,"rev":1,"kind":"text","surface":"dm","chat_id":"1","thread_id":null,"from":"c3-bot","text":"old"}]}"""

    @Test fun theHistoryClientCallsItsRoutesWithTheBearerAndFallsThroughLikeTheFeedClient() {
        val seen = mutableListOf<Triple<String, String, String?>>()
        val bodies = mutableListOf<String?>()
        var firstDown = true
        val t = FeedTransport { m, u, h, b, _, _ ->
            seen += Triple(m, u, h["Authorization"]); bodies += b?.toString(Charsets.UTF_8)
            if (u.startsWith("http://mesh") && firstDown) throw java.io.IOException("no route") else FeedReply(200, page.toByteArray())
        }
        val c = FeedHistoryClient(listOf("http://mesh/c3bot/feed", "http://edge/c3bot/feed/"), t) { "tok" }
        assertEquals(listOf("a"), c.older(40, 25).items.map { it.id })
        assertEquals(listOf("GET http://mesh/c3bot/feed?before=40&limit=25", "GET http://edge/c3bot/feed?before=40&limit=25"), seen.map { "${it.first} ${it.second}" })
        firstDown = false; seen.clear()
        assertEquals(listOf("a"), c.search("go & ship", 10).map { it.id })
        assertEquals("http://mesh/c3bot/feed/search?q=go+%26+ship&limit=10", seen.single().second)
        c.markRead("-100", 6, 7)
        assertEquals(Triple<String, String, String?>("POST", "http://mesh/c3bot/feed/read", "Bearer tok"), seen.last())
        org.json.JSONObject(bodies.last()!!).let { assertEquals(listOf(7L, "-100", 6), listOf(it.getLong("seq"), it.getString("chat_id"), it.getInt("thread_id"))); assertEquals(3, it.length()) }
        c.markRead(null, null, 3); org.json.JSONObject(bodies.last()!!).let { assertEquals(3L, it.getLong("seq")); assertEquals(1, it.length()) }
        assertTrue(seen.all { it.third == "Bearer tok" })
    }

    @Test fun theHistoryClientSendsNothingWithoutTheBearerAndTheLastBasesRefusalIsFinal() {
        var calls = 0
        val c = FeedHistoryClient(listOf("http://mesh/f"), FeedTransport { _, _, _, _, _, _ -> calls++; FeedReply(302, ByteArray(0), "https://auth/") }) { "" }
        try { c.older(1, 1); fail() } catch (e: FeedException) { assertTrue(e.missingBearer) }
        assertEquals(0, calls)
        val d = FeedHistoryClient(listOf("http://mesh/f"), FeedTransport { _, _, _, _, _, _ -> FeedReply(302, ByteArray(0), "https://auth/") }) { "tok" }
        try { d.search("x", 1); fail() } catch (e: FeedException) { assertTrue(e.signIn); assertEquals("https://auth/", e.location) }
    }
}
