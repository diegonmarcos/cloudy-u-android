package com.diegonmarcos.cloudsuperintel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import com.diegonmarcos.superapp.chat.MattermostPolls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2083 The live source against a fake chat server: derivation from markers, the fallback, live posts, unread, sending. */
class TopicsModelTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())

    private class Fake(var channels: List<ChatChannel>, var link: ChatBackend.Link = ChatBackend.Link.Up("me")) : ChatBackend {
        val votes = mutableListOf<Pair<String, String>>(); var refuseVotes = false
        val sent = mutableListOf<Pair<String, String>>(); val viewed = mutableListOf<String>(); val joined = mutableListOf<String>()
        var onEvent: (ChatLive) -> Unit = {}
        val dm = ChatChannel("dm-1", "me__bot", "", 1L)
        val posts = mutableMapOf<String, List<ChatPost>>()
        var reads = mapOf<String, Long>("dm-1" to 1L)
        var crash = false
        override fun connect() = link
        override fun publicChannels(): List<ChatChannel> = if (crash) error("down") else channels
        override fun directChannel(username: String) = dm
        override fun readCounts() = reads
        override fun join(channelId: String) { joined += channelId }
        override fun posts(channelId: String, limit: Int) = posts[channelId].orEmpty()
        override fun send(channelId: String, text: String, replyTo: String) = ChatPost("sent-${sent.size}", channelId, "me", text, 100L + sent.size).also { sent += channelId to text }
        override fun usernames(ids: Set<String>) = ids.associateWith { if (it == "bot") "Cloud_bot" else it }
        override fun markRead(channelId: String) { viewed += channelId }
        override fun vote(postId: String, actionId: String) { if (refuseVotes) error("refused"); votes += postId to actionId }
        override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable { this.onEvent = onEvent; return AutoCloseable { } }
    }

    private fun channels() = decl.groups[0].topics.map { t ->
        ChatChannel("id-${t.t}", decl.channelName(t.g, t.t), """cloud-chat-group:{"v":1,"g":"${t.g}","gn":"${t.gn}","t":"${t.t}","l":"${t.l}","o":${t.o},"i":"${t.i}","pin":${t.pin},"gen":false,"ca":false}""", 3)
    }

    private fun model(f: Fake) = TopicsModel(f, decl, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)

    @Test fun beforeAnythingTheDeclaredGroupShowsWaiting() {
        val m = model(Fake(emptyList()))
        val g = m.data.groups.single()
        assertTrue(g.waiting); assertEquals(6, g.topics.size); assertEquals(decl.dmLabel, m.data.dm?.label)
    }

    @Test fun anUnreachableOrUnsignedServerKeepsTheDefaultWithANote() {
        val f = Fake(emptyList(), ChatBackend.Link.Down("Enter the login in Cloud Account"))
        val m = model(f); runBlocking { m.refresh() }
        assertEquals("Enter the login in Cloud Account", m.data.note); assertTrue(m.data.groups.single().waiting)
        f.link = ChatBackend.Link.Up("me"); f.crash = true
        runBlocking { m.refresh() }
        assertTrue(m.data.note.isNotEmpty()); assertTrue(m.data.groups.single().waiting)
    }

    @Test fun aServerWithoutTheChannelsYetStillShowsTheDeclaredGroup() {
        val m = model(Fake(listOf(ChatChannel("x", "town-square", "Town square", 9)))); runBlocking { m.refresh() }
        assertEquals("", m.data.note); assertTrue(m.data.groups.single().waiting)
    }

    @Test fun theChannelsBecomeTheGroupWithThreadsSendersAndUnread() {
        val f = Fake(channels())
        f.posts["id-summary"] = listOf(ChatPost("p1", "id-summary", "bot", "Backlog", 10), ChatPost("p0", "id-summary", "bot", "joined", 5, system = true))
        f.posts["dm-1"] = listOf(ChatPost("d1", "dm-1", "bot", "hello", 7))
        f.reads = mapOf("id-summary" to 1L, "dm-1" to 1L)
        val m = model(f); runBlocking { m.refresh() }
        val d = m.data
        assertFalse(d.groups.single().waiting)
        assertEquals(listOf("Backlog"), d.messages["id-summary"]!!.map { it.text }); assertEquals("Cloud_bot", d.messages["id-summary"]!![0].sender)
        assertEquals(LastPost("Cloud_bot", "Backlog", 10), d.last["id-summary"])
        assertEquals(2, d.unread["id-summary"]); assertEquals(3, d.totals["id-summary"])
        assertEquals("dm-1", d.dm?.channelId)
        assertEquals(setOf("id-questions", "id-approvals", "id-running", "id-waiting", "id-done"), f.joined.toSet())   // the public mirror channels it was not a member of
    }

    @Test fun aLivePostAppendsRaisesUnreadAndOpeningClearsIt() {
        val f = Fake(channels()); f.reads = mapOf("id-running" to 3L, "dm-1" to 1L)
        val m = model(f); runBlocking { m.refresh() }; m.start()
        f.onEvent(ChatLive.Posted(ChatPost("n1", "id-running", "bot", "worker 7 started", 50)))
        assertEquals(listOf("worker 7 started"), m.data.messages["id-running"]!!.map { it.text })
        assertEquals(1, m.data.unread["id-running"]); assertEquals(4, m.data.totals["id-running"])
        f.onEvent(ChatLive.Posted(ChatPost("n1", "id-running", "bot", "worker 7 started", 50)))   // a duplicate frame
        assertEquals(1, m.data.messages["id-running"]!!.size)
        m.opened(listOf("id-running"))
        assertEquals(0, m.data.unread["id-running"]); assertTrue("id-running" in f.viewed)
        f.onEvent(ChatLive.Posted(ChatPost("n2", "id-running", "bot", "done", 60)))
        assertEquals(0, m.data.unread["id-running"])   // it is on screen
        f.onEvent(ChatLive.Posted(ChatPost("zz", "other-channel", "bot", "ignored", 70)))
        assertEquals(null, m.data.messages["other-channel"])
    }

    @Test fun aNewChannelOnTheServerRefreshesTheGroup() {
        val f = Fake(channels().take(2)); val m = model(f); runBlocking { m.refresh() }; m.start()
        assertEquals(listOf(true, true, false, false, false, false), m.data.groups.single().topics.map { it.bound })
        f.channels = channels()
        f.onEvent(ChatLive.ChannelsChanged)
        assertTrue(m.data.groups.single().topics.all { it.bound })
    }

    @Test fun sendingPostsToTheChannelAndShowsItAsMine() {
        val f = Fake(channels()); val m = model(f); runBlocking { m.refresh() }; m.start()
        m.send("id-questions", "what is open?")
        assertEquals(listOf("id-questions" to "what is open?"), f.sent)
        assertTrue(m.data.messages["id-questions"]!!.single().mine)
    }

    // ── #2087 c3-bot polls ──

    private fun pollModel(f: Fake = Fake(channels(), ChatBackend.Link.Up("me", "ann")), multiple: Boolean = false, votes: String = """{"0":["bob"],"1":["cy"]}"""): Pair<Fake, TopicsModel> {
        f.posts["id-summary"] = listOf(ChatPost("poll1", "id-summary", "bot", "Lunch?", 10, poll = PollFixture.poll(multiple = multiple, votes = votes)))
        val m = model(f); runBlocking { m.refresh() }; m.start()
        return f to m
    }

    @Test fun aPollPostCarriesItsPollAndMyUsernameIntoTheThread() {
        val (_, m) = pollModel()
        assertEquals("ann", m.data.meName)
        assertEquals(listOf(1, 1, 0), MattermostPolls.tally(m.data.messages["id-summary"]!!.single().poll!!))
    }

    @Test fun aVoteShowsTheResultsAtOnceAndPressesTheOptionsAction() {
        val (f, m) = pollModel()
        m.vote("poll1", listOf(2))
        val poll = m.data.messages["id-summary"]!!.single().poll!!
        assertEquals(listOf(2), MattermostPolls.myChoices(poll, "ann")); assertEquals(listOf(1, 1, 1), MattermostPolls.tally(poll))
        assertEquals(listOf("poll1" to "a2"), f.votes)
    }

    @Test fun aMultipleChoiceVotePressesOneActionPerTickedOption() {
        val (f, m) = pollModel(multiple = true)
        m.vote("poll1", listOf(0, 2))
        assertEquals(listOf("poll1" to "a0", "poll1" to "a2"), f.votes)
        assertEquals(listOf(0, 2), MattermostPolls.myChoices(m.data.messages["id-summary"]!!.single().poll!!, "ann"))
    }

    @Test fun aRefusedVoteIsTakenBack() {
        val f = Fake(channels(), ChatBackend.Link.Up("me", "ann")); f.refuseVotes = true
        val (_, m) = pollModel(f)
        m.vote("poll1", listOf(2))
        assertEquals(emptyList<Int>(), MattermostPolls.myChoices(m.data.messages["id-summary"]!!.single().poll!!, "ann"))
    }

    @Test fun thePostEditedFrameUpdatesTheBubbleInPlace() {
        val (f, m) = pollModel()
        f.onEvent(ChatLive.Edited(ChatPost("poll1", "id-summary", "bot", "Lunch?", 10, poll = PollFixture.poll(votes = """{"0":["bob","ann"],"1":["cy"]}"""))))
        val msgs = m.data.messages["id-summary"]!!
        assertEquals(1, msgs.size); assertEquals(listOf(2, 1, 0), MattermostPolls.tally(msgs.single().poll!!))
        assertEquals(listOf(0), MattermostPolls.myChoices(msgs.single().poll!!, m.data.meName))
        f.onEvent(ChatLive.Edited(ChatPost("unknown", "id-summary", "bot", "x", 11)))   // an edit of a post it never had changes nothing
        assertEquals(1, m.data.messages["id-summary"]!!.size)
    }

    @Test fun aVoteOnAPostThatIsNotAPollDoesNothing() {
        val f = Fake(channels(), ChatBackend.Link.Up("me", "ann")); f.posts["id-summary"] = listOf(ChatPost("t1", "id-summary", "bot", "plain", 10))
        val m = model(f); runBlocking { m.refresh() }; m.start()
        m.vote("t1", listOf(0)); m.vote("nope", listOf(0))
        assertEquals(emptyList<Pair<String, String>>(), f.votes)
    }

    @Test fun myOwnOptionAgainRetractsByPressingItAndMovingPressesOnlyTheNewOne() {
        val (f, m) = pollModel(votes = """{"0":["ann","bob"],"1":["cy"]}""")
        m.vote("poll1", emptyList())
        assertEquals(listOf("poll1" to "a0"), f.votes)
        assertEquals(emptyList<Int>(), MattermostPolls.myChoices(m.data.messages["id-summary"]!!.single().poll!!, "ann"))
        f.votes.clear(); m.vote("poll1", listOf(1))
        assertEquals(listOf("poll1" to "a1"), f.votes)
    }
}
