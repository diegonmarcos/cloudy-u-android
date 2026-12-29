package com.diegonmarcos.superapp.boards.mobility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #2093 trip timetables From → To: the MOTIS plan request and its answer. Robolectric for the platform org.json. */
@RunWith(RobolectricTestRunner::class)
class TripPlan2093Test {

    private fun leg(mode: String, line: String, agency: String) = """{"mode":"$mode","displayName":"$line","agencyName":"$agency"}"""
    private fun trip(start: String, end: String, secs: Int, transfers: Int, vararg legs: String) =
        """{"startTime":"$start","endTime":"$end","duration":$secs,"transfers":$transfers,"legs":[${legs.joinToString(",")}]}"""

    @Test fun `the request names both places, the bus modes and the stop radius`() = assertEquals(
        "https://h/motis-api/api/v6/plan?fromPlace=6.927100,79.861200&toPlace=6.871000,79.889000&radius=1000&numItineraries=5&transitModes=BUS,COACH",
        Transit.planUrl("https://h/motis-api/", 6.9271, 79.8612, 6.871, 79.889))

    @Test fun `departure, arrival, duration, line, operator and changes, by departure, walking legs aside`() {
        val walk = """{"mode":"WALK"}"""
        val body = """{"itineraries":[
            ${trip("2026-12-29T10:30:00Z", "2026-12-29T11:00:00Z", 1800, 0, walk, leg("BUS", "17", "LMT"))},
            ${trip("2026-12-29T09:00:00Z", "2026-12-29T09:50:00Z", 3000, 1, leg("BUS", "2", "LMT"), walk, leg("COACH", "9", ""), walk)}]}"""
        val out = Transit.parsePlan(body)!!
        assertEquals(listOf(50, 30), out.map { it.durationMin })
        assertEquals(listOf(1, 0), out.map { it.changes })
        assertEquals(listOf("2 · LMT", "9"), out.first().lines)
        assertEquals(30 * 60_000L, out.last().arrMs - out.last().depMs)
    }

    @Test fun `a walk-only or other-mode connection is not a bus trip`() {
        val body = """{"itineraries":[
            ${trip("2026-12-29T10:00:00Z", "2026-12-29T11:00:00Z", 3600, 0, """{"mode":"WALK"}""")},
            ${trip("2026-12-29T10:00:00Z", "2026-12-29T11:00:00Z", 3600, 0, leg("REGIONAL_RAIL", "R1", "x"))}]}"""
        assertEquals(emptyList<Transit.Trip>(), Transit.parsePlan(body))
    }

    @Test fun `an answer that is not a plan is null, not an empty timetable`() {
        assertNull(Transit.parsePlan("<html>")); assertNull(Transit.parsePlan("{}")); assertNull(Transit.parsePlan(null))
    }
}
