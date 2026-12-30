package com.diegonmarcos.cloudnav.tracker

import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import com.diegonmarcos.cloudnav.maps.TlKind
import com.diegonmarcos.cloudnav.maps.TlSegment
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** The fleet door's contract v1: exact field names the readers (Boards ME, MyHealth, MyTrips) parse. */
class DayJsonContractTest {
    private val zone = TimeZone.UTC
    private val d = LocalDate(2026, 10, 20)
    private fun at(h: Int, m: Int = 0) = d.atTime(h, m).toInstant(zone).toEpochMilliseconds()
    private val store = listOf(
        TlSegment(TlKind.SLEEP, at(0) - 4 * 3_600_000L, at(8), 40.0, -3.0, "Home", 0, 0.0, "fix", null, "Madrid", "Spain"),
        TlSegment(TlKind.MOVE, at(8), at(9), null, null, null, 700, 500.0, null),
        TlSegment(TlKind.STOP, at(9), at(20), 40.1, -3.1, "Work", 0, 0.0, "fix", null, "Madrid", "Spain"),
    )

    private fun JsonElement.at(k: String): JsonElement = jsonObject.getValue(k)
    private fun JsonElement.str(k: String) = at(k).jsonPrimitive.content
    private fun JsonElement.num(k: String) = at(k).jsonPrimitive.long

    @Test fun `segments v1 shape`() {
        val day = DayTimeline.build(store, at(0), at(0) + 24 * 3_600_000L)
        val j = DayJson.segments(day, at(0), at(0) + 24 * 3_600_000L)
        assertEquals("1", j.str("version")); assertEquals(at(0), j.num("from"))
        val segs = j.at("segments").jsonArray
        assertEquals(day.size, segs.size)
        val stay = segs[0]
        for (k in listOf("type", "kind", "start", "end", "confirmed", "missing", "location")) assertTrue(k in stay.jsonObject, k)
        assertEquals("stay", stay.str("type")); assertEquals("sleep", stay.str("kind"))
        for (k in listOf("lat", "lon", "name", "street", "postcode", "neighborhood", "city", "state", "country", "address")) assertTrue(k in stay.at("location").jsonObject, k)
        val move = segs[1]
        for (k in listOf("type", "start", "end", "distance_m", "steps", "avg_speed_mps", "moving_ms", "mode", "from", "to")) assertTrue(k in move.jsonObject, k)
        assertEquals("move", move.str("type")); assertEquals("walk", move.str("mode")); assertEquals(500L, move.num("distance_m"))
        // gapless on the wire too
        var cursor = at(0)
        for (s in segs) { assertEquals(cursor, s.num("start")); cursor = s.num("end") }
        assertEquals(at(0) + 24 * 3_600_000L, cursor)
        assertEquals(JsonNull, DayJson.segment(DaySeg.Stay(1, 2, StayKind.IDLE, null)).getValue("location"))
    }

    @Test fun `daily v1 shape`() {
        val j = DayJson.daily(Aggregates.perDay(store, listOf(d), at(23, 59), zone))
        assertEquals("1", j.str("version"))
        val day = j.at("days").jsonArray[0]
        for (k in listOf("date", "sleep_ms", "sleep_h", "sleep_city", "walk_m", "run_m", "vehicle_m", "by_mode", "visits")) assertTrue(k in day.jsonObject, k)
        assertEquals("2026-10-20", day.str("date")); assertEquals("Madrid", day.str("sleep_city"))
        assertEquals(500L, day.num("walk_m")); assertEquals(12.0, day.at("sleep_h").jsonPrimitive.double, 0.0)
        assertTrue(day.at("vehicle_m").jsonObject.isEmpty())
        assertEquals(500L, day.at("by_mode").at("walk").num("distance_m"))
    }
}
