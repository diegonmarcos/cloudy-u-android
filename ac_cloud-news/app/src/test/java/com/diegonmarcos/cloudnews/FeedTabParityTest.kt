package com.diegonmarcos.cloudnews

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the News tab in Compose keeps every field, action, word and demo datum of news.html's News tab. */
class FeedTabParityTest {
    private val page = File("../tests/page/news.html").readText()
    private val screen = listOf("DemoHost", "FeedScreen", "FeedCards", "FeedTrends", "FeedState", "FeedData", "FeedPictures", "ArticleRow", "DetailSheet", "GdeltScreen", "Gdelt")
        .joinToString("") { File("src/commonMain/kotlin/com/diegonmarcos/cloudnews/$it.kt").readText() }

    private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0) = LocalDateTime(y, m, d, h, min).toInstant(TimeZone.UTC).toEpochMilliseconds()

    @Test fun `every word of the page's tab is in the shared text`() {
        val words = with(FeedText) {
            listOf(
                TITLE, RSS, TWEETS, CARDS, TRENDS, MORE, CHANNELS, SEARCH, NO_MATCH, LOADING, EMPTY_SETTLED, EMPTY, LOAD_MORE, DEMO_BANNER, DEMO_OFF,
                REFRESH_FAILED, SWITCH_SOURCE_FAILED, SWITCH_CHANNEL_FAILED, ALL_DONE, DONE_LEAD, DONE_TAIL, PREVIOUS, NEXT, SAVE, SAVED, CALENDAR,
                ADD_CALENDAR, SHEET_TITLE, SHEET_FOUND_LEAD, SHEET_FOUND_TAIL, SHEET_NOT_FOUND, DATE, TIME, ALL_DAY, CANCEL, ADD, UNAVAILABLE,
                UNAVAILABLE_LEAD, UNAVAILABLE_TAIL, TONE_OVER_TIME, TONE_DISTRIBUTION, NO_TIMELINE_CAP, NO_TIMELINE, NO_TONE_CAP, NO_TONE, POSITIVE,
                NEGATIVE,
            )
        }
        words.forEach { assertTrue("news.html has no \"$it\"", page.contains(it)) }
    }

    @Test fun `every part of the page's tab has its place in the screen`() {
        val parts = mapOf(
            "feed-view-toggle" to "FeedView.entries", "feed-error-mount" to "state.error", "feed-source-pills" to "SourceRow",
            "feed-channel-pills" to "ChannelRow", "feed-nav-progress" to "LinearProgressIndicator", "feed-refresh-error-mount" to "refreshError",
            "feed-list" to "ArticleList", "feed-cards-content" to "CardsView", "feed-cards-progress" to "of \$total",
            "feed-cards-stack-mount" to "CardBody", "feed-cards-done-mount" to "ALL_DONE", "feed-trends-content" to "TrendsView",
            "trends-unavailable-mount" to "UNAVAILABLE", "trends-content" to "TrendsView", "trends-topic-pills" to "trendsTopic",
            "trends-sparkline" to "Sparkline", "trends-tone-dist" to "toneExtremes",
        )
        val tab = page.substringAfter("id=\"tab-feed\"").substringBefore("</section>")
        assertEquals(parts.keys, Regex("id=\"((?:feed|trends)-[a-z-]+)\"").findAll(tab).map { it.groupValues[1] }.toSet())
        parts.values.forEach { assertTrue("the screen draws no $it", screen.contains(it)) }
        // the fields and actions of the three layouts (articleRowHtml, tweetRowHtml, feedCardHtml)
        listOf("a.domain", "a.title", "a.seendate", "a.socialimage", "a.tone", "a.sourceImage", "openArticle(a.url)", "toggleSaved", "addToCalendar")
            .forEach { assertTrue(it, screen.contains(it)) }
        // the engine calls the tab makes, and the page's stored keys
        listOf("sources", "activeSource", "setSource", "activeChannel", "setChannel", "topics", "articles", "timeline", "tone", "refresh", "refreshStatus", "config", "saved", "isEventSaved", "saveEvent")
            .forEach { assertTrue("no call $it", screen.contains("\"$it\"")) }
        listOf(FeedKeys.VIEW, FeedKeys.DEMO, FeedKeys.RECENTS).forEach { assertTrue(it, page.contains("'$it'")) }
    }

    @Test fun `headline dates read as the page reads them`() {
        // published Friday 2026-12-11 10:00 UTC
        val ref = at(2026, 12, 11, 10)
        fun read(s: String) = parseEventDate(s, ref, TimeZone.UTC)
        assertEquals(ParsedDate(at(2027, 3, 21), true, "march 21, 2027"), read("Summit on March 21, 2027"))
        assertEquals(ParsedDate(at(1999, 3, 21), true, "21 march 1999"), read("As of 21 March 1999"))
        assertEquals(ParsedDate(at(2027, 1, 5, 20, 30), false, "jan 5"), read("Vote on Jan 5 at 8:30 pm"))
        assertEquals(ParsedDate(at(2026, 11, 2), true, "nov 2"), read("Recap of Nov 2"))
        assertEquals(ParsedDate(at(2026, 12, 31, 19, 30), false, "2026-12-31"), read("2026-12-31 19:30 gala"))
        assertEquals(ParsedDate(at(2026, 12, 12), true, "tomorrow"), read("Talks resume tomorrow"))
        assertEquals(ParsedDate(at(2026, 12, 11, 20), false, "tonight"), read("Vote tonight"))
        assertEquals(ParsedDate(at(2026, 12, 14), true, "monday"), read("Markets reopen Monday"))
        assertEquals(ParsedDate(at(2026, 12, 18), true, "next friday"), read("Due next Friday"))
        assertNull(read("Rates on hold"))
        assertNull(read("On 3/4/27"))
    }

    @Test fun `the channel row shortens past twelve and keeps five recents`() {
        val channels = (1..20).map { FeedChannel("c$it", "Channel $it", if (it < 10) "declared" else "logs") }
        var stored: String? = null
        (1..7).forEach { stored = pushRecent(stored, "ntfy-self", "c$it") }
        assertEquals(listOf("c7", "c6", "c5", "c4", "c3"), recentsOf(stored, "ntfy-self"))
        assertEquals(listOf("c4", "c7"), channelShortlist(channels, "c4", listOf("c7", "gone", "c4")).map { it.id })
        assertEquals(listOf("declared", "logs"), pickerSections(channels, "").map { it.first })
        assertEquals(listOf("c2", "c20"), pickerSections(channels, "L 2").flatMap { it.second }.map { it.id })
        assertTrue(pickerSections(channels, "zz").isEmpty())
        assertTrue(page.contains("CHANNEL_INLINE_MAX = $CHANNEL_INLINE_MAX") && page.contains("CHANNEL_RECENTS_MAX = $CHANNEL_RECENTS_MAX"))
    }

    @Test fun `freshness, refresh failures and tone extremes`() {
        assertTrue(cacheStale("""{"error":"no"}""", "{}", 0L))
        assertTrue(!cacheStale("""{"refreshSeconds":60}""", """{"lastFetch":"1000"}""", 60_000L))
        assertTrue(cacheStale("""{"refreshSeconds":60}""", """{"lastFetch":"1000"}""", 61_001L))
        assertNull(refreshStateOf("""{"running":false,"failed":0}""").failure)
        assertEquals("Refresh finished with 2 failures: a b", refreshStateOf("""{"failed":2,"messages":["a","b"]}""").failure)
        val rows = (1..20).map { ToneRow("u$it", "t", it.toDouble(), "d") }
        assertEquals(listOf("u20", "u19", "u18", "u17", "u16"), toneExtremes(rows).first.map { it.url })
        assertEquals(listOf("u1", "u2", "u3", "u4", "u5"), toneExtremes(rows).second.map { it.url })
        assertEquals(listOf(0f to 0.5f), sparklinePoints(listOf(2.0)))
    }

    @Test fun `a swipe past ninety pages, saves or asks for a date`() {
        assertEquals(Swipe.NEXT, swipeOf(-91f, 0f, true))
        assertEquals(Swipe.PREVIOUS, swipeOf(91f, 0f, true))
        assertEquals(Swipe.SAVE, swipeOf(0f, -91f, false))
        assertEquals(Swipe.CALENDAR, swipeOf(0f, 91f, false))
        assertNull(swipeOf(90f, 500f, true))
    }

    @Test fun `the demo data is the page's`() {
        val mock = page.substringAfter("var MOCK = (function")
        DemoWords.HEADLINES.flatten().forEach { assertTrue(it, mock.contains("'$it'")) }
        assertEquals(64, DemoWords.HEADLINES.flatten().size)
        DemoWords.TOPICS.forEach { (topic, label) -> assertTrue(topic, mock.contains("topic: '$topic', label: '$label'")) }
        DemoWords.DOMAINS.forEach { d -> d.split('|').let { (domain, country) -> assertTrue(domain, mock.contains("domain: '$domain', country: '$country'")) } }
        DemoWords.SOURCES.forEach { assertTrue(it.id, mock.contains("id: '${it.id}', label: '${it.label}', kind: '${it.kind}', queryDriven: ${it.queryDriven}")) }
        DemoWords.NTFY.filter { it.group == "declared" }.forEach { assertTrue(it.id, mock.contains("'${it.id}'")) }
        assertEquals(46, DemoWords.NTFY.size)
    }

    @Test fun `the demo answers like the engine`() {
        val demo = DemoFeed(now = { at(2026, 12, 11, 10) })
        val sources = sourcesOf(demo.call("sources"))
        assertEquals(11, sources.size)
        assertEquals("__all__", idOf(demo.call("activeChannel")))
        assertEquals(8, topicsOf(demo.call("topics")).size)
        assertEquals(50, savedArticlesOf(demo.call("articles", "", "50")).size)
        assertEquals(8, savedArticlesOf(demo.call("saved")).size)
        assertEquals(24, timelineOf(demo.call("timeline", "energy")).size)
        assertEquals(8, toneRowsOf(demo.call("tone", "energy")).size)
        requireOk(demo.call("setSource", "bbc-world"))
        assertEquals("world", idOf(demo.call("activeChannel")))
        assertEquals(16, savedArticlesOf(demo.call("articles", "", "50")).size)
        assertTrue(timelineOf(demo.call("timeline", "energy")).isEmpty())
        val event = calendarEventJson("u", "", "d", 1000L, true)
        requireOk(demo.call("saveEvent", event))
        assertTrue(demo.call("isEventSaved", "news:u").contains("true"))
        assertEquals("(untitled)", savedEventsOf("[$event]").single().title)
    }

    @Test fun `the demo calendar is the page's`() {
        val mock = page.substringAfter("var MOCK = (function")
        DemoCalendar.CALENDARS.forEach { c -> c.split('|').let { (id, label, color) -> assertTrue(id, mock.contains("{ id: '$id', label: '$label', color: '$color' }")) } }
        (DemoCalendar.TITLES + DemoCalendar.LOCATIONS).forEach { assertTrue(it, mock.contains("'$it'")) }
        assertEquals(24, DemoCalendar.TITLES.size)
        assertTrue(mock.contains("[8, 12, 16, 20]"))
        val demo = DemoFeed({ at(2026, 12, 11, 10) }, TimeZone.UTC)
        assertEquals(24, savedEventsOf(demo.call("events", "0", "0")).size)
        assertEquals(4, savedEventsOf(demo.call("savedEvents")).size)
        requireOk(demo.call("addTopic", "space", ""))
        assertEquals(9, topicsOf(demo.call("topics")).size)
        requireOk(demo.call("setTopicEnabled", "space", "false"))
        requireOk(demo.call("removeTopic", "space"))
        assertEquals(8, topicsOf(demo.call("topics")).size)
    }

    private class Engine(var mode: String?, var rows: String = "[]") : AppHost {
        val asked = mutableListOf<String>()
        var opened = 0
        override suspend fun call(method: String, vararg args: String): String {
            asked += method
            return if (method == "refreshStatus") """{"running":false}""" else rows
        }
        override suspend fun stored(key: String) = mode
        override suspend fun store(key: String, value: String) { mode = value }
        override fun openExternal(url: String) { opened++ }
        override fun now() = 0L
        override suspend fun image(url: String, minSide: Int): androidx.compose.ui.graphics.ImageBitmap? = null
        override fun savedChanged() = Unit
        override fun config() = ""
        override suspend fun fetch(url: String, force: Boolean) = ""
        override fun remembered(key: String): String? = null
        override fun remember(key: String, value: String) = Unit
        override fun hasKey() = false
        override fun resumeSec(id: String) = 0
        override fun play(url: String, slot: MediaSlot) = false
        override fun playerMode(mini: Boolean, slot: MediaSlot) = Unit
        override fun eventConfig() = ""
        override fun sourceDecl() = ""
        override suspend fun eventFetch(ticketer: String, request: String, force: Boolean) = ""
        override suspend fun apifyRun(source: String, actor: String, input: String, cacheHours: Double, force: Boolean) = ""
        override fun hasEventKey(id: String) = false
        override fun configure(method: String, vararg args: String) = ""
    }

    @Test fun `one demo switch answers every tab, and the page's rule decides it`() = runBlocking {
        // auto over an empty engine: News, Saved and Events all read the demo, and a demo link is not opened
        val engine = Engine(mode = null)
        val host = DemoHost(engine, TimeZone.UTC)
        assertEquals(8, savedArticlesOf(host.call("saved")).size)
        assertEquals(4, savedEventsOf(host.call("savedEvents")).size)
        assertTrue(host.on)
        host.openExternal("x")
        assertEquals(0, engine.opened)
        assertEquals(listOf("topics", "articles"), engine.asked)
        // rows landed: the next settled refresh turns auto over to the engine
        engine.rows = """[{"url":"u"}]"""
        host.call("refreshStatus")
        assertEquals("u", savedArticlesOf(host.call("saved")).single().url)
        assertTrue(!host.on)
        host.openExternal("x")
        assertEquals(1, engine.opened)
        host.setMode("on")
        assertEquals(8, savedArticlesOf(host.call("saved")).size)
        host.setMode("off")
        assertEquals("off", engine.mode)
        assertEquals(1, savedArticlesOf(host.call("saved")).size)
    }
}
