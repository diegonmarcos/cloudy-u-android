package com.diegonmarcos.superapp.news.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RssParserTest {
    @Test
    fun rss2ItemCarriesEveryField() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Feed</title>
<image><url>https://feed.example/logo.png</url></image>
<!-- a comment -->
<item><title><![CDATA[Rates &amp; <b>bonds</b>]]></title><link>https://www.paper.example/a?x=1&amp;y=2</link>
<pubDate>Mon, 10 Aug 2026 13:19:39 GMT</pubDate>
<media:thumbnail width="100" height="50" url="https://img.example/small.jpg"/>
<media:thumbnail width="200" height="100" url="//img.example/big.jpg"/>
</item>
<item><title>No link</title></item>
</channel></rss>"""
        val a = RssParser.parse(xml).single()
        assertEquals("Rates & bonds", a.title)
        assertEquals("https://www.paper.example/a?x=1&y=2", a.url)
        assertEquals("20260810T131939Z", a.seendate)
        assertEquals("paper.example", a.domain)
        assertEquals("https://img.example/big.jpg", a.socialimage)
        assertEquals("https://feed.example/logo.png", a.sourceImage)
        assertNull(a.tone)
        assertNull(a.videoId)
    }

    @Test
    fun rdfAndAtomAndYouTubeShapes() {
        val rdf = """<rdf:RDF xmlns:rdf="r" xmlns:dc="d"><channel><image rdf:resource="https://dw.example/logo.gif"/></channel>
<item><title>Item</title><link>https://dw.example/1</link><dc:date>2026-08-10T15:07:00+02:00</dc:date>
<description>&lt;img src="https://dw.example/p.jpg"&gt; text</description></item></rdf:RDF>"""
        val a = RssParser.parse(rdf).single()
        assertEquals("20260810T130700Z", a.seendate)
        assertEquals("https://dw.example/logo.gif", a.sourceImage)
        assertEquals("https://dw.example/p.jpg", a.socialimage)

        val atom = """<feed xmlns:yt="y" xmlns:media="m"><entry><yt:videoId>abc123</yt:videoId><title>Video &#x1F600;</title>
<link rel="alternate" href="https://www.youtube.com/watch?v=abc123"/><published>2026-01-02T03:04:05Z</published>
<media:group><media:content url="https://youtube.com/v/abc123" type="application/x-shockwave-flash"/>
<media:thumbnail url="https://i.ytimg.com/vi/abc123/hq.jpg" width="480" height="360"/></media:group></entry></feed>"""
        val v = RssParser.parse(atom).single()
        assertEquals("abc123", v.videoId)
        assertEquals("Video 😀", v.title)
        assertEquals("https://i.ytimg.com/vi/abc123/hq.jpg", v.thumbnail)
        assertEquals("https://i.ytimg.com/vi/abc123/hq.jpg", v.socialimage)
        assertEquals("youtube.com", v.domain)
        assertEquals("20260102T030405Z", v.seendate)
    }

    @Test
    fun googleNewsPublisherSplitsOffAndABrokenDocumentKeepsWhatItRead() {
        val xml = """<rss><channel><item><title>Headline - The Paper</title><link>https://news.google.com/x</link></item>
<item><title>Cut"""
        val a = RssParser.parse(xml).single()
        assertEquals("Headline", a.title)
        assertEquals("The Paper", a.domain)
        assertTrue(RssParser.parse("not xml").isEmpty())
        assertTrue(RssParser.parse("").isEmpty())
    }
}
