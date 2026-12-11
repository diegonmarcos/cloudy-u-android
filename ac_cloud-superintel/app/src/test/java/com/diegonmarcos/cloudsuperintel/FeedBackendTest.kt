package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.chat.FeedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2092 The C3 Bot as a chat source with NO Mattermost: the feed backend over a fake feed, mapped to the channels Topics derives its groups from. */
class FeedBackendTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val api = FakeFeed()
    private val store = MemStore()
    private var token = "tok" to ""
    private fun backend() = FeedBackend(api, decl, store, { token }, { "g1" }, { })

    @Test fun withTheBearerItConnectsAndNeedsNoMattermostCredential() {
        val b = backend()
        assertTrue(b.connect() is ChatBackend.Link.Up)
        assertTrue(b.notes().isEmpty())
    }

    @Test fun withoutTheBearerTheNoteNamesTheBearerNeverMattermost() {
        token = "" to FeedBackend.NOT_DELIVERED
        val b = backend()
        val link = b.connect() as ChatBackend.Link.Down
        assertTrue(link.line.contains("bearer")); assertFalse(link.line.contains("mattermost", ignoreCase = true))
        assertFalse(b.notes().values.any { it.contains("mattermost", ignoreCase = true) })
    }

    @Test fun aRefusedBearerAndAnUnreachableFeedAreTwoSentences() {
        api.down = FeedException(401, "x"); val a = backend(); assertEquals("The ${decl.botName} feed refused the fleet bearer", (a.connect() as ChatBackend.Link.Down).line)
        api.down = FeedException(0, "x"); val c = backend(); assertEquals("The ${decl.botName} feed did not answer", (c.connect() as ChatBackend.Link.Down).line)
    }

    @Test fun theChannelsCarryTheMarkersSoTheGroupDerivesAndIsNotWaiting() {
        api.text("m1", "[c3:abc123] running", "running"); api.text("m2", "hi", null)
        val b = backend(); b.connect()
        val groups = TopicGroups.derive(b.publicChannels().map { ChannelInfo(it.id, it.name, it.purpose) }, decl)
        val g = groups.single()
        assertFalse("the C3 Bot group is bound from the feed alone", g.waiting)
        assertEquals(decl.groups[0].topics.map { it.t }, g.topics.map { it.marker.t }); assertTrue(g.topics.all { it.bound })
        assertEquals(decl.dmLabel, b.directChannel(decl.dmUser)!!.title)
        assertEquals(setOf(Sources.FEED), (b.publicChannels() + b.directChannel(decl.dmUser)!!).map { it.source }.toSet())
    }

    @Test fun messagesLandInTheirTopicAndTheDirectChatWithTheirIds() {
        api.text("m1", "run 1", "running"); api.text("m2", "done 1", "done"); api.text("m3", "dm hi", null)
        val b = backend(); b.connect()
        val running = b.publicChannels().first { it.name == decl.channelName(decl.groups[0].g, "running") }
        assertEquals(listOf("run 1"), b.posts(running.id, 10).map { it.message })
        assertEquals(listOf("dm hi"), b.posts(FeedBackend.DM_ID, 10).map { it.message })
        assertEquals(decl.dmUser, b.posts(FeedBackend.DM_ID, 10).single().userId)
        assertEquals(decl.dmLabel, b.usernames(setOf(decl.dmUser))[decl.dmUser])
    }

    @Test fun aTopicTheServerAddsGetsItsOwnChannel() {
        api.text("m1", "x", "topic-99")
        val b = backend(); b.connect()
        assertTrue(b.publicChannels().any { it.name.endsWith("topic-99") })
        val extra = TopicGroups.derive(b.publicChannels().map { ChannelInfo(it.id, it.name, it.purpose) }, decl).single().topics.first { it.marker.t == "topic-99" }
        assertTrue(extra.bound)
    }

    @Test fun readStateStartsAtTheHistoryAndUnreadCountsNewItemsOnly() {
        api.text("m1", "old", "running"); api.text("m2", "old dm", null)
        val b = backend(); b.connect()
        val running = b.publicChannels().first { it.name.endsWith("running") }
        assertEquals(1L, b.readCounts()[running.id]); assertEquals(1L, b.readCounts()[FeedBackend.DM_ID])
        api.text("m3", "new", "running")
        b.connect()
        val total = b.publicChannels().first { it.id == running.id }.total
        assertEquals(2L, total); assertEquals(1L, total - b.readCounts()[running.id]!!)
        b.markRead(running.id); assertEquals(2L, b.readCounts()[running.id])
    }

    @Test fun sendingGoesToTheDmOrToTheTopicByKeyAndAReplyCarriesItsTarget() {
        api.text("m1", "q?", "questions")
        val b = backend(); b.connect()
        val q = b.publicChannels().first { it.name.endsWith("questions") }
        val p = b.send(q.id, "answer", "m1")
        assertEquals(Triple("answer", "questions", "m1"), api.sent.last()); assertEquals("m1", p.replyTo); assertEquals("own-g1", p.id)
        b.send(FeedBackend.DM_ID, "hello", ""); assertEquals(Triple("hello", null, null), api.sent.last())
    }

    @Test fun anOwnerItemIsMineAndAFileIsAnAttachment() {
        api.add(FeedItem(0, "o1", 100, 1, "owner", "dm", "6", null, null, null, "me", "my words"))
        api.add(fileItem("f1", "questions")); api.files = mapOf("f1" to "# plan".toByteArray())
        val b = backend(); b.meId = "uid"; b.connect()
        assertEquals("uid", b.posts(FeedBackend.DM_ID, 5).single().userId)
        val q = b.publicChannels().first { it.name.endsWith("questions") }
        val f = b.posts(q.id, 5).single().files.single()
        assertEquals("details.md", f.name); assertEquals("# plan", String(b.download(f)))
    }

    @Test fun aPollVotesThroughTheFeedWithTheMattermostToggleMeaning() {
        api.poll("p1", "approvals")
        val b = backend(); b.meName = "ann"; b.connect()
        val ch = b.publicChannels().first { it.name.endsWith("approvals") }
        val poll = b.posts(ch.id, 5).single().poll!!
        assertEquals(listOf("a0", "a1", "a2"), poll.actionIds); assertEquals(3, poll.options.size)
        b.vote("p1", "a0"); assertEquals("p1" to listOf(0), api.answers.last())
        assertEquals(mapOf(0 to listOf("ann")), b.posts(ch.id, 5).single().poll!!.votes)
        b.vote("p1", "a1"); assertEquals("p1" to listOf(1), api.answers.last())   // single choice: the vote moves
        b.vote("p1", "a1"); assertEquals("p1" to emptyList<Int>(), api.answers.last())   // pressing my own takes it back
    }

    @Test fun aVoteTheServerChosenShowsAsMine() {
        api.poll("p2", "approvals", chosen = listOf(2))
        val b = backend(); b.meName = "ann"; b.connect()
        val ch = b.publicChannels().first { it.name.endsWith("approvals") }
        assertEquals(listOf("ann"), b.posts(ch.id, 5).single().poll!!.votes[2])
    }

    @Test fun reactingPutsMyReactionOnTheItemAndTakesItBack() {
        api.text("m1", "nice", "done")
        val b = backend(); b.connect()
        val ch = b.publicChannels().first { it.name.endsWith("done") }
        b.react("m1", "tada", true); assertEquals(Triple("m1", "tada", true), api.reacts.last())
        assertEquals(listOf(ChatReaction("tada", 1, true)), b.posts(ch.id, 5).single().reactions)
        b.react("m1", "tada", false); assertTrue(b.posts(ch.id, 5).single().reactions.isEmpty())
    }

    @Test fun theLiveLoopDeliversNewItemsAsPostedAndChangedOnesAsEditedThenStops() {
        api.poll("p1", "approvals")
        val b = backend(); b.connect()
        val events = java.util.concurrent.LinkedBlockingQueue<ChatLive>(); val states = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        val live = b.live({ events.put(it) }, { states.put(it) })
        api.text("n1", "fresh", "running")
        val first = events.poll(3, java.util.concurrent.TimeUnit.SECONDS)
        assertNotNull(first); assertTrue(first is ChatLive.Posted || first is ChatLive.ChannelsChanged)
        api.poll("p1", "approvals", chosen = listOf(1))
        var edited: ChatLive.Edited? = null
        for (i in 0 until 6) { val e = events.poll(2, java.util.concurrent.TimeUnit.SECONDS) ?: continue; if (e is ChatLive.Edited) { edited = e; break } }
        assertEquals("p1", edited!!.post.id)
        live.close()
        assertTrue(states.poll(1, java.util.concurrent.TimeUnit.SECONDS) == true)
    }

    /** #2092 P8 no UI sentence tells the owner to enter the bearer: the generic missing line becomes the delivery state; other lines stay. */
    @Test fun theMissingBearerLineIsTheDeliveryStateNeverAnInstructionToType() {
        val missing = com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract.Credential("fleet.bearer", "", com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract.missing("The fleet bearer"))
        val line = FeedBackend.deliveryLine(missing)
        assertEquals(FeedBackend.NOT_DELIVERED, line)
        assertFalse(line.contains("enter it", ignoreCase = true)); assertFalse(line.contains("App credentials"))
        val refusal = com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract.Credential("fleet.bearer", "", "Cloud Account did not hand over the credential: x")
        assertEquals(refusal.line, FeedBackend.deliveryLine(refusal))
        val held = com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract.Credential("fleet.bearer", "tok", "from Cloud Account")
        assertEquals("from Cloud Account", FeedBackend.deliveryLine(held))
    }
}
