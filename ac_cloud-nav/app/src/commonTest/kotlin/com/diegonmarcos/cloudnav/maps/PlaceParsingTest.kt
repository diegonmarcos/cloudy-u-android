package com.diegonmarcos.cloudnav.maps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The place providers' answers and the search cache's stored form, read the same way on the phone and in the browser. */
class PlaceParsingTest {
    @Test fun `nominatim and photon searches become the same hits`() {
        val n = PlaceParsing.search("nominatim_public", """[{"display_name":"Cafe Uno, Main St, Testville","lat":"40.5","lon":"-3.5","type":"cafe"},{"lat":"x","lon":"1"}]""").single()
        assertEquals(SearchHit("Cafe Uno", "Main St, Testville", 40.5, -3.5, "cafe"), n)
        val p = PlaceParsing.search("photon_public", """{"features":[{"geometry":{"coordinates":[-3.5,40.5]},"properties":{"name":"Cafe Uno","city":"Testville","country":"Testland","osm_value":"cafe"}}]}""").single()
        assertEquals(SearchHit("Cafe Uno", "Testville, Testland", 40.5, -3.5, "cafe"), p)
        assertTrue(PlaceParsing.search("unknown", "[]").isEmpty())
        assertTrue(PlaceParsing.search("nominatim_public", "not json").isEmpty())
    }

    @Test fun `overpass nodes and way centres keep every tag`() {
        val hits = PlaceParsing.overpass("""{"elements":[{"lat":1.0,"lon":2.0,"tags":{"name":"A","amenity":"bar","phone":"1"}},{"center":{"lat":3.0,"lon":4.0},"tags":{"shop":"books","cuisine":"c","addr:street":"S"}}]}""")
        assertEquals(SearchHit("A", null, 1.0, 2.0, "bar", mapOf("name" to "A", "amenity" to "bar", "phone" to "1")), hits[0])
        assertEquals("(unnamed)", hits[1].title); assertEquals("c · S", hits[1].subtitle); assertEquals(3.0, hits[1].lat); assertEquals("books", hits[1].type)
        assertEquals(hits, PlaceParsing.hitsFromJson(PlaceParsing.hitsToJson(hits)))
    }

    @Test fun `reverse geocode answers`() {
        val body = """{"display_name":"D","address":{"suburb":"S","village":"V","country":"C"}}"""
        assertEquals(ReverseResult("D", "S", "V", "C"), PlaceParsing.reverse("nominatim_public", body))
        assertEquals(ReverseResult("D", "S", null, "C"), PlaceParsing.reverse("locationiq", body))
        assertNull(PlaceParsing.reverse("photon_public", """{"features":[]}"""))
    }

    @Test fun `cache keys and form encoding match the stored ones`() {
        assertEquals("fwd:bars@1.2,-3.5|r5", PlaceParsing.cacheKeyForward(" Bars ", 1.23, -3.46, 5.0))
        assertEquals("poi:amenity=bar@1.23,2.0,3.0,4.0", PlaceParsing.cacheKeyPoi("amenity=bar", 1.234, 2.0, 3.0, 4.0))
        assertEquals("a+b%26c%3D%C3%A9.-*_%7E", formEncode("a b&c=é.-*_~"))
    }
}
