package com.diegonmarcos.cloudnews

import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2540 the GDELT fields are read when returned and never made up, and Sentiment's figures follow the range. */
class Redesign2540Test {
    private val now = LocalDateTime(2027, 1, 2, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()

    private fun article(json: String) = GdeltArticle.fromJson(Json.parseToJsonElement(json) as JsonObject)

    @Test fun `absent fields stay absent and returned ones survive a round trip`() {
        val bare = article("""{"url":"u","title":"t"}""")
        assertNull(bare.gkg)
        assertNull(bare.fields.goldstein)
        assertTrue(bare.fields.themes.isEmpty())
        val full = article("""{"url":"u","themes":["ECON_INFLATION"],"goldstein":-2.5,"quad_class":3,"mentions":7,"locations":[{"name":"Berlin","country":"Germany"}]}""")
        val again = GdeltArticle.fromJson(full.toJsonElement())
        assertEquals(full.fields, again.fields)
        assertEquals(listOf("ECON_INFLATION"), again.fields.themes)
        assertEquals(-2.5, again.fields.goldstein!!, 0.0)
        assertEquals("🇩🇪", flagOf(again.fields.locations.single().country))
        assertEquals("🌐", flagOf("Atlantis"))
    }

    @Test fun `sentiment counts the range against the one before it, under the filters`() {
        fun at(url: String, day: Int, hour: Int, tone: Double, theme: String) = article(
            """{"url":"$url","seendate":"202701${day.toString().padStart(2, '0')}T${hour.toString().padStart(2, '0')}0000Z","tone":$tone,"themes":["$theme"],"sourcecountry":"France"}""",
        )
        val items = listOf(at("a", 2, 11, 4.0, "ECON_INFLATION"), at("b", 2, 9, -4.0, "PROTEST"), at("c", 1, 8, -2.0, "PROTEST"))
        val s = sentimentOf(items, WireFilters(), SentimentRange.DAY, now)
        assertEquals(2, s.count)
        assertEquals(1, s.previousCount)
        assertEquals(0.0, s.tone!!, 1e-9)
        assertEquals(50, s.positive)
        assertEquals(50, s.negative)
        assertNull(s.goldstein)
        assertEquals(listOf(-4.0, 4.0), s.line)
        assertEquals("ECON_INFLATION", s.rising.single().name)
        assertEquals(1, sentimentOf(items, WireFilters(theme = "PROTEST"), SentimentRange.DAY, now).count)
        assertEquals(3, sentimentOf(items, WireFilters(), SentimentRange.WEEK, now).count)
    }

    @Test fun `the demo wire carries mock fields and the filters narrow it`() {
        val rows = savedArticlesOf(DemoFeed({ now }, TimeZone.UTC).call("articles", "", "50"))
        assertTrue(rows.all { it.fields.themes.isNotEmpty() && it.fields.goldstein != null })
        assertTrue(WireFilters(hours = 6).apply(rows, now).size < rows.size)
        val sorted = WireFilters(sort = WireSort.MENTIONS).apply(rows, now).map { it.fields.mentions!! }
        assertEquals(sorted.sortedDescending(), sorted)
    }
}
