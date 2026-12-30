package com.diegonmarcos.cloudnav.maps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The declared travel modes, the great-circle estimate and Valhalla's request and answer. */
class RouteEngineTest {
    private val car = RouteMode("car", "car", "", "valhalla", "auto", 50.0, false)
    private val stops = listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(0.0, 1.0))

    @Test fun `modes take their declared fields and the defaults`() {
        assertEquals(car, RouteEngine.modes("""[{"id":"car"}]""").single())
        val boat = RouteEngine.modes("""[{"id":"boat","label":"Boat","engine":"geodesic","avg_speed_kmh":30,"estimated":true}]""").single()
        assertEquals("Boat", boat.label); assertEquals(30.0, boat.avgSpeedKmh); assertTrue(boat.estimated)
        assertTrue(RouteEngine.modes("x").isEmpty())
    }

    @Test fun `geodesic is the great circle at the mode's speed`() {
        val r = RouteEngine.geodesic(car, stops)
        assertEquals(111.19, r.distanceKm, 0.01); assertEquals(r.distanceKm / 50.0 * 3600.0, r.durationSec, 1e-6); assertTrue(r.estimated)
    }

    @Test fun `valhalla request and answer`() {
        assertTrue(RouteEngine.valhallaUrl("https://v/route", car, stops).startsWith("https://v/route?json=%7B%22locations%22"))
        val r = RouteEngine.valhalla(car, stops, """{"trip":{"summary":{"length":2.5,"time":120},"legs":[{"shape":"????"}]}}""")!!
        assertEquals(2.5, r.distanceKm); assertEquals(120.0, r.durationSec); assertEquals(2, r.geometry.size)
        assertNull(RouteEngine.valhalla(car, stops, """{"error":"x"}"""))
    }
}
