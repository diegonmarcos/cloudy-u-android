package com.diegonmarcos.cloudsuperintel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2092 P4/P5/P6/P7: the two sources of Topics. The C3 Bot works with NO Mattermost credential (planted defect: Cloud Chat unsigned must not
 * stop it, and its login note stays off the C3 Bot entries); Cloud Chat stays a separate source with its own conversations; the messenger
 * features (reply, reactions, attachments, search, offline copy, notification) work on both.
 */
class TopicsSourcesTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val mmNote = "Mattermost login is not set: enter it in Cloud Account > App credentials"

    /** A Cloud Chat server: either unsigned (Down with the login note) or up with the mirror channels and a few plain conversations. */
    private class Chat(var link: ChatBackend.Link, val decl: TopicsDecl) : ChatBackend {
        val sent = mutableListOf<Triple<String, String, String>>(); val reacts = mutableListOf<Triple<String, String, Boolean>>(); val attached = mutableListOf<String>()
        var onEvent: (ChatLive) -> Unit = {}
        val mirror = decl.groups[0].topics.map { t -> ChatChannel("mm-${t.t}", decl.channelName(t.g, t.t), """${decl.prefix}{"v":1,"g":"${t.g}","gn":"${t.gn}","t":"${t.t}","l":"${t.l}","o":${t.o},"i":"","pin":false,"gen":false,"ca":false}""", 5) }
        val plain = listOf(ChatChannel("town", "town-square", "", 9, Sources.CHAT, "channel", "Town Square"), ChatChannel("dm-ann", "me__ann", "", 3, Sources.CHAT, "dm", "ann"))
        val posts = mutableMapOf<String, List<ChatPost>>(
            "town" to listOf(ChatPost("t1", "town", "ann", "lunch at noon?", 50, reactions = listOf(ChatReaction("thumbsup", 2, false)))),
            "dm-ann" to listOf(ChatPost("a1", "dm-ann", "ann", "see the attached", 60, files = listOf(ChatFile("fa", "plan.pdf", 2048, "application/pdf")))),
        )
        override fun connect() = link
        override fun publicChannels() = mirror + plain.filter { it.kind == "channel" }
        override fun myChannels() = mirror + plain
        override fun directChannel(username: String): ChatChannel? = null
        override fun readCounts() = emptyMap<String, Long>()
        override fun join(channelId: String) {}
        override fun posts(channelId: String, limit: Int) = posts[channelId].orEmpty()
        override fun send(channelId: String, text: String, replyTo: String) = ChatPost("s${sent.size}", channelId, "me", text, 200L + sent.size, replyTo = replyTo).also { sent += Triple(channelId, text, replyTo) }
        override fun usernames(ids: Set<String>) = ids.associateWith { it }
        override fun markRead(channelId: String) {}
        override fun vote(postId: String, actionId: String) {}
        override fun react(postId: String, emoji: String, on: Boolean) { reacts += Triple(postId, emoji, on) }
        override fun attach(channelId: String, name: String, bytes: ByteArray, caption: String, replyTo: String): ChatPost { attached += name; return ChatPost("f${attached.size}", channelId, "me", caption, 300, files = listOf(ChatFile("nf", name, bytes.size.toLong(), ""))) }
        override fun download(file: ChatFile) = "bytes-of-${file.name}".toByteArray()
        override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable { this.onEvent = onEvent; return AutoCloseable { } }
    }

    private val feedApi = FakeFeed()
    private fun feed(token: String = "tok") = FeedBackend(feedApi, decl, MemStore(), { token to FeedBackend.NOT_DELIVERED }, { "g" }, { })
    private fun model(feed: FeedBackend, chat: Chat, cache: TopicsCache? = null, notify: (String, String, String, String) -> Unit = { _, _, _, _ -> }) =
        TopicsModel(CompositeBackend(feed, chat, decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, cache = cache, notify = notify)

    // ── P4 / P6: the C3 Bot with no Mattermost ──

    @Test fun theC3BotWorksWithNoMattermostCredential() {
        feedApi.text("m1", "[c3:abc123] backlog", "summary"); feedApi.text("m2", "hello owner", null)
        val m = model(feed(), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        val d = m.data
        assertFalse("no 'Waiting for the server': the feed fed the group", d.groups.single().waiting)
        assertEquals(listOf("[c3:abc123] backlog"), d.messages.values.flatten().filter { it.text.contains("backlog") }.map { it.text })
        assertEquals(decl.dmLabel, d.dm?.label); assertEquals(1, d.messages[d.dm!!.channelId]!!.size)
        assertEquals("", d.note)
    }

    @Test fun theMattermostLoginNoteShowsOnTheChatSourceAndNeverOnTheC3Bot() {
        val m = model(feed(), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        assertEquals(mmNote, m.data.sourceNotes[Sources.CHAT]); assertNull(m.data.sourceNotes[Sources.FEED]); assertEquals("", m.data.note)
        val rows = TopicsView.rows(m.data)
        assertTrue("the C3 Bot rows are the feed's", rows.filter { it.kind == "dm" || it.kind == "group" }.all { it.source == Sources.FEED })
    }

    @Test fun withoutTheBearerTheC3BotEntriesSayTheBearerIsMissingNotMattermost() {
        // the mesh leg refused (an old gate) and the public leg has no bearer: the feed is down with the delivery state, still no Mattermost word
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(401, "No fleet bearer", missingBearer = true)
        val m = model(feed(token = ""), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        assertFalse("#2200 the declared channels list, the group is not waiting", m.data.groups.single().waiting)
        assertTrue(m.data.sourceNotes[Sources.FEED]!!.contains("bearer")); assertFalse(m.data.sourceNotes[Sources.FEED]!!.contains("Mattermost", true))
        assertEquals(mmNote, m.data.sourceNotes[Sources.CHAT])
    }

    /** #2200 root cause of "Waiting for the server": no Cloud Account credential used to make the feed Down, so no channel was listed at all. */
    @Test fun noBearerStillReadsTheFeedOverTheTokenFreeMesh() {
        feedApi.text("m1", "[c3:abc123] backlog", "summary")
        val m = model(feed(token = ""), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        assertFalse(m.data.groups.single().waiting)
        assertTrue(m.data.messages.values.flatten().any { it.text.contains("backlog") })
        assertNull(m.data.sourceNotes[Sources.FEED]); assertTrue("the feed was asked", feedApi.reads.isNotEmpty())
    }

    /** #2200 planted defect: with the feed down and empty (and Cloud Chat down) the declared topics and the direct chat are listed, never "waiting". */
    @Test fun channelsAppearWhileEverySourceIsDown() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val m = model(feed(), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        val g = m.data.groups.single()
        assertFalse(g.waiting); assertEquals(decl.groups[0].topics.size, g.topics.count { it.channelId?.startsWith(FeedBackend.FEED_PREFIX) == true })
        assertNotNull(m.data.dm?.channelId)
        assertEquals("The ${decl.botName} feed did not answer", m.data.sourceNotes[Sources.FEED])
    }

    /** #2200 an empty feed (head 0) with the server up lists the declared channels too. */
    @Test fun anEmptyFeedStillListsTheDeclaredChannels() {
        val m = model(feed(), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        assertFalse(m.data.groups.single().waiting); assertEquals(0, m.data.messages.values.flatten().size)
    }

    // ── P5: Cloud Chat stays a separate source ──

    @Test fun cloudChatStaysItsOwnSourceWithItsConversationsBesideTheFeed() {
        feedApi.text("m1", "bot says", "running")
        val chat = Chat(ChatBackend.Link.Up("me", "diego"), decl)
        val m = model(feed(), chat); runBlocking { m.refresh() }
        val d = m.data
        assertEquals(setOf("Town Square", "ann"), d.others.map { it.title }.toSet()); assertTrue(d.sourceNotes.isEmpty())
        val g = d.groups.single()
        assertTrue("the mirror channels are not listed twice while the feed is up: the group is the feed's", g.topics.all { it.channelId!!.startsWith(FeedBackend.FEED_PREFIX) })
        val rows = TopicsView.rows(d).associateBy { it.name }
        assertEquals(Sources.CHAT, rows["Town Square"]!!.source); assertEquals("dm", rows["ann"]!!.kind)
        assertEquals(listOf("ann"), TopicsView.inFolder(TopicsView.rows(d), TopicsView.FOLDER_DM).filter { it.source == Sources.CHAT }.map { it.name })
    }

    @Test fun whenTheFeedIsDownTheCloudChatMirrorBindsTheGroupAsBefore() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val m = model(feed(), Chat(ChatBackend.Link.Up("me", "diego"), decl)); runBlocking { m.refresh() }
        assertFalse(m.data.groups.single().waiting); assertTrue(m.data.groups.single().topics.all { it.channelId!!.startsWith("mm-") })
        assertEquals("The ${decl.botName} feed did not answer", m.data.sourceNotes[Sources.FEED]); assertNull(m.data.sourceNotes[Sources.CHAT])
    }

    // ── P7: the messenger ──

    @Test fun sendingAReplyGoesToTheRightSourceWithItsTarget() {
        feedApi.text("m1", "q", "questions")
        val chat = Chat(ChatBackend.Link.Up("me", "diego"), decl)
        val m = model(feed(), chat); runBlocking { m.refresh() }; m.start()
        val q = m.data.groups.single().topics.first { it.marker.t == "questions" }.channelId!!
        m.send(q, "my answer", "m1")
        assertEquals(Triple("my answer", "questions", "m1"), feedApi.sent.last()); assertTrue(chat.sent.isEmpty())
        m.send("town", "noon works", "t1")
        assertEquals(Triple("town", "noon works", "t1"), chat.sent.last())
        assertEquals("t1", m.data.messages["town"]!!.last().replyTo)
        assertEquals("lunch at noon?", TopicsView.repliedTo(m.data, m.data.messages["town"]!!.last())!!.text)
    }

    @Test fun reactionsToggleAtOnceAndGoToTheSourceOfThePost() {
        feedApi.text("m1", "nice", "done")
        val chat = Chat(ChatBackend.Link.Up("me", "diego"), decl)
        val m = model(feed(), chat); runBlocking { m.refresh() }; m.start()
        m.react("t1", "thumbsup")
        assertEquals(Triple("t1", "thumbsup", true), chat.reacts.last())
        assertEquals(ChatReaction("thumbsup", 3, true), m.data.messages["town"]!!.single().reactions.single())
        m.react("t1", "thumbsup")
        assertEquals(ChatReaction("thumbsup", 2, false), m.data.messages["town"]!!.single().reactions.single())
        m.react("m1", "tada")
        assertEquals(Triple("m1", "tada", true), feedApi.reacts.last())
        assertEquals(listOf(ChatReaction("tada", 1, true)), m.data.messages.values.flatten().first { it.id == "m1" }.reactions)
    }

    @Test fun aRefusedReactionIsPutBack() {
        feedApi.text("m1", "nice", "done"); feedApi.refuse = true
        val m = model(feed(), Chat(ChatBackend.Link.Down(mmNote), decl)); runBlocking { m.refresh() }
        m.react("m1", "tada")
        assertTrue(m.data.messages.values.flatten().first { it.id == "m1" }.reactions.isEmpty())
    }

    @Test fun attachmentsAreSentToCloudChatAndToTheFeedAndAFailureIsReported() {
        val chat = Chat(ChatBackend.Link.Up("me", "diego"), decl)
        val m = model(feed(), chat); runBlocking { m.refresh() }; m.start()
        var ok: Boolean? = null
        m.attach("town", "notes.txt", ByteArray(4), "see") { ok = it }
        assertEquals(true, ok); assertEquals(listOf("notes.txt"), chat.attached); assertEquals("notes.txt", m.data.messages["town"]!!.last().files.single().name)
        ok = null; m.attach(FeedBackend.DM_ID, "x.txt", ByteArray(1), "cap") { ok = it }
        assertEquals(true, ok); assertEquals(listOf<Any?>("x.txt", "text/plain", 1, "cap", null, null), feedApi.sentFiles.last())
        assertEquals("x.txt", m.data.messages[FeedBackend.DM_ID]!!.last().files.single().name)
        ok = null; m.attach(FeedBackend.FEED_PREFIX + "no-such-topic", "y.bin", ByteArray(1)) { ok = it }
        assertEquals("a topic the feed does not have refuses", false, ok)
        feedApi.refuse = true; ok = null; m.attach(FeedBackend.DM_ID, "z.txt", ByteArray(1)) { ok = it }
        assertEquals("a relay that refuses is reported, nothing shown", false, ok); feedApi.refuse = false
        var got: ByteArray? = null
        m.download(ChatFile("fa", "plan.pdf", 2048, "application/pdf")) { got = it }
        assertEquals("bytes-of-plan.pdf", String(got!!))
    }

    @Test fun messageSearchFindsTextAndFileNamesAcrossBothSources() {
        feedApi.text("m1", "deploy of the relay finished", "done"); feedApi.add(fileItem("f1", "questions", "relay-plan.md"))
        val m = model(feed(), Chat(ChatBackend.Link.Up("me", "diego"), decl)); runBlocking { m.refresh() }
        val hits = TopicsView.searchMessages(m.data, "relay")
        assertEquals(setOf("m1", "f1"), hits.map { it.message.id }.toSet())
        assertEquals(setOf(decl.groups[0].gn), hits.map { it.chat }.toSet())
        assertEquals(listOf("town"), TopicsView.searchMessages(m.data, "LUNCH").map { it.message.channelId })
        assertEquals("ann", TopicsView.searchMessages(m.data, "attached").single().chat)
        assertTrue("one character is not a search", TopicsView.searchMessages(m.data, "l").isEmpty())
        assertTrue(TopicsView.searchMessages(m.data, "no such words").isEmpty())
    }

    @Test fun theOfflineCopyOpensTheChatsWithNoNetworkAndTheRefreshReplacesIt() {
        feedApi.text("m1", "kept offline", "summary")
        val cache = MemCache()
        val online = model(feed(), Chat(ChatBackend.Link.Up("me", "diego"), decl), cache); runBlocking { online.refresh() }; online.stop()
        assertTrue(cache.json!!.contains("kept offline"))
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val off = model(feed(), Chat(ChatBackend.Link.Down("The chat server did not answer"), decl), cache)
        off.start()
        assertTrue(off.data.offline); assertTrue(off.data.messages.values.flatten().any { it.text == "kept offline" })
        assertFalse(off.data.groups.single().waiting)
        feedApi.down = null
        runBlocking { off.refresh() }
        assertFalse(off.data.offline)
    }

    @Test fun aNewMessageOffScreenIsNotifiedOnceAndNeverMyOwnOrTheOpenChat() {
        val seen = mutableListOf<List<String>>()
        val chat = Chat(ChatBackend.Link.Up("me", "diego"), decl)
        val m = model(feed(), chat, notify = { title, sender, text, c -> seen += listOf(title, sender, text, c) }); runBlocking { m.refresh() }; m.start()
        chat.onEvent(ChatLive.Posted(ChatPost("n1", "town", "ann", "ping", 400)))
        chat.onEvent(ChatLive.Posted(ChatPost("n1", "town", "ann", "ping", 400)))
        assertEquals(listOf(listOf("Town Square", "ann", "ping", "town")), seen)
        chat.onEvent(ChatLive.Posted(ChatPost("n2", "town", "me", "mine", 401)))
        m.opened(listOf("dm-ann")); chat.onEvent(ChatLive.Posted(ChatPost("n3", "dm-ann", "ann", "open now", 402)))
        assertEquals(1, seen.size)
    }

    @Test fun theSnapshotSurvivesPollsFilesRepliesAndRejectsGarbage() {
        val poll = PollFixture.poll()
        val snap = TopicsSnapshot("me", "diego", listOf(ChatChannel("c", "n", "p", 3, Sources.FEED, "feed", "T")), ChatChannel("d", "dm", "", 1), listOf(ChatChannel("o", "o", "", 2, Sources.CHAT, "dm", "ann")),
            mapOf("c" to listOf(ChatPost("p1", "c", "u", "hi", 5, poll = poll, replyTo = "p0", reactions = listOf(ChatReaction("tada", 2, true)), files = listOf(ChatFile("f", "a.txt", 3, "text/plain"))))),
            mapOf("u" to "Ann"), mapOf("c" to 2L), mapOf("c" to 3L), 99L)
        assertEquals(snap, TopicsSnapshots.decode(TopicsSnapshots.encode(snap)))
        assertNull(TopicsSnapshots.decode("{not json")); assertNull(TopicsSnapshots.decode(null)); assertNull(TopicsSnapshots.decode("""{"v":9,"me":"x","channels":[]}"""))
    }

    // ── #2103 P1c: a source that is down at start recovers while the screen stays open ──

    private fun waitFor(what: String, ms: Long = 5_000, ok: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        while (!ok()) { if (System.currentTimeMillis() - t0 > ms) throw AssertionError("timed out: $what"); Thread.sleep(10) }
    }

    /** Planted defect (RC3): start() connected once, so a feed that was down at launch stayed down until the screen was reopened. */
    @Test fun aFeedDownAtStartThenUpDeliversWithoutReopeningAndItsLivePollStarts() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val m = TopicsModel(CompositeBackend(feed(), Chat(ChatBackend.Link.Up("me", "diego"), decl), decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, retryDelayMs = { 30L })
        m.start()
        assertEquals("The ${decl.botName} feed did not answer", m.data.sourceNotes[Sources.FEED])
        feedApi.text("m1", "arrived later", "running"); feedApi.down = null
        waitFor("the retry brings the feed in") { m.data.messages.values.flatten().any { it.text == "arrived later" } }
        waitFor("the feed note goes") { m.data.sourceNotes[Sources.FEED] == null }
        feedApi.text("m2", "live now", "running")
        waitFor("the feed's long-poll was started by the recovery, not by a reopen") { m.data.messages.values.flatten().any { it.text == "live now" } }
        m.stop()
    }

    @Test fun withOnlyTheFeedAsASourceItRecoversToo() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(503, "x", """{"error":"not_configured"}""")
        val m = TopicsModel(CompositeBackend(feed(), Chat(ChatBackend.Link.Down(mmNote), decl), decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, retryDelayMs = { 30L })
        m.start()
        // #2200 the declared channels list even while the feed answers a server fault: the group is not "waiting", the note names the fault
        assertFalse(m.data.groups.single().waiting); assertTrue(m.data.note.contains("no relay token configured"))
        feedApi.text("m1", "hello", null); feedApi.down = null
        waitFor("the feed comes up") { !m.data.groups.single().waiting && m.data.messages.values.flatten().any { it.text == "hello" } }
        assertEquals(mmNote, m.data.sourceNotes[Sources.CHAT])
        m.stop()
    }

    @Test fun aNetworkChangeRetriesAtOnceInsteadOfWaitingForTheBackoff() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val m = TopicsModel(CompositeBackend(feed(), Chat(ChatBackend.Link.Up("me", "diego"), decl), decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, retryDelayMs = { 600_000L })
        m.start()
        feedApi.text("m1", "after the network change", "running"); feedApi.down = null
        m.networkChanged()
        waitFor("the network change retried", 3_000) { m.data.messages.values.flatten().any { it.text == "after the network change" } }
        m.stop()
    }

    @Test fun afterStopNothingRetries() {
        feedApi.down = com.diegonmarcos.superapp.chat.FeedException(0, "x")
        val m = TopicsModel(CompositeBackend(feed(), Chat(ChatBackend.Link.Down(mmNote), decl), decl), decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, retryDelayMs = { 20L })
        m.start(); m.stop()
        val n = feedApi.reads.size
        Thread.sleep(200)
        assertEquals(n, feedApi.reads.size)
    }
}
