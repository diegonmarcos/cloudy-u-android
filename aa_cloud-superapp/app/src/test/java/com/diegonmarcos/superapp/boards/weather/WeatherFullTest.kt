package com.diegonmarcos.superapp.boards.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * #2033 point 5: the Weather board's model keeps EVERY field the source answers. The body is a recorded MET Norway
 * locationforecast/2.0/complete answer (Oslo, 2026-12-02, 87 steps); the expected key sets are read from the JSON itself,
 * independently of the parser, so a key the parser drops turns this red.
 */
class WeatherFullTest {
    private val body = WeatherFullTest::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val now = Instant.parse("2026-12-02T16:30:00Z")
    private val zone = ZoneId.of("Europe/Oslo")
    private val full get() = WeatherFull.parse(body, now, zone)!!

    private val json = JSONObject(body)
    private val ts = json.getJSONObject("properties").getJSONArray("timeseries")
    private fun keysOf(path: (JSONObject) -> JSONObject?): Set<String> =
        (0 until ts.length()).flatMap { i -> path(ts.getJSONObject(i).getJSONObject("data"))?.keys()?.asSequence()?.toList().orEmpty() }.toSet()

    @Test fun `every instant key of the answer is kept`() {
        val want = keysOf { it.optJSONObject("instant")?.optJSONObject("details") }
        assertTrue(want.size >= 15)
        assertEquals(want, full.instantKeys.toSet())
        assertTrue("apparent temperature (feels like) is read", "apparent_air_temperature" in full.instantKeys)
    }

    @Test fun `every block detail and summary key is kept`() {
        for (b in WeatherFull.BLOCKS) {
            assertEquals(b, keysOf { it.optJSONObject(b)?.optJSONObject("details") }, full.blockKeys[b].orEmpty().toSet())
            assertEquals(b, keysOf { it.optJSONObject(b)?.optJSONObject("summary") }, full.summaryKeys[b].orEmpty().toSet())
        }
        assertTrue("symbol_confidence" in full.summaryKeys["next_12_hours"].orEmpty())
    }

    @Test fun `every step, every unit, the meta and the geometry are kept`() {
        val f = full
        assertEquals(ts.length(), f.steps.size)
        val units = json.getJSONObject("properties").getJSONObject("meta").getJSONObject("units")
        assertEquals(units.keys().asSequence().toSet(), f.units.keys)
        assertEquals("2026-12-02T16:29:25Z", f.updatedAt)
        assertNotNull(f.lat); assertNotNull(f.lon)
    }

    @Test fun `now is the current hour, hourly reaches 48 h, daily covers every date`() {
        val f = full
        assertEquals(Instant.parse("2026-12-02T16:00:00Z").toEpochMilli(), f.now!!.epochMs)
        assertTrue(f.hourly.isNotEmpty())
        assertTrue(f.hourly.all { it.epochMs < Instant.parse("2026-12-02T16:00:00Z").toEpochMilli() + 48 * 3_600_000L })
        assertTrue("hourly steps", f.hourly.size >= 40)
        val dates = f.steps.map { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() }.toSet()
        assertEquals(dates, f.daily.map { it.date }.toSet())
        assertTrue(f.daily.all { it.minC != null && it.maxC != null && it.minC!! <= it.maxC!! })
    }

    @Test fun `fields the answer lacks are named, nothing is invented`() {
        val missing = full.missing.map { it.second }
        assertEquals(listOf("visibility", "air_quality_index"), missing)
        // a body without the apparent temperature names feels-like as missing (mutation of the fixture)
        val stripped = body.replace(Regex("\"apparent_air_temperature\":[-0-9.]+,?"), "")
        val g = WeatherFull.parse(stripped, now, zone)!!
        assertTrue("apparent_air_temperature" in g.missing.map { it.second })
    }

    @Test fun `a body without a timeseries is refused`() {
        assertNull(WeatherFull.parse("""{"properties":{"timeseries":[]}}""", now, zone))
        assertNull(WeatherFull.parse("not json", now, zone))
        assertNull(WeatherFull.parse(null, now, zone))
    }

    @Test fun `values carry the source units`() {
        assertEquals("8.2°C", WeatherFull.value("air_temperature", 8.2, full.units))
        assertEquals("263° W", WeatherFull.value("wind_from_direction", 263.0, full.units))
        assertEquals("1.7 m/s", WeatherFull.value("wind_speed", 1.7, full.units))
        assertEquals("0", WeatherFull.value("ultraviolet_index_clear_sky", 0.0, full.units))
    }
}
