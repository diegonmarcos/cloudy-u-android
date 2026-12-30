package com.diegonmarcos.superapp.news.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewsModelsTest {
    @Test
    fun everyModelRoundTripsEveryField() {
        val article = GdeltArticle("u", "t", "20260101T000000Z", "i", "d", "en", "de", null, "v", "th", "s")
        val json = article.toJsonElement()
        assertEquals(
            setOf("url", "title", "seendate", "socialimage", "domain", "language", "sourcecountry", "tone", "videoId", "thumbnail", "sourceImage"),
            json.keys,
        )
        assertEquals(JsonNull, json["tone"])
        assertEquals(article, GdeltArticle.fromJson(json))
        assertEquals(-2.5, GdeltArticle.fromJson(article.copy(tone = -2.5).toJsonElement()).tone)
        assertNull(GdeltArticle.fromJson(JsonObject(emptyMap())).videoId)

        val point = TimelinePoint("d", 1.5)
        assertEquals(point, TimelinePoint.fromJson(point.toJsonElement()))
        val tone = ToneEntry("u", "t", -1.0, "d")
        assertEquals(tone, ToneEntry.fromJson(tone.toJsonElement()))
        val summary = TopicSummary("t", "l", 3, 0.5, "now")
        assertEquals(summary, TopicSummary.fromJson(summary.toJsonElement()))
        val event = CalEvent("i", "c", "u", "t", "d", "l", 1L, 2L, true)
        assertEquals(event, CalEvent.fromJson(event.toJsonElement()))
        val saved = SavedEvent.from(event, "Label", "#111111")
        assertEquals(saved, SavedEvent.fromJson(saved.toJsonElement()))
    }

    @Test
    fun topicsAndApiConfig() {
        val json = """{"_doc":"x","topics":[{"topic":"economy","label":"Economy"},{"topic":" ai "},{"label":"none"}],"api":{"refresh_seconds":30}}"""
        assertEquals(listOf(NewsTopicConfig("economy", "Economy"), NewsTopicConfig("ai", "ai")), NewsTopicsConfig.parseTopics(json))
        assertEquals(NewsApiConfig("https://api.example", 30, 50), NewsTopicsConfig.parseApi(json, "https://api.example"))
    }

    @Test
    fun sourcesKeepEveryDeclaredField() {
        val json = """{"default_source":"bbc","sources":[
{"id":"bbc","label":"BBC","kind":"rss","capabilities":["articles"],"channels":[{"id":"top","label":"Top","url":"https://b.example/rss"}]},
{"id":"solo","url":"https://s.example/rss"},
{"id":"dyn","dynamic_channels":true,"base":"https://r.example/feed","channels_url":"https://r.example/c.json","requires_mesh":true}]}"""
        val (bbc, solo, dyn) = NewsSourcesConfig.parseSources(json)
        assertEquals(listOf(NewsChannelConfig("top", "Top", "https://b.example/rss")), bbc.channels)
        assertEquals(listOf("articles"), bbc.capabilities)
        assertEquals(listOf(NewsChannelConfig("solo", "solo", "https://s.example/rss")), solo.channels)
        assertTrue(dyn.dynamicChannels && dyn.requiresMesh && dyn.channels.isEmpty())
        assertEquals("https://r.example/feed", dyn.base)
        assertEquals("https://r.example/c.json", dyn.channelsUrl)
        assertEquals("bbc", NewsSourcesConfig.parseDefaultSource(json))
    }

    @Test
    fun dynamicChannelsResolveRelativeFeedsAgainstTheOrigin() {
        val json = """{"base":"https://r.example/feed","counts":{"total":3},"channels":[
{"id":"gh","title":"GH","path":"Cloud-Infra/CICD/GH","feed":"/feed/c/gh.atom"},{"id":"root","category":"Apps"},{"title":"no id"}]}"""
        val result = DynamicChannels.parseResult(json, "https://other.example")
        assertEquals(3, result.totalCount)
        assertEquals(
            NewsChannelConfig("gh", "GH", "https://r.example/feed/c/gh.atom", "Cloud-Infra/CICD", "Cloud-Infra/CICD/GH"),
            result.channels[0],
        )
        assertEquals(NewsChannelConfig("root", "root", "https://r.example/feed/root", "Apps", null), result.channels[1])
        assertEquals(2, result.channels.size)
        assertEquals("x", DynamicChannels.parse("""[{"name":"x"}]""", "https://b.example").single().id)
        assertTrue(DynamicChannels.parse("garbage", "b").isEmpty())
    }

    @Test
    fun mediaAndEventCalendars() {
        val source = MediaConfig.asSource("""{"channels":[{"id":"a","label":"A","channel_id":"UC1"},{"id":"nochannel"}]}""")
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=UC1", source.channels.single().url)
        val calendars = EventCalendars.parse(
            """{"defaults":{"refresh_hours":6},"calendars":[{"id":"c","name":"C","url":"u","category":"k","color":"#000000","enabled":true},{"id":"d","refresh_hours":1}]}""",
        )
        assertEquals(EventCalendarConfig("c", "C", "u", "k", "#000000", true, 6), calendars[0])
        assertEquals(EventCalendarConfig("d", "d", "", "", "#888888", false, 1), calendars[1])
    }
}
