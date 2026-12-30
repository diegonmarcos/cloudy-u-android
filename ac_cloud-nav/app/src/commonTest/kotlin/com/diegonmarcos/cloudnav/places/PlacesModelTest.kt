package com.diegonmarcos.cloudnav.places

import com.diegonmarcos.cloudnav.PlaceCategory
import com.diegonmarcos.cloudnav.PoiField
import com.diegonmarcos.cloudnav.SearchScope
import com.diegonmarcos.cloudnav.maps.SearchHit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Every action of the Places page as the old fragment had it: scope, search, category, list, pin, card links. */
class PlacesModelTest {
    private val scopes = listOf(SearchScope("city", "City", "C", 25.0), SearchScope("world", "World", "W", 0.0))
    private val cat = PlaceCategory("bars", "Bars", "bar", "amenity=bar", "B")
    private val notices = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private var answer = listOf(SearchHit("Berlin", "Germany", 52.5, 13.4, "city"))

    private val finder = object : PlaceFinder {
        override suspend fun search(query: String, lat: Double, lon: Double, radiusKm: Double): List<SearchHit> {
            asked += "$query $lat $lon $radiusKm"
            return answer
        }
        override suspend fun poi(tagQuery: String, bounds: DoubleArray): List<SearchHit> {
            asked += "$tagQuery ${bounds.joinToString(",")}"
            return answer
        }
    }

    private class FakeMap : PlaceMap {
        var box: DoubleArray? = null
        var pins = emptyList<SearchHit>()
        var kind: PinKind? = null
        var centred: Pair<Double, Double>? = null
        override fun myLatLon(): Pair<Double, Double>? = null
        override fun centerTarget() = 50.5 to 10.5
        override fun visibleBounds() = box
        override fun show(hits: List<SearchHit>, kind: PinKind) { pins = hits; this.kind = kind }
        override fun recenter(lat: Double, lon: Double, zoom: Double) { centred = lat to lon }
    }

    private val map = FakeMap()
    private val model = PlacesModel(scopes, listOf(cat), emptyList(), "city", finder, CoroutineScope(Dispatchers.Unconfined)) { notices += it }
        .also { it.map = map }

    @Test fun searchUsesTheScopeThenListsAndOpens() {
        model.search(" ")
        assertEquals(PlacesSheet.HIDDEN, model.sheet)
        model.query = "ber"
        model.search()
        model.choose(scopes[1])
        model.search()
        assertEquals(listOf("ber 50.5 10.5 25.0", "ber 50.5 10.5 0.0"), asked)
        assertEquals("\"ber\"", model.label)
        assertEquals(PinKind.RESULT, map.kind)
        assertEquals(PlacesSheet.COLLAPSED, model.sheet)
        model.toggleSheet()
        assertEquals(PlacesSheet.EXPANDED, model.sheet)
        model.pick(model.hits[0])
        assertEquals(52.5 to 13.4, map.centred)
        assertEquals("Berlin", model.detail?.title)
        model.closeSheet()
        assertEquals(PlacesSheet.HIDDEN, model.sheet)
        model.detail = null
        model.pinClicked("7")
        assertNull(model.detail)
        model.pinClicked("0")
        assertEquals("Berlin", model.detail?.title)
    }

    @Test fun categoryNeedsTheMapThenPinsTheView() {
        model.searchCategory(cat)
        assertEquals("Map still loading…", notices.last())
        map.box = doubleArrayOf(1.0, 2.0, 3.0, 4.0)
        model.searchCategory(cat)
        assertEquals("amenity=bar 1.0,2.0,3.0,4.0", asked.single())
        assertEquals("Bars", model.label)
        assertEquals(PinKind.PLACE, map.kind)
        answer = emptyList()
        model.searchCategory(cat)
        assertEquals("No Bars in view — zoom/pan and retry", notices.last())
        model.search("zz")
        assertEquals("No match for \"zz\"", notices.last())
    }

    @Test fun detailRowsOpenByKind() {
        fun action(kind: String, value: String) =
            PlaceDetailLogic.actionOf(PlaceDetailRow(PoiField("t", emptyList(), "T", "", kind), "t", value))
        assertEquals(PlaceAction.URL to "https://a.example", action("url", "a.example"))
        assertEquals(PlaceAction.PHONE to "+1 2", action("phone", "+1 2"))
        assertEquals(PlaceAction.EMAIL to "a@example.org", action("email", "a@example.org"))
        assertNull(action("text", "24/7"))
    }
}
