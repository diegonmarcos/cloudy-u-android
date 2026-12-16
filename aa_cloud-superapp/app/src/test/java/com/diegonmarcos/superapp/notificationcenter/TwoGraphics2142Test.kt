package com.diegonmarcos.superapp.notificationcenter

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.boards.HealthAgg
import com.diegonmarcos.superapp.boards.HealthFixtures
import com.diegonmarcos.superapp.boards.Read
import com.diegonmarcos.superapp.health.HealthBoardReader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * #2142 / #2143 a persistent card carries TWO graphics:
 *   S1 the stack codec and the stack helpers; a single graphic is not wrapped
 *   H1 MyHealth: the km bar stays FIRST, Body Battery is second; every existing field is exactly what it was (field parity);
 *      sleep from the SleepSessionRecord spans (night + naps); an ungranted or empty sleep is said so, never invented
 *   W1 Weather: hourly temperature (min, max, now marked) and hourly rain from a MET Norway fixture; the daily columns stay
 *   R1 the notification draws both charts collapsed (side by side) and expanded, and both bars of the stack
 *   D1 the declaration names every extra graphic and its source
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TwoGraphics2142Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val utc = ZoneId.of("UTC")
    private fun rt(g: CardGraphic.G) = assertEquals(g, CardGraphic.decode(CardGraphic.encode(g)))

    // ── S1 ────────────────────────────────────────────────────────────────

    @Test fun `S1 a stack and an hourly series survive the codec, a single graphic is not wrapped`() {
        val bar = CardGraphic.walk(1.0, 3.0)
        val series = CardGraphic.Series(listOf(CardGraphic.Pt(0.2f, "10", "now 26°"), CardGraphic.Pt(1f, "", "30°"), CardGraphic.Pt(0f, "13")), 0, CardGraphic.BLUE, true, "Temperature next 3 h", "max 30° · min 26°", "temp_hourly")
        val cols = CardGraphic.forecast((0 until 3).map { CardGraphic.Day("D$it", 10.0 + it, 3.0) })
        rt(series); rt(series.copy(line = false, nowIdx = -1))
        rt(CardGraphic.Stack(listOf(bar, BodyBatteryModel.graphic(null))))
        rt(CardGraphic.Stack(listOf(series, series.copy(tag = "rain_hourly", line = false), cols)))
        assertEquals(bar, CardGraphic.stack(listOf(bar, null)))
        assertNull(CardGraphic.stack(listOf(null, null)))
        assertTrue(CardGraphic.stack(listOf(bar, series)) is CardGraphic.Stack)
        assertNull(CardGraphic.decode("stack\tstack\n\u001E\nnonsense"))
    }

    // ── H1 ────────────────────────────────────────────────────────────────

    private val today = LocalDate.of(2026, 10, 22)
    private fun ms(d: Int, h: Int, m: Int) = java.time.LocalDateTime.of(2026, 10, d, h, m).atZone(utc).toInstant()
    private val night = HealthBoardReader.SleepSpan(ms(21, 23, 0), ms(22, 6, 30), 420)
    private val nap = HealthBoardReader.SleepSpan(ms(22, 13, 0), ms(22, 13, 40), 40)
    private fun face(raw: HealthBoardReader.Raw) = HealthBadgeModel.face(Read.Ok(HealthAgg.board(raw, today)), BodyBatteryModel.Params(), today, utc)

    @Test fun `H1 sleep sessions give Body Battery its night and naps, and every MyHealth field is unchanged`() {
        val base = HealthFixtures.seeded(today)
        val before = face(base)
        val f = face(base.copy(sleepSpans = listOf(night, nap)))
        // field parity: the title, the text, the detail lines and the km are exactly what the card showed before
        assertEquals(before.title, f.title); assertEquals(before.text, f.text); assertEquals(before.lines, f.lines); assertEquals(before.km, f.km)
        assertEquals(before.state, f.state); assertEquals(before.grant, f.grant)
        assertTrue(f.text, f.text.contains("Resting HR ") && f.text.contains("Sleep 7h 07m"))
        val bb = f.bb!!
        assertEquals(420L, bb.sleepMin); assertEquals(40L, bb.napMin); assertEquals(11_000L, bb.steps); assertTrue(bb.wakeFromSleep); assertEquals(night.end.toEpochMilli(), bb.wakeMs)
        assertEquals("", bb.sleepWhy)
        // the whole face (with Body Battery) survives the cache
        assertEquals(f, HealthBadgeModel.faceFromJson(f.toJson()))
        // the card's graphics: the km bar first, Body Battery second
        val noon = ms(22, 14, 0).toEpochMilli()
        val bar = HealthBadgeModel.bodyBattery(f, BodyBatteryModel.Params(), noon)
        assertEquals(CardGraphic.walk(f.km!!, 3.0), HealthBadgeModel.graphic(f, 3.0))
        assertTrue(bar.left, Regex("""Body Battery \d+ now""").matches(bar.left)); assertTrue(bar.right, bar.right.contains("7.0 h sleep") && bar.right.contains("11,000 steps"))
        val lines = HealthBadgeModel.bodyBatteryLines(f, BodyBatteryModel.Params(), noon)
        assertTrue(lines.any { it.contains("naps 40 min") }); assertTrue(lines.any { it.contains("misses mental stress, illness, alcohol") })
    }

    @Test fun `H1 no sleep session says so and shows the used side only, a missing grant says that`() {
        val base = HealthFixtures.seeded(today)
        val none = face(base).bb!!
        assertNull(none.sleepMin); assertFalse(none.wakeFromSleep); assertEquals("no sleep session recorded today", none.sleepWhy)
        val noGrant = face(base.copy(granted = base.granted - HealthBoardReader.SLEEP, sleep = emptyMap())).bb!!
        assertNull(noGrant.sleepMin); assertTrue(noGrant.sleepWhy, noGrant.sleepWhy.contains("not granted"))
        val g = HealthBadgeModel.bodyBattery(face(base), BodyBatteryModel.Params(), ms(22, 14, 0).toEpochMilli())
        assertTrue(g.segments.isEmpty()); assertTrue(g.left, g.left.startsWith("Body Battery: sleep unknown")); assertTrue(g.right, g.right.startsWith("used -"))
        // the old line is untouched: "Sleep --" stays what it was
        assertTrue(face(base.copy(sleep = emptyMap())).text.contains("Sleep --"))
        // not a read yet / no permission: the empty track names it
        assertTrue(HealthBadgeModel.bodyBattery(null, BodyBatteryModel.Params(), 0).left.contains("reading"))
        val denied = HealthBadgeModel.face(Read.Ok(HealthAgg.board(base.copy(status = HealthBoardReader.Status.NEEDS_PERMISSION, granted = emptySet()), today)))
        assertTrue(HealthBadgeModel.bodyBattery(denied, BodyBatteryModel.Params(), 0).left.contains("needs Health Connect access"))
    }

    @Test fun `H1 yesterday's drain is the carry-over`() {
        val spans = listOf(night, nap, HealthBoardReader.SleepSpan(ms(20, 23, 0), ms(21, 7, 0), 480))
        val f = face(HealthFixtures.seeded(today).copy(sleepSpans = spans))
        // 21 Oct: 8 h (+80), steps 7000 + (i % 7) * 900 in the fixture; carry = chain over the two previous days, never above the scale
        assertTrue(f.bb!!.carry in 0.0..100.0)
        assertEquals(BodyBatteryModel.carryInto(listOf(Triple(null, 0L, 7_000L + (27 % 7) * 900L), Triple(480L, 0L, 7_000L + (28 % 7) * 900L))), f.bb!!.carry, 0.0)
    }

    // ── W1 ────────────────────────────────────────────────────────────────

    /** A MET Norway locationforecast `complete` fixture: 30 hours from 10:00 UTC, with the hourly precipitation fields. */
    private fun metBody(withProb: Boolean = true): String {
        val ts = JSONArray()
        for (i in 0 until 30) {
            val t = Instant.parse("2026-12-16T10:00:00Z").plusSeconds(i * 3600L)
            val temp = if (i <= 12) 26.0 + (if (i <= 6) i else 12 - i) * 0.7 else 26.0 - (i - 12) * 0.2
            val one = JSONObject().put("summary", JSONObject()).put("details", JSONObject().put("precipitation_amount", if (i == 6) 2.3 else 0.0)
                .apply { if (withProb) put("probability_of_precipitation", if (i in 5..8) listOf(40, 60, 80, 20)[i - 5] else 0) })
            ts.put(JSONObject().put("time", t.toString()).put("data", JSONObject()
                .put("instant", JSONObject().put("details", JSONObject().put("air_temperature", temp))).put("next_1_hours", one)))
        }
        return JSONObject().put("properties", JSONObject().put("timeseries", ts)).toString()
    }

    private val now = Instant.parse("2026-12-16T10:30:00Z")

    @Test fun `W1 the hourly temperature and rain come from the same MET Norway body`() {
        val f = WeatherModel.parse(metBody(), now, utc)!!
        assertEquals(WeatherModel.HOURLY_N, f.next.size); assertEquals(Instant.parse("2026-12-16T10:00:00Z").toEpochMilli(), f.next[0].epochMs)
        assertEquals(26.0, f.currentC, 0.0); assertEquals(60, f.next[6].popPct); assertEquals(2.3, f.next[6].mm!!, 0.0)
        // the fields the card had before are unchanged by the new hourly list
        assertEquals(40, f.rainPct); assertTrue(f.maxC > f.minC); assertTrue(f.days.isNotEmpty()); assertEquals(14, f.hours.size)
        assertEquals("26° · 💧40%", WeatherModel.headline(f))

        val t = WeatherModel.tempChart(f, utc)!!
        assertEquals(24, t.pts.size); assertEquals(0, t.nowIdx); assertTrue(t.line)
        assertEquals("now 26°", t.pts[0].mark)                         // the first hour is now
        assertEquals("30°", t.pts[6].mark)                             // the maximum hour (30.2)
        assertEquals("24°", t.pts[23].mark)                            // the minimum hour (23.8)
        assertEquals(1f, t.pts[6].frac, 0.001f); assertEquals(0.1f, t.pts[23].frac, 0.001f)
        assertEquals("max 30° · min 24°", t.right); assertEquals("10", t.pts[0].label); assertEquals("", t.pts[1].label); assertEquals("13", t.pts[3].label)

        val r = WeatherModel.rainChart(f, utc)!!
        assertEquals(24, r.pts.size); assertFalse(r.line)
        assertEquals(0.8f, r.pts[7].frac, 0.001f); assertEquals(0f, r.pts[0].frac, 0f)
        assertEquals("max 80% · 2.3 mm", r.right); assertTrue(r.left.startsWith("Rain chance"))
        // both charts share one time axis
        assertEquals(t.pts.map { it.label }, r.pts.map { it.label })
        rt(t); rt(r)
    }

    @Test fun `W1 without a probability the rain bars are millimetres, and without hours there is no chart`() {
        val f = WeatherModel.parse(metBody(withProb = false), now, utc)!!
        val r = WeatherModel.rainChart(f, utc)!!
        assertEquals(1f, r.pts[6].frac, 0.001f)   // 2.3 mm is the wettest hour (the scale is at least 1 mm)
        assertTrue(r.left, r.left.contains("mm")); assertEquals("2.3 mm", r.right)
        val bare = WeatherModel.Forecast(18.0, 20.0, 9.0, 40, emptyList())
        assertNull(WeatherModel.tempChart(bare, utc)); assertNull(WeatherModel.rainChart(bare, utc))
        assertNull(CardGraphic.stack(listOf(WeatherModel.tempChart(bare, utc), WeatherModel.rainChart(bare, utc), WeatherModel.graphic(bare, LocalDate.of(2026, 12, 16)))))
    }

    // ── R1 / D1 ───────────────────────────────────────────────────────────

    @Test fun `R1 both charts are drawn collapsed side by side and expanded, both bars of the stack stack`() {
        val f = WeatherModel.parse(metBody(), now, utc)!!
        val charts = CardGraphic.Stack(listOf(WeatherModel.tempChart(f, utc)!!, WeatherModel.rainChart(f, utc)!!, CardGraphic.forecast((0 until 5).map { CardGraphic.Day("D$it", 10.0 + it, 3.0) })))
        assertTrue(CardGraphicNotif.collapsedShows(charts))
        assertEquals(listOf("temp_hourly", "rain_hourly"), CardGraphicNotif.stackItems(charts, true).map { it.tag })     // the tall columns stay out of the collapsed card
        assertEquals(3, CardGraphicNotif.stackItems(charts, false).size)
        assertTrue(CardGraphicNotif.sideBySide(CardGraphicNotif.stackItems(charts, true), true)); assertFalse(CardGraphicNotif.sideBySide(CardGraphicNotif.stackItems(charts, false), false))
        val small = CardGraphicNotif.render(ctx, charts, night = true, collapsed = true); val big = CardGraphicNotif.render(ctx, charts, night = false)
        assertEquals(CardGraphicNotif.heightDp(charts, true) * ctx.resources.displayMetrics.density, small.height.toFloat(), 1f)
        assertTrue("the expanded card is larger", big.height > small.height * 2 && big.width == small.width)

        val health = CardGraphic.Stack(listOf(CardGraphic.walk(1.0, 3.0), BodyBatteryModel.graphic(BodyBatteryModel.compute(BodyBatteryModel.Input(420, 0, 8_000, 0, true, 0.0), 8 * 3_600_000L))))
        val hs = CardGraphicNotif.render(ctx, health, night = true, collapsed = true); val hb = CardGraphicNotif.render(ctx, health, night = true)
        assertTrue(hs.height > CardGraphicNotif.render(ctx, CardGraphic.walk(1.0, 3.0), true, true).height)   // two bars, not one
        assertTrue(hb.height >= hs.height)
        assertEquals(CardGraphicNotif.heightDp(health, true) * ctx.resources.displayMetrics.density, hs.height.toFloat(), 1f)
    }

    @Test fun `D1 the declaration names the extra graphics and their sources`() {
        val nc = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center").getJSONObject("card_graphics")
        fun also(id: String) = nc.getJSONObject(id).getJSONArray("also").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertEquals(listOf("body_battery"), also("myhealth").map { it.getString("id") })
        assertEquals("HealthBadgeModel.bodyBattery", also("myhealth").single().getString("source"))
        assertEquals(listOf("temp_hourly", "rain_hourly"), also("weather_today").map { it.getString("id") })
        assertEquals(listOf("WeatherModel.tempChart", "WeatherModel.rainChart"), also("weather_today").map { it.getString("source") })
        // the first graphic stays what it was: the km bar and the daily columns
        assertEquals("HealthBadgeModel.graphic", nc.getJSONObject("myhealth").getString("source")); assertEquals("WeatherModel.graphic", nc.getJSONObject("weather_today").getString("source"))
        assertNotNull(nc.getJSONObject("myhealth").getString("option"))
    }
}
