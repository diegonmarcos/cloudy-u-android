package com.diegonmarcos.cloudnav.routes

import com.diegonmarcos.cloudnav.maps.ReverseResult
import com.diegonmarcos.cloudnav.maps.RouteMode
import com.diegonmarcos.cloudnav.maps.RouteResult
import com.diegonmarcos.cloudnav.maps.SearchHit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every action of the Routes page as the old fragment had it: add, long press, rename, move, remove, mode, compare. */
class RoutesModelTest {
    private val modes = listOf(
        RouteMode("walking", "Walk", "W", "valhalla", "pedestrian", 5.0, false),
        RouteMode("bus", "Bus", "B", "valhalla", "bus", 20.0, true),
    )
    private val notices = mutableListOf<String>()
    private var answer = listOf(SearchHit("Berlin", null, 52.5, 13.4, null))

    private val places = object : RoutePlaces {
        override suspend fun search(query: String, lat: Double, lon: Double): List<SearchHit> = answer
        override suspend fun reverse(lat: Double, lon: Double) = ReverseResult("Gate, Mitte", null, null, null)
        override suspend fun route(mode: RouteMode, stops: List<DoubleArray>) =
            RouteResult(2.5, 3900.0, stops, mode.estimated)
    }

    private class FakeMap : RouteMap {
        var shownPins = emptyList<Pair<Double, Double>>()
        var line: List<DoubleArray>? = null
        override fun myLatLon() = 50.0 to 10.0
        override fun centerTarget() = 50.0 to 10.0
        override fun setPins(points: List<Pair<Double, Double>>) { shownPins = points }
        override fun fitTo(points: List<Pair<Double, Double>>) {}
        override fun setRoute(geometry: List<DoubleArray>) { line = geometry }
        override fun clearRoute() { line = null }
    }

    private val map = FakeMap()
    private val model = RoutesModel(modes, "walking", 1, places, CoroutineScope(Dispatchers.Unconfined)) { notices += it }
        .also { it.map = map }

    @Test fun addRenameMoveRemove() {
        model.query = "ber"
        model.addDestination("ber")
        assertEquals(listOf(RouteStops.YOUR_LOCATION, "Berlin"), model.stops.map { it.label })
        assertEquals("", model.query)
        assertEquals("W 2.5 km · 1 h 5 min", model.summary)
        assertEquals(2, map.line?.size)
        model.choose("bus")
        assertEquals("B 2.5 km · 1 h 5 min  (est.)", model.summary)
        model.act(1, StopAction.UP)
        assertEquals("Berlin", model.stops[0].label)
        model.act(0, StopAction.DOWN)
        model.act(1, StopAction.RENAME)
        assertEquals(1, model.renaming)
        answer = listOf(SearchHit("Bonn", null, 50.7, 7.1, null))
        model.rename(1, "bonn")
        assertNull(model.renaming)
        assertEquals("Bonn", model.stops[1].label)
        model.act(1, StopAction.REMOVE)
        assertEquals(1, model.stops.size)
        assertNull(map.line)
        assertEquals("Add a destination to see the route", model.summary)
    }

    @Test fun longPressMarksAndNamesTheStop() {
        model.addFromMap(52.0, 13.0)
        assertEquals("Gate", model.stops.last().label)
        assertEquals(listOf(52.0 to 13.0), map.shownPins)
        assertEquals("Marked — tracing route…", notices.single())
    }

    @Test fun compareAsksForADestinationThenShowsEveryMode() {
        model.openStats()
        assertTrue(model.statsOpen)
        assertTrue(model.statsNote!!.startsWith("Add at least one destination"))
        answer = emptyList()
        model.addDestination("zz")
        assertEquals("No match for \"zz\"", notices.last())
        model.addFromMap(52.0, 13.0)
        model.openStats()
        assertNull(model.statsNote)
        assertEquals("2.5 km · 1 h 5 min", model.stats["walking"])
        assertEquals("2.5 km · 1 h 5 min (est.)", model.stats["bus"])
    }
}
