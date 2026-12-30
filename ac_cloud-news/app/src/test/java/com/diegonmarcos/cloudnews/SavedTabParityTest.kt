package com.diegonmarcos.cloudnews

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the Saved tab in Compose keeps every field, action and word of news.html's Saved tab. */
class SavedTabParityTest {
    private val page = File("src/main/assets/news.html").readText()
    private val screen = listOf("SavedScreen", "ArticleRow").joinToString("") { File("src/commonMain/kotlin/com/diegonmarcos/cloudnews/$it.kt").readText() }

    @Test fun `every word of the page's tab is in the shared text`() {
        val words = listOf(
            SavedText.EVENTS, SavedText.ARTICLES, SavedText.PREVIOUS, SavedText.NEXT, SavedText.PICK_DAY, SavedText.NO_EVENTS,
            SavedText.NO_ARTICLES, SavedText.SAVE, SavedText.ALL_DAY, SavedText.LOAD_FAILED, SavedText.TOGGLE_FAILED,
        ) + SavedText.MONTHS
        words.forEach { assertTrue("news.html has no \"$it\"", page.contains(it)) }
    }

    @Test fun `every part of the page's tab has its place in the screen`() {
        val parts = mapOf(
            "saved-error-mount" to "LOAD_FAILED", "saved-cal-prev" to "PREVIOUS", "saved-cal-next" to "NEXT", "saved-cal-label" to "MONTHS",
            "saved-cal-grid" to "calendarCells", "saved-day-list" to "dayEvents", "saved-list" to "ArticleRow",
        )
        val tab = page.substringAfter("id=\"tab-saved\"").substringBefore("</section>")
        assertEquals(parts.keys, Regex("id=\"(saved-[a-z-]+)\"").findAll(tab).map { it.groupValues[1] }.toSet())
        parts.values.forEach { assertTrue("the screen draws no $it", screen.contains(it)) }
        // the article row's fields and actions (articleRowHtml)
        listOf("a.domain", "a.title", "a.seendate", "a.socialimage", "a.tone", "openExternal(a.url)", "toggleSaved").forEach { assertTrue(it, screen.contains(it)) }
        // the event row's fields (renderSavedDayList)
        listOf("e.title", "e.location", "e.color", "eventTime(e").forEach { assertTrue(it, screen.contains(it)) }
    }

    @Test fun `dates, ages, tones and colours match the page`() {
        assertEquals(1796983200000L, parseSeenDate("20261211T100000Z"))
        assertEquals(1796983200000L, parseSeenDate("2026-12-11T10:00:00Z"))
        assertEquals(null, parseSeenDate("yesterday"))
        assertEquals("just now", relTime(1000L, 2000L))
        assertEquals("2h ago", relTime(0L, 7_300_000L))
        assertEquals("", relTime(null, 0L))
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(-3.5, -1.0, 0.0, 1.0, 3.5).map(::toneBucket))
        assertEquals("+0.0", toneLabel(0.0))
        assertEquals("-2.5", toneLabel(-2.5))
        assertEquals(0xFFFF0000, eventColor("#f00"))
        assertEquals(0xFF8B9096, eventColor("red"))
        assertEquals("https://x/y.png", secureImageUrl("http://x/y.png"))
        val cells = calendarCells(2026, 12)
        assertEquals(42, cells.size)
        assertEquals(LocalDate(2026, 11, 29), cells.first().date)
        assertEquals(31, cells.count { it.inMonth })
    }

    @Test fun `saved events read the engine's and the page's spelling`() {
        val events = savedEventsOf("""[{"id":"a","title":"A","start":3600000,"end":7200000},{"id":"b","startUtcMillis":3600000,"allDay":true}]""")
        assertEquals(listOf(3600000L, 3600000L), events.map { it.startUtcMillis })
        assertEquals("Thu, Jan 1 · 01:00–02:00", eventTime(events[0], TimeZone.UTC))
        assertEquals("All day", eventTime(events[1], TimeZone.UTC))
    }

    @Test(expected = IllegalStateException::class)
    fun `an engine error is an error, not an empty list`() {
        savedArticlesOf("""{"error":"engine is not installed"}""")
    }

    @Test fun `tone shows only for a source that measures it`() {
        val sources = """[{"id":"rss","capabilities":[]},{"id":"gdelt","capabilities":["tone"]}]"""
        assertTrue(hasTone(sources, """{"id":"gdelt"}"""))
        assertTrue(!hasTone(sources, """{"id":"rss"}"""))
    }
}
