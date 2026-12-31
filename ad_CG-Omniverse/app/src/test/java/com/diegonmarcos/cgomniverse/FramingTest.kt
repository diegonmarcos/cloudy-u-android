package com.diegonmarcos.cgomniverse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A third-party site that refuses the frame opens in the tab; everything else, and our own worlds, stay framed. */
class FramingTest {
    private fun world(url: String, extra: String = "") = Store.parse("""{"entries":[{"id":"w","url":"$url"$extra}]}""").single()

    @Test fun theHeadersDecide() {
        listOf("DENY" to "", "SAMEORIGIN" to "", "" to "frame-ancestors 'self'", "" to "default-src *; frame-ancestors 'none'")
            .forEach { (xfo, csp) -> assertTrue("$xfo|$csp", Framing.refuses(xfo, csp)) }
        listOf("" to "", "" to "default-src 'self'", "SAMEORIGIN" to "frame-ancestors *", "" to "frame-ancestors https:")
            .forEach { (xfo, csp) -> assertFalse("$xfo|$csp", Framing.refuses(xfo, csp)) }
    }

    @Test fun framableStaysFramedAndUnframableNavigates() {
        val flagged = world("https://a.example/", ""","framable":false""")
        assertFalse(Framing.unframable(world("https://a.example/"), own = false))
        assertTrue(Framing.unframable(flagged, own = false))
        assertTrue(Framing.unframable(world("https://a.example/"), own = false, refused = true))
        assertFalse(Framing.unframable(flagged, own = true, refused = true))
    }

    @Test fun theListKeepsTheFlag() {
        val list = GalaxyList.parse("""{"worlds":[{"id":"a","group":"favs","url":"https://a.example/","framable":false}]}""")
        assertEquals(list, GalaxyList.parse(GalaxyList.encode(list)))
        assertFalse(GalaxyList.catalogue(emptyList(), list).single().framable)
    }
}
