package com.diegonmarcos.cloudnews

import com.diegonmarcos.superapp.devtools.PageLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2093 Cloud News' report: cached articles newer than the last time the app was left, per channel, exact, named, with the link that opens the channel. */
class NewsUnreadReportTest {
    private val t0 = NewsUnreadReport.parseSeen("20261211T100000Z")
    private fun d(h: Int, m: Int = 0) = "20261211T%02d%02d00Z".format(h, m)

    @Test fun `seendate parses as UTC and a bad one is 0`() {
        assertEquals(1796983200000L, t0)
        assertEquals(0L, NewsUnreadReport.parseSeen("yesterday"))
    }

    @Test fun `only articles after the mark count, exact, most first, empty channels are no row`() {
        val chans = listOf(
            NewsUnreadReport.Channel("world", "World", (1..300).map { d(11, it % 60) } + listOf(d(9))),
            NewsUnreadReport.Channel("tech", "Tech", listOf(d(10, 30), d(8))),
            NewsUnreadReport.Channel("quiet", "Quiet", listOf(d(7))),
            NewsUnreadReport.Channel("__all::channels__", "All", listOf(d(12))),
        )
        val r = NewsUnreadReport.build("BBC", chans, t0, t0 + 7_200_000L)
        val rows = r.groups.single().rows
        assertEquals(listOf("World", "Tech"), rows.map { it.name })
        assertEquals(300, rows[0].unread)
        assertEquals(1, rows[1].unread)
        assertEquals(301, r.unread)
        assertTrue("the synthetic All channel is never a row", rows.none { it.name == "All" })
    }

    @Test fun `a row's target opens its own channel`() {
        val r = NewsUnreadReport.build("BBC", listOf(NewsUnreadReport.Channel("world news", "World", listOf(d(11)))), t0, t0 + 1L)
        val l = PageLink.parse("page:" + r.groups.single().rows.single().target)!!
        assertEquals("channel", l.kind)
        assertEquals("world news", l.seg(0))
    }

    @Test fun `nothing newer is an empty report, not an invented count`() {
        assertEquals(0, NewsUnreadReport.build("BBC", listOf(NewsUnreadReport.Channel("w", "W", listOf(d(9)))), t0, t0).unread)
    }
}
