package com.diegonmarcos.cloudsuperintel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2083 The marker grammar v1 of ticket #2082 and the group derivation, pure, against the declared default group in build.json::topics. */
class TopicGroupsTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())

    /** The marker line exactly as #2082 writes it. */
    private val sample = """cloud-chat-group:{"v":1,"g":"c3-bot","gn":"C3 Bot","t":"running","l":"Running","o":4,"i":"⚡","pin":false,"gen":false,"ca":false}"""

    private fun channel(t: String, o: Int, i: String = "", pin: Boolean = false, gn: String = "C3 Bot", g: String = "c3-bot", l: String = t.replaceFirstChar { it.uppercase() }) =
        ChannelInfo("id-$g-$t", "$g--$t", """Mirror of $t
cloud-chat-group:{"v":1,"g":"$g","gn":"$gn","t":"$t","l":"$l","o":$o,"i":"$i","pin":$pin,"gen":false,"ca":false}""")

    private fun server() = listOf(
        channel("done", 6), channel("running", 4, "⚡"), channel("summary", 1, "#", pin = true), channel("waiting", 5, "🏔"), channel("questions", 2, "🎙"), channel("approvals", 3, "🛡"),
    )

    @Test fun parsesTheExactLineOfTicket2082() {
        val m = TopicGroups.parseMarker(sample, decl.prefix, decl.version)!!
        assertEquals(TopicMarker("c3-bot", "C3 Bot", "running", "Running", 4, "⚡", pin = false, gen = false, ca = false), m)
    }

    @Test fun findsTheMarkerLineAmongOtherPurposeText() {
        val m = TopicGroups.parseMarker("Running tickets\n\n  $sample  \nmore text", decl.prefix, decl.version)
        assertEquals("running", m?.t)
    }

    @Test fun nothingMalformedIsAMarkerAndNothingThrows() {
        for (bad in listOf("", "plain purpose", "cloud-chat-group:", "cloud-chat-group:{", "cloud-chat-group:[1]", "cloud-chat-group:not json",
            """cloud-chat-group:{"v":2,"g":"a","t":"b"}""", """cloud-chat-group:{"g":"a","t":"b"}""",
            """cloud-chat-group:{"v":1,"t":"b"}""", """cloud-chat-group:{"v":1,"g":"a"}""", """cloud-chat-group:{"v":1,"g":" ","t":"b"}""", """x cloud-chat-group:{"v":1,"g":"a","t":"b"}""")) {
            assertNull("'$bad'", TopicGroups.parseMarker(bad, decl.prefix, decl.version))
        }
    }

    @Test fun missingOptionalFieldsTakeDefaultsAndUnknownOnesAreIgnored() {
        val m = TopicGroups.parseMarker("""cloud-chat-group:{"v":1,"g":"ops","t":"night","future":{"x":1}}""", decl.prefix, decl.version)!!
        assertEquals(TopicMarker("ops", "ops", "night", "night", 0, "", pin = false, gen = false, ca = false), m)
    }

    @Test fun aBadFirstMarkerLineDoesNotHideAGoodOne() {
        assertEquals("running", TopicGroups.parseMarker("cloud-chat-group:oops\n$sample", decl.prefix, decl.version)?.t)
    }

    /** The default C3 Bot group is the owner's: Summary (pinned, #), Questions (🎙), Approvals (🛡), Running (⚡), Waiting (🏔), Done (default bubble), in the order of #2082. */
    @Test fun theDeclaredDefaultGroupIsTheOwners() {
        assertEquals(1, decl.groups.size)
        val g = decl.groups.single()
        assertEquals("c3-bot", g.g); assertEquals("C3 Bot", g.gn)
        assertEquals(listOf("Summary", "Questions", "Approvals", "Running", "Waiting", "Done"), g.topics.map { it.l })
        assertEquals(listOf("summary", "questions", "approvals", "running", "waiting", "done"), g.topics.map { it.t })
        assertEquals(listOf("#", "🎙", "🛡", "⚡", "🏔", ""), g.topics.map { it.i })
        assertEquals(listOf(true, false, false, false, false, false), g.topics.map { it.pin })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), g.topics.map { it.o })
        assertEquals("c3-bot--running", decl.channelName("c3-bot", "running"))
        assertEquals("c3-bot", decl.dmUser)
        assertEquals(listOf("All", "AI", "Bots", "Unread", "DM"), decl.folders.map { it.label })
    }

    @Test fun theMarkerOfTicket2082IsTheDeclaredRunningTopic() {
        assertEquals(decl.groups.single().topics.single { it.t == "running" }, TopicGroups.parseMarker(sample, decl.prefix, decl.version))
    }

    @Test fun allFiveChannelsMakeOneGroupInOrderOfO() {
        val groups = TopicGroups.derive(server().shuffled(java.util.Random(7)), decl)
        assertEquals(1, groups.size)
        val g = groups.single()
        assertEquals("C3 Bot", g.gn); assertFalse(g.waiting)
        assertEquals(listOf("summary", "questions", "approvals", "running", "waiting", "done"), g.topics.map { it.marker.t })
        assertTrue(g.topics.all { it.bound })
        assertEquals("id-c3-bot-running", g.topics.single { it.marker.t == "running" }.channelId)
    }

    @Test fun withNoChannelsTheDeclaredGroupShowsWithEmptyTopicsAndWaits() {
        for (none in listOf(emptyList(), listOf(ChannelInfo("x", "town-square", "Town square"))))   {
            val g = TopicGroups.derive(none, decl).single()
            assertEquals("c3-bot", g.g); assertTrue(g.waiting)
            assertEquals(listOf("Summary", "Questions", "Approvals", "Running", "Waiting", "Done"), g.topics.map { it.marker.l })
            assertTrue(g.topics.none { it.bound })
        }
    }

    @Test fun aPartialServerBindsWhatExistsAndKeepsTheRestDeclared() {
        val g = TopicGroups.derive(listOf(channel("running", 4, "⚡"), channel("summary", 1, "#", pin = true)), decl).single()
        assertFalse(g.waiting)
        assertEquals(listOf("summary", "questions", "approvals", "running", "waiting", "done"), g.topics.map { it.marker.t })
        assertEquals(listOf(true, false, false, true, false, false), g.topics.map { it.bound })
    }

    @Test fun theServersMarkerWinsOverTheDeclaration() {
        val g = TopicGroups.derive(listOf(channel("done", 0, "✅", l = "Finished", gn = "C3 Robot")), decl).single()
        assertEquals("C3 Robot", g.gn)
        assertEquals(listOf("done", "summary", "questions", "approvals", "running", "waiting"), g.topics.map { it.marker.t })   // o = 0 sorts first
        assertEquals("Finished", g.topics.first().marker.l); assertEquals("✅", g.topics.first().marker.i)
    }

    @Test fun otherGroupsOfTheServerFollowTheDeclaredOnesByName() {
        val groups = TopicGroups.derive(server() + channel("a", 1, g = "zed", gn = "Zed") + channel("b", 1, g = "alpha", gn = "Alpha"), decl)
        assertEquals(listOf("c3-bot", "alpha", "zed"), groups.map { it.g })
        assertEquals(listOf("a"), groups.last().topics.map { it.marker.t })
    }

    @Test fun duplicateTopicsKeepTheChannelThatSortsFirst() {
        val a = channel("running", 4).copy(id = "second", name = "c3-bot--running-b")
        val b = channel("running", 4).copy(id = "first", name = "c3-bot--running")
        assertEquals("first", TopicGroups.derive(listOf(a, b), decl).single().topics.single { it.marker.t == "running" }.channelId)
    }

    @Test fun theRailPutsThePinnedTopicFirstAndGeneralIsFound() {
        val g = TopicGroups.derive(server(), decl).single()
        assertEquals("summary", g.rail().first().marker.t)
        assertEquals(listOf("summary", "questions", "approvals", "running", "waiting", "done"), g.rail().map { it.marker.t })
        val p = TopicGroups.derive(listOf(channel("running", 1), channel("summary", 2, pin = true)), decl).single()
        assertEquals("summary", p.rail().first().marker.t)
        assertNull(g.general)
        val gen = ChannelInfo("g", "c3-bot--general", """cloud-chat-group:{"v":1,"g":"c3-bot","t":"general","o":0,"gen":true}""")
        assertNotNull(TopicGroups.derive(listOf(gen), decl).single().general)
    }

    @Test fun anUnreadableDeclarationIsEmptyNotACrash() {
        assertEquals(TopicsDecl.EMPTY, TopicsDecl.parse("{"))
        assertEquals(emptyList<ChatGroup>(), TopicGroups.derive(server(), TopicsDecl.EMPTY))   // a blank prefix reads no marker
    }
}
