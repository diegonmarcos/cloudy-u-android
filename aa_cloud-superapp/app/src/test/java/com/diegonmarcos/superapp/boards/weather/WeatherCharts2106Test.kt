package com.diegonmarcos.superapp.boards.weather

import com.diegonmarcos.superapp.ops.charts.OpsTimeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * #2106 the Weather board's chart data shaping (pure, no canvas), on recorded answers of the three sources at the owner's coast
 * (Weligama, 5.97 N 80.39 E, 2026-12-13): MET Norway locationforecast complete, MET Norway sunrise 3.0, Open-Meteo Marine; plus an
 * inland marine answer (Munich: every value null) and a polar-night sunrise answer (Svalbard: no rise, no set).
 *   C1 icon placement: every ICON_STEP-th hour with a symbol the board's icon set draws, anchored on that hour's own temperature
 *   C2 tide high / low detection: synthetic series with known turns (flat tops count once, at their middle; ends are never a turn),
 *      and on the recorded series every turn is a real local extreme and none is missed (independent count)
 *   C3 sunrise / sunset markers and daylight shading at their times on the hour axis; polar night gives none
 *   C4 the day-grouped hour axis, the source parsers (sea present at the coast, "no sea data here" inland), axis scales
 */
class WeatherCharts2106Test {
    private fun res(n: String) = WeatherCharts2106Test::class.java.classLoader!!.getResource("weather/$n")!!.readText()
    private val zone = ZoneId.of("Asia/Colombo")
    private val now = Instant.parse("2026-12-13T08:00:00Z")
    private val full get() = WeatherFull.parse(res("met-complete-weligama-2026-12-13.json"), now, zone)!!
    private val sea get() = WeatherSea.parseSea(res("marine-weligama-2026-12-13.json"))!!
    private val sun get() = (13..15).map { d -> WeatherSea.parseSun(res("sun-weligama-2026-12-$d.json"), LocalDate.of(2026, 12, d))!! }
    private val extras get() = WeatherSea.Extras(sun, sea, WeatherSea.SeaState.OK, now.toEpochMilli())
    private val H = 3_600_000L

    @Test fun `C1 icons sit on every second hour that has a symbol, on that hour's temperature`() {
        val hours = full.hourly.map { WeatherHourly.hour(it, zone) }
        val icons = WeatherCharts.icons(hours)
        assertTrue("icons ${icons.size}", icons.size >= 20)
        for (ic in icons) {
            assertEquals(0, ic.index % WeatherCharts.ICON_STEP)
            assertEquals(hours[ic.index].symbol, ic.symbol)
            assertEquals(hours[ic.index].tempC!!, ic.tempC, 0.0)
            assertEquals(WeatherHourly.icon(ic.symbol), ic.glyph)
        }
        // none missed: every even hour with a drawable symbol and a temperature carries an icon
        val want = hours.indices.filter { it % 2 == 0 && hours[it].tempC != null && WeatherHourly.icon(hours[it].symbol).isNotEmpty() }
        assertEquals(want, icons.map { it.index })
        // mutations: an hour without a symbol or one the icon set has no glyph for gets no icon
        val h0 = hours[0]
        assertEquals(emptyList<WeatherCharts.Icon>(), WeatherCharts.icons(listOf(h0.copy(symbol = null))))
        assertEquals(emptyList<WeatherCharts.Icon>(), WeatherCharts.icons(listOf(h0.copy(symbol = "unknownthing"))))
        assertEquals(emptyList<WeatherCharts.Icon>(), WeatherCharts.icons(listOf(h0.copy(tempC = null))))
        assertEquals(1, WeatherCharts.icons(listOf(h0.copy(symbol = "clearsky_day"), h0.copy(symbol = "rain"))).size)
    }

    @Test fun `C2 tide turns on synthetic series`() {
        val t = (0 until 12).map { it * H }
        val e = WeatherCharts.tideExtremes(t, listOf(0.5, 0.3, 0.1, 0.1, 0.3, 0.6, 0.8, 0.6, 0.4, null, 0.4, 0.5))
        // low on the flat 0.1 (columns 2-3: index 2.5, time 2:30), high at 6; the gap at 9 cuts the series, ends never count
        assertEquals(listOf(2.5f to false, 6f to true), e.map { it.index to it.high })
        assertEquals((2.5 * H).toLong(), e[0].epochMs)
        assertEquals(0.1, e[0].heightM, 0.0)
        assertEquals(0.8, e[1].heightM, 0.0)
        // a monotonic series has no turn; an end value is never a turn
        assertEquals(emptyList<WeatherCharts.Extreme>(), WeatherCharts.tideExtremes(t.take(4), listOf(0.1, 0.2, 0.3, 0.4)))
        assertEquals(emptyList<WeatherCharts.Extreme>(), WeatherCharts.tideExtremes(t.take(3), listOf(0.9, 0.2, 0.3)).filter { it.index == 0f })
    }

    @Test fun `C2 tide turns on the recorded sea level are real and complete`() {
        val s = sea
        val e = WeatherCharts.tideExtremes(s.times, s.level)
        assertTrue("turns ${e.size}", e.size >= 20)   // semi-diurnal: about four a day over 7 days
        val lv = s.level
        for (x in e) {
            val i = x.index.toInt()
            val before = lv.subList(0, i).last { it != x.heightM }!!
            val after = lv.subList(Math.ceil(x.index.toDouble()).toInt() + 1, lv.size).first { it != x.heightM }!!
            if (x.high) assertTrue("high at ${x.index}", x.heightM > before && x.heightM > after)
            else assertTrue("low at ${x.index}", x.heightM < before && x.heightM < after)
        }
        // highs and lows alternate
        e.zipWithNext().forEach { (a, b) -> assertTrue("alternate at ${a.index}", a.high != b.high) }
        // independent count of direction changes over the first 48 h equals the detected turns there (recorded: 4.5, 10.5, 16, 22.5 ...)
        assertEquals(listOf(4.5f, 10.5f, 16f, 22.5f, 29f, 35f, 41f), e.filter { it.index < 47 }.map { it.index })
        // the Tides card of the 13th: its turns in local time
        val d13 = WeatherCharts.tidesOn(s, LocalDate.of(2026, 12, 13), zone)
        assertTrue(d13.isNotEmpty() && d13.all { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() == LocalDate.of(2026, 12, 13) })
    }

    @Test fun `C3 sunrise and sunset markers and daylight at their times on the axis`() {
        val shaped = WeatherCharts.shape(full, extras, zone, Locale.US)
        val times = shaped.axis.times
        assertEquals(times.first(), now.toEpochMilli())
        // 13th: sunrise 06:08 +05:30 is before the first column (08:00Z = 13:30 local) so only its sunset shows; 14th and 15th rise / set
        val rise14 = sun[1].riseMs!!; val set13 = sun[0].setMs!!
        assertEquals(Instant.parse("2026-12-13T12:25:00Z").toEpochMilli(), set13)     // 17:55 +05:30
        val marks = shaped.sun
        assertTrue(marks.none { it.epochMs == sun[0].riseMs })
        val m13 = marks.first { it.epochMs == set13 }
        assertFalse(m13.rise)
        // 12:25Z sits 4 h 25 min after the first column (08:00Z): index 4.4167
        assertEquals(4 + 25f / 60f, m13.index, 1e-3f)
        val m14 = marks.first { it.epochMs == rise14 }
        assertTrue(m14.rise)
        assertEquals(WeatherCharts.indexAt(rise14, times)!!, m14.index, 0f)
        assertEquals(marks.sortedBy { it.epochMs }, marks)
        // daylight: from the first column to the 13th's sunset, then the 14th's sunrise to sunset
        val day = shaped.daylight
        assertEquals(0f, day[0].from, 0f)
        assertEquals(m13.index, day[0].to, 1e-4f)
        assertEquals(m14.index, day[1].from, 1e-4f)
        assertEquals(WeatherCharts.indexAt(sun[1].setMs!!, times)!!, day[1].to, 1e-4f)
        // polar night: no rise, no set, no marker, no daylight
        val polar = WeatherSea.parseSun(res("sun-svalbard-polar-night-2026-12-13.json"), LocalDate.of(2026, 12, 13))!!
        assertNull(polar.riseMs); assertNull(polar.setMs)
        assertEquals(emptyList<WeatherCharts.SunMark>(), WeatherCharts.sunMarks(listOf(polar), times))
        assertEquals(emptyList<WeatherCharts.Span>(), WeatherCharts.daylight(listOf(polar), times))
        // outside the axis there is no index
        assertNull(WeatherCharts.indexAt(times.first() - 1, times))
        assertNull(WeatherCharts.indexAt(times.last() + H + 1, times))
    }

    @Test fun `C4 axis, sea columns, inland, wind arrows`() {
        val shaped = WeatherCharts.shape(full, extras, zone, Locale.US)
        val ax = shaped.axis
        assertEquals(WeatherFull.HOURLY_H, ax.times.size)
        assertEquals(listOf("Sun 13 Dec", "Mon 14 Dec", "Tue 15 Dec"), ax.days.map { it.label })
        assertEquals(0, ax.days[0].from); assertEquals(ax.times.size - 1, ax.days.last().to)
        ax.days.zipWithNext().forEach { (a, b) -> assertEquals(a.to + 1, b.from) }
        assertEquals("00", ax.hourLabels[ax.days[1].from])   // the first step after local midnight starts the next day
        assertEquals("13", ax.hourLabels[0])                 // 08:00Z = 13:30 local; then every second hour
        assertEquals("14", ax.hourLabels[1])
        assertEquals("", ax.hourLabels[2])
        // the sea columns line up with the forecast hours by time
        val s = sea
        val sc = shaped.sea!!
        for ((i, t) in ax.times.withIndex()) assertEquals(s.level[s.at(t)!!], sc.level[i])
        assertTrue(sc.swellH.all { it != null } && sc.swellPeriod.all { it != null })
        assertEquals((s.swellDir[s.at(ax.times[0])!!]!! + 180.0) % 360.0, sc.swellToDeg[0]!!, 1e-9)
        assertEquals(shaped.tides, WeatherCharts.tideExtremes(ax.times, sc.level))
        // wind in km/h (x 3.6), the arrow goes where the wind blows
        val h0 = full.hourly[0]
        assertEquals(h0.instant["wind_speed"]!! * 3.6, shaped.windKmh[0]!!, 1e-9)
        assertEquals((h0.instant["wind_from_direction"]!! + 180.0) % 360.0, shaped.windToDeg[0]!!, 1e-9)
        assertFalse("MET sends no gust here", shaped.hasGust)
        // inland: Open-Meteo answers every value null -> no sea data here
        val inland = WeatherSea.parseSea(res("marine-inland-munich-2026-12-13.json"))!!
        assertFalse(inland.hasData)
        assertEquals(WeatherSea.SeaState.NO_SEA, WeatherSea.stateOf(inland, true))
        assertEquals(WeatherSea.SeaState.OK, WeatherSea.stateOf(s, true))
        assertEquals(WeatherSea.SeaState.ERROR, WeatherSea.stateOf(null, true))
        assertEquals(WeatherSea.SeaState.NOT_FETCHED, WeatherSea.stateOf(null, false))
        val noSea = WeatherCharts.shape(full, extras.copy(sea = inland, seaState = WeatherSea.SeaState.NO_SEA), zone, Locale.US)
        assertNull(noSea.sea); assertEquals(emptyList<WeatherCharts.Extreme>(), noSea.tides)
        assertTrue("the sun part is still drawn inland", noSea.sun.isNotEmpty())
        // every marine variable requested is kept, with its unit
        assertEquals(WeatherSea.SEA_VARS.toSet(), s.series.keys)
        assertEquals("m", s.units["sea_level_height_msl"])
        // no extras at all: nothing invented
        val bare = WeatherCharts.shape(full, null, zone, Locale.US)
        assertNull(bare.sea); assertTrue(bare.sun.isEmpty() && bare.daylight.isEmpty())
    }

    @Test fun `C4 gust where MET sends it, and the request URLs`() {
        val oslo = WeatherFull.parse(res("met-complete-oslo-2026-12-02.json"), Instant.parse("2026-12-02T16:30:00Z"), ZoneId.of("Europe/Oslo"))!!
        val g = WeatherCharts.shape(oslo, null, ZoneId.of("Europe/Oslo"), Locale.US)
        val withGust = oslo.hourly.any { it.instant.containsKey("wind_speed_of_gust") }
        assertEquals(withGust, g.hasGust)
        assertEquals("https://api.met.no/weatherapi/sunrise/3.0/sun?lat=5.9700&lon=80.3900&date=2026-12-13&offset=+05:30",
            WeatherSea.sunUrl(5.97, 80.39, LocalDate.of(2026, 12, 13), zone))
        assertEquals("+00:00", WeatherSea.offset(LocalDate.of(2026, 12, 13), ZoneId.of("UTC")))
        assertEquals("+01:00", WeatherSea.offset(LocalDate.of(2026, 12, 13), ZoneId.of("Europe/Oslo")))
        val u = WeatherSea.seaUrl(5.97, 80.39)
        assertTrue(u.startsWith("https://marine-api.open-meteo.com/v1/marine?latitude=5.9700&longitude=80.3900&hourly="))
        assertTrue(u.contains(WeatherSea.SEA_VARS.joinToString(",")) && u.contains("timezone=GMT") && u.contains("forecast_days=7"))
        assertEquals(sun, WeatherSea.decodeSun(WeatherSea.encodeSun(sun)))
    }

    @Test fun `C4 value axis scales`() {
        val s = OpsTimeMath.scale(listOf(24.2, 29.4, null, 25.0), minSpan = 6.0)
        assertTrue(s.min <= 24.2 && s.max >= 29.4 && s.ticks.first() == s.min && s.ticks.last() == s.max)
        val bars = OpsTimeMath.scale(listOf(0.0, 0.0), zeroBased = true, minSpan = 2.0)
        assertEquals(0.0, bars.min, 0.0); assertTrue(bars.max >= 2.0)
        val tide = OpsTimeMath.scale(listOf(-0.2, 0.7))
        assertTrue(tide.min <= -0.2 && tide.max >= 0.7)
        assertEquals(2.5, OpsTimeMath.nice(2.3), 0.0)
        assertEquals(10.0, OpsTimeMath.nice(7.0), 0.0)
        assertEquals(0f, OpsTimeMath.y(s.max, s, 100f), 1e-4f)
        assertEquals(100f, OpsTimeMath.y(s.min, s, 100f), 1e-4f)
        assertEquals(42f, OpsTimeMath.x(1f, 28f), 0f)
        assertEquals("4", OpsTimeMath.tick(4.0)); assertEquals("0.5", OpsTimeMath.tick(0.5))
        assertNotNull(OpsTimeMath.scale(emptyList()))
    }
}
