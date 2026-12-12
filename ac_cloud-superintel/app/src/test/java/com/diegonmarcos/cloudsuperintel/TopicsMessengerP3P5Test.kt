package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2103 P3 (outbox, load older, durable copy) and P5 (one size limit, expired files, media kinds), at the model and data level. */
class TopicsMessengerP3P5Test {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val api = FakeFeed()
    private val store = MemStore()
    private fun feed() = FeedBackend(api, decl, store, { "tok" to "" }, { "g" }, { })
    private val down = object : ChatBackend {
        override fun connect() = ChatBackend.Link.Down("The chat server did not answer")
        override fun publicChannels() = emptyList<ChatChannel>()
        override fun directChannel(username: String): ChatChannel? = null
        override fun readCounts() = emptyMap<String, Long>()
        override fun join(channelId: String) {}
        override fun posts(channelId: String, limit: Int) = emptyList<ChatPost>()
        override fun send(channelId: String, text: String, replyTo: String) = error("down")
        override fun usernames(ids: Set<String>) = emptyMap<String, String>()
        override fun markRead(channelId: String) {}
        override fun vote(postId: String, actionId: String) {}
        override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit) = AutoCloseable { }
    }
    private fun model(cache: TopicsCache? = null, perChannel: Int = 60) =
        TopicsModel(CompositeBackend(feed(), down, decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, perChannel = perChannel, outboxStore = cache, retryDelayMs = { 600_000L })

    // ── P3 outbox ──

    @Test fun aMessageThatFailsStaysInItsChatAsNotSentAndIsSavedThenSentWhenTheFeedIsBack() {
        api.text("m1", "hi", null)
        val box = MemCache()
        val m = model(box); runBlocking { m.refresh() }
        api.refuse = true
        m.send(FeedBackend.DM_ID, "are you there?")
        val shown = m.data.messages[FeedBackend.DM_ID]!!.last()
        assertEquals("are you there?", shown.text); assertTrue(shown.mine); assertEquals(TopicsOutbox.FAILED, shown.pending)
        assertTrue("the outbox is saved", box.json!!.contains("are you there?"))
        api.refuse = false
        m.flushOutbox()
        assertTrue(m.outboxNow().isEmpty())
        assertEquals(Triple("are you there?", null, null), api.sent.last())
        assertTrue(m.data.messages[FeedBackend.DM_ID]!!.none { it.pending.isNotEmpty() })
        assertFalse(box.json!!.contains("are you there?"))
    }

    @Test fun aRestartKeepsTheUnsentMessageAndARefreshSendsIt() {
        api.text("m1", "hi", null)
        val box = MemCache(TopicsOutbox.encode(listOf(TopicsOutbox.Item("out-1", FeedBackend.DM_ID, "kept across a restart", "", 5, 1, TopicsOutbox.SENDING))))
        val m = model(box)
        m.start()
        assertEquals(Triple("kept across a restart", null, null), api.sent.single())
        assertTrue(m.outboxNow().isEmpty())
        m.stop()
    }

    @Test fun aDiscardedMessageIsGone() {
        api.text("m1", "hi", null)
        val m = model(MemCache()); runBlocking { m.refresh() }
        api.refuse = true; m.send(FeedBackend.DM_ID, "never mind")
        val id = m.outboxNow().single().id
        m.discard(id)
        assertTrue(m.outboxNow().isEmpty()); assertTrue(m.data.messages[FeedBackend.DM_ID]!!.none { it.id == id })
    }

    @Test fun theOutboxCodecRejectsGarbage() {
        val items = listOf(TopicsOutbox.Item("out-1", "c", "t", "r", 1, 2, TopicsOutbox.FAILED))
        assertEquals(items, TopicsOutbox.decode(TopicsOutbox.encode(items)))
        assertTrue(TopicsOutbox.decode("{x").isEmpty()); assertTrue(TopicsOutbox.decode(null).isEmpty())
    }

    // ── P3 load older ──

    @Test fun loadOlderShowsTheNextPageAndTheRowGoesWhenThereIsNoMore() {
        repeat(25) { api.text("r$it", "run $it", "running", atMs = 1000L + it) }
        val m = model(perChannel = 10); runBlocking { m.refresh() }
        val running = FeedBackend.FEED_PREFIX + decl.channelName(decl.groups[0].g, "running")
        assertEquals(10, m.data.messages[running]!!.size); assertTrue(running in m.data.older)
        assertEquals("the newest are shown first", "run 24", m.data.messages[running]!!.last().text)
        m.loadOlder(listOf(running))
        assertEquals(25, m.data.messages[running]!!.size); assertFalse(running in m.data.older)
        assertEquals("run 0", m.data.messages[running]!!.first().text)
    }

    // ── P5 ──

    @Test fun oneSizeLimitPerDestinationTheFeedsIsTheRelays() {
        assertEquals("the relay's MAX_FILE (feed.js) and c3-public-api's MAX_FILE_BYTES", 5 * 1024 * 1024, decl.feedMaxFileBytes)
        assertEquals(decl.feedMaxFileBytes, TopicsFiles.maxFor(FeedBackend.DM_ID, decl))
        assertEquals(decl.feedMaxFileBytes, TopicsFiles.maxFor(FeedBackend.FEED_PREFIX + "c3-bot--running", decl))
        assertEquals(TopicsFiles.MAX_SEND, TopicsFiles.maxFor("town", decl))
    }

    @Test fun anExpiredFileStaysOnItsMessageMarkedAndA404MarksIt() {
        api.add(fileItem("f1", null).let { it.copy(file = it.file!!.copy(expired = true)) })
        api.add(fileItem("f2", null, "later.md"))
        val m = model(); runBlocking { m.refresh() }
        val files = m.data.messages[FeedBackend.DM_ID]!!.flatMap { it.files }
        assertEquals(listOf(true, false), files.map { it.expired })
        var got: ByteArray? = byteArrayOf(1)
        m.download(files[1]) { got = it }   // FakeFeed has no bytes for f2: 404
        assertEquals(null, got)
        assertTrue(m.data.messages[FeedBackend.DM_ID]!!.flatMap { it.files }.all { it.expired })
        assertTrue("the durable copy keeps the mark", store.items().first { it.id == "f2" }.file!!.expired)
    }

    @Test fun mediaKindsAndTheDecodeSize() {
        assertEquals(TopicsMedia.IMAGE, TopicsMedia.kind("image/png", "a")); assertEquals(TopicsMedia.IMAGE, TopicsMedia.kind("", "a.JPG"))
        assertEquals(TopicsMedia.VIDEO, TopicsMedia.kind("video/mp4", "a")); assertEquals(TopicsMedia.AUDIO, TopicsMedia.kind("", "voice.opus"))
        assertEquals(TopicsMedia.OTHER, TopicsMedia.kind("application/pdf", "a.pdf"))
        assertEquals(1, TopicsMedia.sampleSize(800, 600, 2048)); assertEquals(2, TopicsMedia.sampleSize(4000, 3000, 2048)); assertEquals(4, TopicsMedia.sampleSize(8000, 100, 2048))
    }
}
