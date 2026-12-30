package com.diegonmarcos.cloudnews

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the Media tab in Compose keeps every part, chip, badge and rule of media-ui.js / media-core.js. */
class MediaTabParityTest {
    private val page = listOf("news.html", "media-ui.js", "media-core.js").joinToString("") { File("src/main/assets/$it").readText() }
    private val screen = File("src/commonMain/kotlin/com/diegonmarcos/cloudnews/MediaScreen.kt").readText()
    private val xml = File("../tests/fixtures/videos.xml").readText()
    private val declared = File("../data/media.json").readText()
    private val channel = MediaChannel("3b", "3B1B", channelId = "UCYO_jab_esuFRV4b17AJtAw", category = "Math")

    @Test fun `every word of the page's tab is in the shared text`() {
        val words = listOf(MediaText.REFRESH, MediaText.RETRY, MediaText.LOADING, MediaText.EMPTY, MediaText.LIVE, MediaText.NO_CHANNEL) + MediaText.CHIP_LABELS.values
        words.forEach { assertTrue("the page has no \"$it\"", page.contains(it)) }
        assertTrue(page.contains("channels could not be read") && screen.contains("channels could not be read"))
    }

    @Test fun `every part of a card and of the tab has its place in the screen`() {
        listOf(
            "MediaText.TITLE", "MediaText.REFRESH", "MediaText.RETRY", "PullToRefreshBox", "mediaChips(", "filterVideos(", "VideoPicture", "thumbMax(",
            "formatDuration(", "MediaText.LIVE", "Avatar(", "v.title", "formatViews(", "videoAge(", "host.play(", "host.resumeSec(", "host.playerMode(",
            "host.openExternal(", "state.errors", "parseStats(", "offered",
        ).forEach { assertTrue("the screen has no $it", screen.contains(it)) }
    }

    @Test fun `the declaration parses as the page reads it`() {
        val d = parseMedia(declared)
        assertEquals(8, d.channels.size)
        assertEquals(listOf("all", "shorts", "live", "category", "channel"), d.chips)
        assertTrue(d.errors.isEmpty())
        d.channels.forEach { assertTrue(it.id, feedUrl(it).startsWith("https://www.youtube.com/feeds/videos.xml?channel_id=UC")) }
        val bad = parseMedia("""{"channels":[{"id":"a","channel_id":"short"},{"id":"b"},{"id":"c","handle":"@ok_name"},{"id":"c","handle":"@dup"}]}""")
        assertEquals(1, bad.channels.size)
        assertEquals(3, bad.errors.size)
    }

    @Test fun `the fixture feed parses, merges and formats`() {
        val v = parseVideos(xml, channel).associateBy { it.id }
        assertEquals(4, v.size)
        assertEquals("Older video & its title", v.getValue("aaaaaaaaaa1").title)
        assertEquals(2_500_000L, v.getValue("bbbbbbbbbb2").views)
        assertEquals("https://i2.ytimg.com/vi/bbbbbbbbbb2/hqdefault.jpg", v.getValue("bbbbbbbbbb2").thumb)
        assertTrue(v.getValue("cccccccccc3").isShort)
        val merged = mergeVideos(parseVideos(xml, channel) + parseVideos(xml, channel.copy(id = "other")))
        assertEquals(listOf("bbbbbbbbbb2", "cccccccccc3", "dddddddddd4", "aaaaaaaaaa1"), merged.map { it.id })
        val stats = parseStats(File("../tests/fixtures/videos-api.json").readText())
        val e = enrich(merged, stats).associateBy { it.id }
        assertEquals(3723L, e.getValue("bbbbbbbbbb2").durationSec)
        assertTrue(e.getValue("dddddddddd4").isLive)
        assertEquals("1:02:03", formatDuration(3723))
        assertEquals(listOf("999 views", "1.2K views", "2.6M views", "12K views"), listOf(999L, 1200L, 2_600_000L, 12_900L).map(::formatViews))
        assertEquals("2 weeks ago", videoAge(1L, 1L + 15L * 86_400_000))
        assertEquals("https://www.youtube-nocookie.com/embed/bbbbbbbbbb2?autoplay=1&playsinline=1&start=9", embedUrl("bbbbbbbbbb2", 9))
    }

    @Test fun `chips follow the declared order and filter`() {
        val videos = parseVideos(xml, channel)
        val chips = mediaChips(listOf("all", "shorts", "live", "category", "channel"), listOf(channel), videos)
        assertEquals(listOf("all", "shorts", "cat:Math", "ch:3b"), chips.map { it.id })
        assertEquals(1, filterVideos(videos, chips[1], listOf(channel)).size)
        assertEquals(4, filterVideos(videos, chips[2], listOf(channel)).size)
    }

    @Test fun `one failing channel does not empty the others, and an empty feed is a failure`() = runBlocking {
        val channels = parseMedia(declared).channels
        val one = loadMediaFeed(channels, { if (channels[0].channelId in it) error("boom") else xml }, { null }, { _, _ -> })
        assertEquals(listOf(channels[0].id to "boom"), one.errors)
        assertTrue(one.videos.isNotEmpty())
        val none = loadMediaFeed(channels, { "<html>consent</html>" }, { null }, { _, _ -> })
        assertTrue(feedFailure(channels, none).startsWith("8 source(s) declared, 0 videos"))
        val handle = mutableMapOf<String, String>()
        val page = File("../tests/fixtures/handle-page.html").readText()
        val res = loadMediaFeed(listOf(MediaChannel("h", "H", handle = "@3blue1brown")), { if ("/@" in it) page else xml }, handle::get, handle::set)
        assertEquals("UCYO_jab_esuFRV4b17AJtAw", handle.values.single())
        assertEquals(4, res.videos.size)
    }
}
