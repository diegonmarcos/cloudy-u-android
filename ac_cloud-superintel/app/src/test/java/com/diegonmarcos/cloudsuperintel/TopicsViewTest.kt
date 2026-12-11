package com.diegonmarcos.cloudsuperintel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.LocalDateTime

/** #2083 The chat list, folders, times and counts of the Topics screen, pure. */
class TopicsViewTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val utc: ZoneId = ZoneOffset.UTC
    private fun ms(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = ms(2026, 12, 11, 10, 11)

    private fun ch(t: String, o: Int, pin: Boolean = false, i: String = "") =
        ChannelInfo("id-$t", "c3--$t", """cloud-chat-group:{"v":1,"g":"${decl.groups[0].g}","gn":"${decl.groups[0].gn}","t":"$t","l":"${t.replaceFirstChar { it.uppercase() }}","o":$o,"i":"$i","pin":$pin}""")

    private fun data(unread: Map<String, Int> = emptyMap(), last: Map<String, LastPost> = emptyMap(), dmChannel: String? = "dm-1"): TopicsData {
        val groups = TopicGroups.derive(listOf(ch("summary", 1, true, "#"), ch("questions", 2, i = "q"), ch("done", 5)), decl)
        return TopicsData(decl, DmChat(dmChannel, decl.dmLabel), groups, last, unread)
    }

    @Test fun theDefaultListHasTheDirectChatAndTheGroup() {
        val rows = TopicsView.rows(TopicsData(decl, DmChat(null, decl.dmLabel), TopicGroups.derive(emptyList(), decl)))
        assertEquals(2, rows.size)
        assertEquals(setOf(TopicsView.DM_KEY, "c3-bot"), rows.map { it.key }.toSet())
        val g = rows.single { it.isGroup }
        assertTrue(g.waiting); assertEquals("C3 Bot", g.name); assertEquals("C", g.avatar)
        assertEquals(decl.dmLabel, rows.single { !it.isGroup }.name)
    }

    @Test fun aRowCarriesTheLatestSenderPreviewTopicAndTime() {
        val d = data(last = mapOf("id-summary" to LastPost("Cloud_bot", "Backlog status", ms(2026, 12, 9, 18, 40)), "id-done" to LastPost("Cloud_bot", "3 done", ms(2026, 12, 10, 9, 0)), "dm-1" to LastPost("c3-bot", "hi", ms(2026, 12, 8))))
        val rows = TopicsView.rows(d)
        assertEquals(listOf(decl.groups[0].g, TopicsView.DM_KEY), rows.map { it.key })   // newest first: the group (Dec 10) before the DM (Dec 8)
        val g = rows.first()
        assertEquals("Cloud_bot", g.sender); assertEquals("3 done", g.preview); assertEquals("# Done", g.topicLine)
        assertEquals("Dec 10", TopicsView.timeLabel(g.atMs, now, utc))
    }

    @Test fun unreadSumsOverTheGroupsTopicsAndFoldersFilter() {
        val d = data(unread = mapOf("id-summary" to 2, "id-done" to 1, "dm-1" to 0))
        val rows = TopicsView.rows(d)
        assertEquals(3, rows.single { it.isGroup }.unread)
        assertEquals(listOf("c3-bot"), TopicsView.inFolder(rows, TopicsView.FOLDER_UNREAD).map { it.key })
        assertEquals(listOf(TopicsView.DM_KEY), TopicsView.inFolder(rows, TopicsView.FOLDER_DM).map { it.key })
        assertEquals(2, TopicsView.inFolder(rows, TopicsView.FOLDER_ALL).size)
        for (f in decl.groups[0].folders) assertTrue("the group is in its folder $f", rows.single { it.isGroup } in TopicsView.inFolder(rows, f))
        for (f in decl.dmFolders) assertTrue("the DM is in its folder $f", rows.single { !it.isGroup } in TopicsView.inFolder(rows, f))
        assertEquals(1, TopicsView.tabBadge(rows, TopicsView.FOLDER_UNREAD)); assertEquals(0, TopicsView.tabBadge(rows, TopicsView.FOLDER_ALL))
    }

    @Test fun timeLabelsAreTelegrams() {
        assertEquals("18:40", TopicsView.timeLabel(ms(2026, 12, 11, 18, 40), now, utc))
        assertEquals("Oct 17", TopicsView.timeLabel(ms(2026, 10, 17), now, utc))
        assertEquals("17 Oct 2025", TopicsView.timeLabel(ms(2025, 10, 17), now, utc))
        assertEquals("", TopicsView.timeLabel(0, now, utc))
        assertEquals("Today", TopicsView.dayLabel(ms(2026, 12, 11, 1), now, utc))
        assertEquals("December 9", TopicsView.dayLabel(ms(2026, 12, 9), now, utc))
        assertEquals("December 9, 2025", TopicsView.dayLabel(ms(2025, 12, 9), now, utc))
    }

    @Test fun avatarsAreStableLettersAndColours() {
        assertEquals("D", TopicsView.initial("Done")); assertEquals("#", TopicsView.initial("  "))
        assertEquals(TopicsView.avatarColor("Done"), TopicsView.avatarColor("Done"))
    }

    @Test fun threadsAndCountsFollowTheSelectedTopic() {
        val m = { id: String, ch: String, at: Long -> TopicMessage(id, ch, "bot", id, at, false) }
        val d = data().copy(messages = mapOf("id-summary" to listOf(m("a", "id-summary", 1), m("c", "id-summary", 3)), "id-done" to listOf(m("b", "id-done", 2))))
        val g = d.groups.single()
        assertEquals(listOf("a", "b", "c"), TopicsView.thread(d, g, null).map { it.id })
        assertEquals(listOf("a", "c"), TopicsView.thread(d, g, "summary").map { it.id })
        assertEquals("3 messages", TopicsView.countLabel(d, g, null)); assertEquals("2 messages", TopicsView.countLabel(d, g, "summary")); assertEquals("1 message", TopicsView.countLabel(d, g, "done"))
        assertEquals("0 messages", TopicsView.countLabel(d, g, "waiting"))
        assertEquals("40 messages", TopicsView.countLabel(d.copy(totals = mapOf("id-summary" to 40)), g, "summary"))
    }
}
