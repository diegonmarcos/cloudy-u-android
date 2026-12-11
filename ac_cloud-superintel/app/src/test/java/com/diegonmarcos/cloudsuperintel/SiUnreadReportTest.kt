package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.devtools.PageLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2093 Cloud SI's unread report: the DM and every group's topics by name, with the count the Topics chat list shows (server total minus the read mark). */
class SiUnreadReportTest {
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private fun ch(t: String, total: Long) = ChatChannel("id-$t", "c3-bot--$t", """Mirror of $t
cloud-chat-group:{"v":1,"g":"c3-bot","gn":"C3 Bot","t":"$t","l":"${t.replaceFirstChar { it.uppercase() }}","o":1,"i":"#","pin":false,"gen":false,"ca":false}""", total)

    @Test fun `unread per topic by name and the DM`() {
        val d = TopicsAssembler.build(decl, listOf(ch("running", 1200), ch("done", 10)), ChatChannel("dm", "me__bot", "", 40), emptyMap(), emptyMap(), "me",
            reads = mapOf("id-running" to 200L, "id-done" to 10L, "dm" to 38L))
        val r = SiUnreadReport.build(d, 7L)
        assertEquals(listOf("Direct", "C3 Bot"), r.groups.map { it.name })
        assertEquals(2, r.groups[0].rows.single().unread)
        val bot = r.groups[1]
        assertEquals(1000, bot.rows.first { it.name == "Running" }.unread)
        assertEquals(0, bot.rows.first { it.name == "Done" }.unread)
        assertEquals(1002, r.unread)
        assertTrue("no channel id is a name", r.groups.flatMap { it.rows }.none { it.name.startsWith("id-") || it.name == "dm" })
    }

    @Test fun `nothing connected is the declared default with no invented unread`() {
        assertEquals(0, SiUnreadReport.build(TopicsAssembler.initial(decl), 1L).unread)
    }

    @Test fun `every row names the link that opens its own chat and the receiver maps it to the Topics list key`() {
        val d = TopicsAssembler.build(decl, listOf(ch("running", 1200)), ChatChannel("dm", "me__bot", "", 40), emptyMap(), emptyMap(), "me",
            reads = mapOf("id-running" to 200L), others = listOf(ChatChannel("o1", "ann", "", 5, kind = "dm", title = "Ann")))
        val r = SiUnreadReport.build(d, 7L)
        assertEquals("dm", r.groups.first { it.name == "Direct" }.rows.single().target)
        val running = r.groups.first { it.name == "C3 Bot" }
        assertEquals("group/c3-bot", running.target)
        val row = running.rows.first { it.name == "Running" }
        assertEquals("topic/c3-bot/running", row.target)
        assertEquals(SiOpen.Row("c3-bot", "running"), SiOpen.rowOf(PageLink.parse("page:" + row.target)))
        assertEquals(SiOpen.Row(TopicsView.DM_KEY), SiOpen.rowOf(PageLink.parse("page:dm")))
        assertEquals(SiOpen.Row(TopicsView.OTHER_PREFIX + "o1"), SiOpen.rowOf(PageLink.parse("page:" + r.groups.first { it.name == "Other chats" }.rows.single().target)))
        assertNull(SiOpen.rowOf(PageLink.parse("page:nonsense/x")))
        assertNull(SiOpen.rowOf(PageLink.parse("page:topic")))
    }
}
