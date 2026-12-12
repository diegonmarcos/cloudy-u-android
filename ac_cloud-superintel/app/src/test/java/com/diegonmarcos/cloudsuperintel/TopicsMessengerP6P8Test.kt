package com.diegonmarcos.cloudsuperintel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2103 P6 (edit, delete, forward), P7 (start a direct chat) and P8 (the server's search) against Cloud Chat's existing routes. */
class TopicsMessengerP6P8Test {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())

    private class Chat : ChatBackend {
        val posts = mutableMapOf("town" to listOf(ChatPost("t1", "town", "me", "lunch at noon", 50), ChatPost("t2", "town", "ann", "ok", 60)))
        val edits = mutableListOf<Pair<String, String>>(); val deletes = mutableListOf<String>(); val sent = mutableListOf<Pair<String, String>>()
        var refuse = false
        var dms = mutableListOf<ChatChannel>()
        override fun connect() = ChatBackend.Link.Up("me", "diego")
        override fun publicChannels() = emptyList<ChatChannel>()
        override fun myChannels() = listOf(ChatChannel("town", "town-square", "", 2, Sources.CHAT, "channel", "Town Square")) + dms
        override fun directChannel(username: String): ChatChannel? = if (username != "ann") null else ChatChannel("dm-ann", "me__ann", "", 0, Sources.CHAT, "dm", "ann").also { if (dms.none { d -> d.id == it.id }) dms += it }
        override fun readCounts() = emptyMap<String, Long>()
        override fun join(channelId: String) {}
        override fun posts(channelId: String, limit: Int) = posts[channelId].orEmpty()
        override fun send(channelId: String, text: String, replyTo: String) = ChatPost("s${sent.size}", channelId, "me", text, 100L + sent.size).also { sent += channelId to text }
        override fun usernames(ids: Set<String>) = ids.associateWith { it }
        override fun markRead(channelId: String) {}
        override fun vote(postId: String, actionId: String) {}
        override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit) = AutoCloseable { }
        override fun edit(postId: String, text: String): ChatPost { if (refuse) error("no"); edits += postId to text; return ChatPost(postId, "town", "me", text, 50) }
        override fun delete(postId: String) { if (refuse) error("no"); deletes += postId }
        override fun search(terms: String) = listOf(ChatPost("old9", "town", "ann", "the $terms of last year", 5))
    }

    private val feedApi = FakeFeed()
    private val chat = Chat()
    private val m = TopicsModel(CompositeBackend(FeedBackend(feedApi, decl, MemStore(), { "tok" to "" }, { "g" }, { }), chat, decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
    private fun town() = m.data.messages["town"]!!

    @Test fun editShowsAtOnceGoesToTheServerAndARefusalPutsItBack() {
        runBlocking { m.refresh() }
        var ok: Boolean? = null
        m.edit("t1", "lunch at one") { ok = it }
        assertEquals(true, ok); assertEquals(listOf("t1" to "lunch at one"), chat.edits); assertEquals("lunch at one", town().first().text)
        chat.refuse = true
        m.edit("t1", "never") { ok = it }
        assertEquals(false, ok); assertEquals("lunch at one", town().first().text)
    }

    @Test fun deleteRemovesAtOnceAndARefusalPutsItBack() {
        runBlocking { m.refresh() }
        chat.refuse = true
        var ok: Boolean? = null
        m.delete("t1") { ok = it }
        assertEquals(false, ok); assertEquals(listOf("t1", "t2"), town().map { it.id })
        chat.refuse = false
        m.delete("t1") { ok = it }
        assertEquals(true, ok); assertEquals(listOf("t1"), chat.deletes); assertEquals(listOf("t2"), town().map { it.id })
    }

    @Test fun aFeedMessageCannotBeEditedYetAndSaysSo() {
        feedApi.text("f1", "bot words", null)
        runBlocking { m.refresh() }
        var ok: Boolean? = null
        m.edit("f1", "x") { ok = it }
        assertEquals(false, ok); assertEquals("bot words", m.data.messages[FeedBackend.DM_ID]!!.single().text)
    }

    @Test fun forwardSendsTheTextWithItsAuthorToTheOtherChat() {
        feedApi.text("f1", "deploy done", "done")
        runBlocking { m.refresh() }
        m.forward("f1", "town")
        assertEquals("town" to TopicsMessenger.forwarded(decl.dmLabel, "deploy done"), chat.sent.last())
        assertTrue(TopicsMessenger.targets(m.data).any { it.second == "town" } && TopicsMessenger.targets(m.data).any { it.second == FeedBackend.DM_ID })
    }

    @Test fun aDirectChatIsStartedByUsernameAndAnUnknownOneSaysSo() {
        runBlocking { m.refresh() }
        var got: String? = "x"
        m.startDm("@ann") { got = it }
        assertEquals("dm-ann", got); assertTrue(m.data.others.any { it.channelId == "dm-ann" })
        m.startDm("nobody") { got = it }
        assertEquals(null, got)
    }

    @Test fun theServerSearchFindsOlderMessagesAndTheirRowOpensTheirChat() {
        runBlocking { m.refresh() }
        var hits: List<MessageHit> = emptyList()
        m.searchServer("budget") { hits = it }
        val h = hits.single()
        assertEquals("old9", h.message.id); assertEquals(TopicsView.OTHER_PREFIX + "town", h.rowKey); assertEquals("Town Square", h.chat)
        m.searchServer("b") { hits = it }
        assertTrue("one character is not a search", hits.isEmpty())
    }
}
