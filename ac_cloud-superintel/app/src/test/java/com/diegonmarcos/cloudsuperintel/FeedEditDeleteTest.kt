package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.chat.FeedReactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * #2103 P6 the app wired to the relay's feed edit (earlier texts kept), delete (a tombstone) and multi-reactor reactions. The HTTP calls
 * are libs:chat C3BotFeedClient's (C3BotFeedTest: /feed/edit and /feed/delete with the bearer). PLANTED DEFECTS: editing or deleting a
 * c3-bot message from the app, a tombstone still shown in a thread, a refused edit kept on the phone, my reaction wiping a session's
 * reaction on the same emoji, a tombstone lost from the durable copy.
 */
class FeedEditDeleteTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val api = FakeFeed()
    private val store = MemStore()
    private fun backend() = FeedBackend(api, decl, store, { "tok" to "" }, { "g1" }, { })
    private fun own(id: String, text: String) = api.add(FeedItem(0, id, 100L + api.head, 1, "owner", "dm", "-100", null, null, null, FeedItem.ME, text))

    @Test fun iEditMyOwnFeedMessageAndTheThreadShowsItEdited() {
        own("own1", "draft")
        val b = backend(); b.connect()
        val p = b.edit("own1", "final")
        assertEquals("final", p.message); assertTrue(p.edited)
        assertEquals(listOf("own1" to "final"), api.edits.toList())
        assertEquals("final", b.posts(FeedBackend.DM_ID, 10).single().message)
        // the relay's own copy (new seq, versions) arrives on the next read and stays edited
        b.pull(0)
        val again = b.posts(FeedBackend.DM_ID, 10).single(); assertTrue(again.edited); assertEquals("final", again.message)
        val kept = store.items().single { it.id == "own1" }
        assertEquals(listOf("draft"), kept.versions.map { it.text })
    }

    @Test fun aC3BotMessageIsNeverEditedOrDeletedFromTheApp() {
        api.text("bot1", "from the bot")
        val b = backend(); b.connect()
        try { b.edit("bot1", "hijack"); fail("edited a bot message") } catch (e: IllegalStateException) { }
        try { b.delete("bot1"); fail("deleted a bot message") } catch (e: IllegalStateException) { }
        assertTrue("no call reached the relay", api.edits.isEmpty() && api.deletes.isEmpty())
        assertEquals("from the bot", b.posts(FeedBackend.DM_ID, 10).single().message)
    }

    @Test fun aDeletedMessageIsATombstoneThatNoThreadShows() {
        own("own2", "oops"); api.text("bot2", "stays")
        val b = backend(); b.connect()
        b.delete("own2")
        assertEquals(listOf("own2"), api.deletes.toList())
        val data = TopicsAssembler.build(decl, emptyList(), null, mapOf(FeedBackend.DM_ID to b.posts(FeedBackend.DM_ID, 10)), emptyMap(), "me", emptyMap())
        assertEquals(listOf("stays"), data.messages[FeedBackend.DM_ID].orEmpty().map { it.text })
        // the tombstone is kept (the phone's copy and the relay's), never dropped
        val t = store.items().single { it.id == "own2" }; assertTrue(t.deleted); assertEquals(listOf("oops"), t.versions.map { it.text })
        // another device's delete arrives as a changed item and hides it there too
        own("own3", "elsewhere"); val b2 = FeedBackend(api, decl, MemStore(), { "tok" to "" }, { "g1" }, { }); b2.connect()
        api.delete("own3"); b2.pull(0)
        assertTrue(b2.posts(FeedBackend.DM_ID, 10).first { it.id == "own3" }.system)
    }

    @Test fun aRefusedEditOrDeleteChangesNothingOnThePhone() {
        own("own4", "kept")
        val b = backend(); b.connect()
        api.refuse = true
        runCatching { b.edit("own4", "lost") }.let { assertTrue(it.isFailure) }
        runCatching { b.delete("own4") }.let { assertTrue(it.isFailure) }
        val p = b.posts(FeedBackend.DM_ID, 10).single(); assertEquals("kept", p.message); assertFalse(p.edited); assertFalse(p.system)
    }

    @Test fun reactionsCountEveryReactorAndMineChangesOnlyMine() {
        api.add(FeedItem(0, "r1", 100, 1, "text", "dm", "-100", null, null, null, "c3-bot", "react", reactions = listOf("eyes"),
            reactors = listOf(FeedReactor("eyes", listOf("c3:abc123", "c3-bot")))))
        val b = backend(); b.connect()
        val r0 = b.posts(FeedBackend.DM_ID, 10).single().reactions.single()
        assertEquals(listOf("eyes", 2, false), listOf(r0.emoji, r0.count, r0.mine))
        b.react("r1", "eyes", true)
        val r1 = b.posts(FeedBackend.DM_ID, 10).single().reactions.single()
        assertEquals(listOf(3, true), listOf(r1.count, r1.mine))
        b.react("r1", "eyes", false)
        val r2 = b.posts(FeedBackend.DM_ID, 10).single().reactions.single()
        assertEquals("the sessions' reactions stay", listOf(2, false), listOf(r2.count, r2.mine))
        // an older relay's names-only item reads as mine
        api.add(FeedItem(0, "r2", 101, 1, "text", "dm", "-100", null, null, null, "c3-bot", "old", reactions = listOf("tada")))
        b.pull(0)
        val old = b.posts(FeedBackend.DM_ID, 10).first { it.id == "r2" }.reactions.single()
        assertEquals(listOf("tada", 1, true), listOf(old.emoji, old.count, old.mine))
    }
}
