package com.diegonmarcos.cloudnav.routes

import com.diegonmarcos.cloudnav.CockpitMode
import com.diegonmarcos.cloudnav.maps.SearchHit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Every value the old Navigation fragment put on the panel, the banner and the background card. */
class NavigationModelTest {
    private fun mode(id: String, speed: String, alt: String) =
        CockpitMode(id, id.uppercase(), "E", 0, "dark", 17.0, 0.0, true, speed, alt, listOf("speed"))

    private val notices = mutableListOf<String>()
    private val published = mutableListOf<NavLines>()
    private var answer = listOf(SearchHit("Berlin", null, 0.0, 0.01, null))

    private val platform = object : NavPlatform {
        var stored: String? = "air"
        override suspend fun search(query: String, lat: Double, lon: Double) = answer
        override fun arrival(minutes: Double) = "${minutes.toInt()} min"
        override fun savedMode() = stored
        override fun saveMode(id: String) { stored = id }
        override fun publish(lines: NavLines) { published.add(lines) }
    }

    private class FakeMap : NavMap {
        var applied: String? = null
        var destination: Pair<Double, Double>? = null
        override fun centerTarget(): Pair<Double, Double>? = null
        override fun applyMode(mode: CockpitMode) { applied = mode.id }
        override fun showDestination(lat: Double, lon: Double) { destination = lat to lon }
    }

    private val map = FakeMap()
    private val model = NavigationModel(listOf(mode("car", "kmh", "m"), mode("air", "kn", "ft")), "car", 1, platform,
        CoroutineScope(Dispatchers.Unconfined)) { notices += it }.also { it.map = map }

    @Test fun fixesFeedEveryGaugeAndTheSavedModeIsRestored() {
        assertEquals("air", model.mode.id)
        model.switchMode(model.modes[0])
        assertEquals("car", map.applied)
        assertEquals("car", platform.stored)
        model.onFix(NavFix(0.0, 0.0, 10.0, 5.0, 100.0))
        assertEquals(36.0, model.feed.speed)
        assertEquals("36 km/h", model.feed.metrics["avg"]?.line1)
        assertEquals("005°", model.feed.metrics["track"]?.line1)
        assertEquals("0.0000°N", model.feed.metrics["position"]?.line1)
        assertEquals("0.0000°E", model.feed.metrics["position"]?.line2)
        assertEquals(100.0, model.feed.altitude)
        model.onFix(NavFix(0.0, -0.001, 10.0, null, 111.0))
        assertEquals("+10%", model.feed.metrics["grade"]?.line1)
        assertEquals("0.0010°W", model.feed.metrics["position"]?.line2)
        assertNull(model.feed.metrics["dist"])
        model.hasBarometer = true
        model.onFix(NavFix(0.0, 0.0, null, null, 500.0))
        assertEquals(111.0, model.feed.altitude)
        model.onBaro(20.0, 1.5)
        assertEquals(20.0, model.feed.altitude)
        assertEquals(1.5, model.feed.verticalMps)
    }

    @Test fun aDestinationAddsBannerDistanceEtaAndCard() {
        answer = emptyList()
        model.setDestination("zz")
        assertEquals("No match for \"zz\"", notices.single())
        assertEquals("Set a destination", model.maneuver)
        answer = listOf(SearchHit("Berlin", null, 0.0, 0.01, null))
        model.setDestination("ber")
        assertEquals("Berlin", model.query)
        assertEquals("Head to Berlin", model.maneuver)
        assertEquals("E AIR · follow the route", model.maneuverSub)
        assertEquals(0.0 to 0.01, map.destination)
        assertEquals(NavLines("Berlin", "Head to Berlin", "E AIR · follow the route", "", "", "E AIR"), published.last())
        model.onFix(NavFix(0.0, 0.0, 10.0, null, null))
        assertEquals("1.1 km", model.feed.metrics["dist"]?.line1)
        assertEquals("1 min", model.feed.metrics["eta"]?.line1)
        assertEquals("1.1 km", published.last().distance)
    }
}
