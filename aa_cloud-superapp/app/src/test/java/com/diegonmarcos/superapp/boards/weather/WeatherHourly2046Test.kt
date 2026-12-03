package com.diegonmarcos.superapp.boards.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * #2046 the Weather board's Hourly / Daily model on the recorded MET Norway answer (Oslo, 2026-12-02, 87 steps). Expected
 * values are read from the JSON itself, independently of the model, so a field the model drops or invents turns this red.
 */
class WeatherHourly2046Test {
    private val body = WeatherHourly2046Test::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val now = Instant.parse("2026-12-02T16:30:00Z")
    private val zone = ZoneId.of("Europe/Oslo")
    private val full get() = WeatherFull.parse(body, now, zone)!!
    private val ts = JSONObject(body).getJSONObject("properties").getJSONArray("timeseries")
    private fun step(i: Int) = ts.getJSONObject(i).getJSONObject("data")

    @Test fun `next 24 h is one entry per source hour from the current hour, every value from the source`() {
        val h = WeatherHourly.next24(full, now.toEpochMilli(), zone)
        assertEquals(24, h.size)
        assertEquals(Instant.parse("2026-12-02T16:00:00Z").toEpochMilli(), h[0].epochMs)
        for ((i, x) in h.withIndex()) {
            val d = step(i)
            val inst = d.getJSONObject("instant").getJSONObject("details")
            assertEquals(inst.getDouble("air_temperature"), x.tempC!!, 1e-9)
            assertEquals(inst.getDouble("wind_speed") * 3.6, x.windKmh!!, 1e-9)
            assertEquals(inst.getDouble("wind_from_direction"), x.windFromDeg!!, 1e-9)
            assertEquals(inst.getDouble("relative_humidity"), x.humidityPct!!, 1e-9)
            val one = d.getJSONObject("next_1_hours")
            assertEquals(one.getJSONObject("summary").getString("symbol_code"), x.symbol)
            assertEquals(one.getJSONObject("details").getDouble("precipitation_amount"), x.precipMm!!, 1e-9)
            assertEquals(one.getJSONObject("details").getDouble("probability_of_precipitation"), x.precipPct!!, 1e-9)
            assertEquals(1, x.periodH)
        }
        assertEquals("17:00", h[0].time)   // 16:00Z in Oslo
    }

    @Test fun `a later day keeps the source's 6-hourly steps as 6 h entries`() {
        val f = full
        val chips = WeatherHourly.chips(f, now.toEpochMilli(), zone)
        assertEquals(7, chips.size)
        assertEquals(LocalDate.of(2026, 12, 2), chips[0].date)
        val late = WeatherHourly.hoursFor(f, 5, chips, now.toEpochMilli(), zone)
        assertTrue(late.isNotEmpty())
        assertTrue(late.all { it.periodH == 6 })
        val ofDay = (0 until ts.length()).count { Instant.parse(ts.getJSONObject(it).getString("time")).atZone(zone).toLocalDate() == chips[5].date }
        assertEquals(ofDay, late.size)
        // chip 0 is the next 24 h, any other chip its own day
        assertEquals(WeatherHourly.next24(f, now.toEpochMilli(), zone), WeatherHourly.hoursFor(f, 0, chips, now.toEpochMilli(), zone))
        assertEquals(WeatherHourly.day(f, chips[1].date, now.toEpochMilli(), zone), WeatherHourly.hoursFor(f, 1, chips, now.toEpochMilli(), zone))
    }

    @Test fun `chips carry the daily max and min, the sections the day's sums from the source`() {
        val f = full
        val chips = WeatherHourly.chips(f, now.toEpochMilli(), zone)
        for (c in chips) {
            val d = f.daily.first { it.date == c.date }
            assertEquals(d.maxC, c.maxC); assertEquals(d.minC, c.minC)
            assertNotNull(c.symbol)
            val s = WeatherHourly.sections(f, c.date, zone)
            assertEquals(d.precipMm, s.dayPrecipMm)
            assertEquals(d.maxWindMs!! * 3.6, s.dayWindHighKmh!!, 1e-9)
        }
        val hum = (0 until ts.length()).filter { Instant.parse(ts.getJSONObject(it).getString("time")).atZone(zone).toLocalDate() == chips[1].date }
            .map { step(it).getJSONObject("instant").getJSONObject("details").getDouble("relative_humidity") }
        assertEquals(hum.average(), WeatherHourly.sections(f, chips[1].date, zone).dayHumidityAvgPct!!, 1e-9)
    }

    @Test fun `now header reads the current step, feels-like only where MET sends it`() {
        val n = WeatherHourly.now(full)!!
        val inst = step(0).getJSONObject("instant").getJSONObject("details")
        assertEquals(inst.getDouble("air_temperature"), n.tempC!!, 1e-9)
        assertEquals(inst.optDouble("apparent_air_temperature").takeIf { !it.isNaN() }, n.feelsLikeC)
        // a body without apparent_air_temperature: feels-like is null (drawn "not provided"), never computed
        val stripped = body.replace(Regex("\"apparent_air_temperature\":\\s*-?[0-9.]+,?"), "")
        assertNull(WeatherHourly.now(WeatherFull.parse(stripped, now, zone)!!)!!.feelsLikeC)
    }

    @Test fun `conditions, icons, Beaufort`() {
        assertEquals("Light rain showers and thunder", WeatherHourly.condition("lightrainshowersandthunder_day"))
        assertEquals("Partly cloudy", WeatherHourly.condition("partlycloudy_night"))
        assertEquals("Clear sky", WeatherHourly.condition("clearsky_day"))
        assertEquals("Light sleet showers", WeatherHourly.condition("lightssleetshowers_day"))
        assertNull(WeatherHourly.condition(null))
        assertEquals("🌙", WeatherHourly.icon("clearsky_night"))
        assertEquals("🌧", WeatherHourly.icon("rain"))
        assertEquals("", WeatherHourly.icon(null))
        assertEquals(0, WeatherHourly.beaufort(0.5)); assertEquals(3, WeatherHourly.beaufort(16.0)); assertEquals(12, WeatherHourly.beaufort(130.0))
        assertEquals("Thu", WeatherHourly.weekday(LocalDate.of(2026, 12, 3), Locale.US))
    }
}
