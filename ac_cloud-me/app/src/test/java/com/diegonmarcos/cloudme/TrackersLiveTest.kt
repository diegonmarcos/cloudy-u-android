package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * #2094 the LIVE side of the trackers door (TrackersLive): values, never goals. Pure rules, no phone.
 *   L1 health: today, the 7 days, progress and last_date come from the reading; goals-only (nothing read, nothing cached) publishes NO value (planted: a goal copied into today, red)
 *   L2 health: when Health Connect cannot be read, the values Cloud Me read while open are published as stale with their date
 *   L3 money: daily totals and the category split of the latest month; mock flag kept
 *   L4 nav: last place, moves / stops / sleeps, distance, route points and the daily trend from Cloud Nav's v1 bodies; nothing read says why
 *   L5 media: totals, 7 days of counts, the newest items
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackersLiveTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val decl = JSONObject(BuroLlcTestData.text("data/health/health_tracked.json"))
    private fun week(vararg v: Double?) = v.mapIndexed { i, x -> "2026-12-0${i + 5}" to x }
    private fun metrics(o: JSONObject): Map<String, JSONObject> = o.getJSONArray("metrics").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.getString("id") } }

    @Test fun `L1 health values come from the reading, never from the goals`() {
        val read = mapOf("steps" to HealthReading(6432.0, week(1.0, 2.0, null, 4.0, 5.0, 6.0, 6432.0)), "heart" to HealthReading(null, week(null, null, 71.0, null, null, null, null)))
        val o = TrackersLive.health(decl, read, "", today, null, 1L)
        assertEquals("live", o.getString("status"))
        val m = metrics(o)
        assertEquals(8, m.size)
        assertEquals(6432.0, m.getValue("steps").getDouble("today"), 0.0)
        assertEquals(8000.0, m.getValue("steps").getDouble("goal"), 0.0)
        assertEquals(6432.0 / 8000.0, m.getValue("steps").getDouble("progress"), 1e-9)
        assertEquals("2026-12-11", m.getValue("steps").getString("last_date"))
        assertTrue(m.getValue("heart").isNull("today"))
        assertEquals("2026-12-07", m.getValue("heart").getString("last_date"))
        assertTrue(m.getValue("heart").isNull("progress"))
        // nothing read for the others: no value, no progress, no date
        for (id in listOf("sleep", "weight", "water")) { assertTrue(m.getValue(id).isNull("today")); assertEquals("", m.getValue(id).getString("last_date")) }
    }

    @Test fun `L1 goals only publishes no value`() {
        val o = TrackersLive.health(decl, null, "Health Connect is not available on this phone.", today, null, 1L)
        assertEquals("no_access", o.getString("status"))
        val goals = metrics(o).values.filter { it.getDouble("goal") > 0 }
        assertTrue(goals.size >= 5)
        for (m in metrics(o).values) assertTrue("${m.getString("id")} has no value", m.isNull("today") && m.getJSONArray("week").length() == 0)
        // planted: a publisher that copies the goal into today is caught by the same check
        val bad = JSONObject(o.toString()); bad.getJSONArray("metrics").getJSONObject(0).put("today", 8000.0)
        assertFalse(metrics(bad).values.all { it.isNull("today") })
    }

    @Test fun `L2 an unreadable Health Connect publishes the last values read, stale and dated`() {
        val first = TrackersLive.health(decl, mapOf("sleep" to HealthReading(7.2, week(6.0, 7.0, 8.0, 5.5, 7.1, 7.9, 7.2))), "", LocalDate.of(2026, 12, 10), null, 1L)
        val o = TrackersLive.health(decl, null, "", today, first, 2L)
        assertEquals("cached", o.getString("status"))
        val sleep = metrics(o).getValue("sleep")
        assertTrue(sleep.getBoolean("stale")); assertEquals(7.2, sleep.getDouble("today"), 0.0); assertEquals("2026-12-10", sleep.getString("last_date"))
        assertTrue(metrics(o).getValue("steps").isNull("today"))
    }

    private val money = JSONObject().put("mock", true).put("label", "Mock data").put("currency", "EUR").put("rows", JSONArray()
        .put(JSONObject().put("date", "2026-09-30").put("category", "Leisure").put("amount", 5.0))
        .put(JSONObject().put("date", "2026-10-01").put("category", "Groceries").put("amount", 31.8))
        .put(JSONObject().put("date", "2026-10-01").put("category", "Leisure").put("amount", 18.2))
        .put(JSONObject().put("date", "2026-10-02").put("category", "Groceries").put("amount", 10.0)))

    @Test fun `L3 money daily totals and the category split`() {
        val o = TrackersLive.money(money, today)
        assertTrue(o.getBoolean("mock")); assertEquals("mock", o.getString("status")); assertEquals("2026-10", o.getString("month"))
        assertEquals(60.0, o.getDouble("month_total"), 1e-9)
        val days = o.getJSONArray("days")
        assertEquals(3, days.length()); assertEquals(50.0, days.getJSONObject(1).getDouble("total"), 1e-9)
        assertEquals("Groceries", o.getJSONArray("categories").getJSONObject(0).getString("category"))
        assertEquals(41.8, o.getJSONArray("categories").getJSONObject(0).getDouble("total"), 1e-9)
        assertEquals("empty", TrackersLive.money(JSONObject().put("rows", JSONArray()), today).getString("status"))
    }

    private fun seg(type: String, s: Long, e: Long, name: String, lat: Double, lon: Double, dist: Long = 0) = JSONObject().put("type", type).put("start", s).put("end", e).put("distance_m", dist).put("steps", dist / 1)
        .put(if (type == "move") "to" else "location", JSONObject().put("name", name).put("lat", lat).put("lon", lon)).also { if (type == "stay") it.put("kind", if (name == "Home") "sleep" else "idle") }

    @Test fun `L4 nav boils Cloud Nav's v1 bodies to the last place, counts and route`() {
        val day = JSONObject().put("version", 1).put("segments", JSONArray()
            .put(seg("stay", 0, 100, "Home", 48.0, 2.0)).put(seg("move", 100, 200, "Cafe", 48.01, 2.01, 1500)).put(seg("stay", 200, 300, "Cafe", 48.01, 2.01)))
        val daily = JSONObject().put("version", 1).put("days", JSONArray().put(JSONObject().put("date", "2026-12-10").put("walk_m", 4000).put("run_m", 0).put("sleep_h", 7.5).put("vehicle_m", JSONObject().put("car", 9000)).put("visits", 3)))
        val o = TrackersLive.nav(listOf(day.toString()), daily.toString(), "")
        assertEquals("live", o.getString("status"))
        assertEquals("Cafe", o.getJSONObject("last_place").getString("name"))
        assertEquals(1, o.getInt("moves")); assertEquals(1, o.getInt("stops")); assertEquals(1, o.getInt("sleeps")); assertEquals(1500, o.getLong("distance_m"))
        assertEquals(3, o.getJSONArray("points").length())
        assertEquals(13000L, o.getJSONArray("daily").getJSONObject(0).let { it.getLong("walk_m") + it.getLong("vehicle_m") })
        val none = TrackersLive.nav(emptyList(), null, "Cloud Nav did not answer (404)")
        assertEquals("no_data", none.getString("status")); assertTrue(none.getString("why").contains("404"))
    }

    @Test fun `L5 media totals, seven days and the newest items`() {
        val zone = ZoneId.of("UTC")
        val t = today.atStartOfDay(zone).toEpochSecond() + 3600
        val o = TrackersLive.media(listOf(TrackersLive.MediaItem("a.jpg", false, t), TrackersLive.MediaItem("b.mp4", true, t - 86_400 * 2)), 100, 5, today, zone)
        assertEquals("live", o.getString("status")); assertEquals(100, o.getInt("images")); assertEquals(5, o.getInt("videos"))
        val days = o.getJSONArray("days"); assertEquals(7, days.length()); assertEquals(1, days.getJSONObject(6).getInt("count")); assertEquals(1, days.getJSONObject(4).getInt("count"))
        assertEquals("a.jpg", o.getJSONArray("recent").getJSONObject(0).getString("name"))
        assertEquals("empty", TrackersLive.media(emptyList(), 0, 0, today, zone).getString("status"))
    }

    @Test fun `L5b the newest items carry their MediaStore id and thumbnail for the Me board`() {
        val zone = ZoneId.of("UTC")
        val t = today.atStartOfDay(zone).toEpochSecond() + 3600
        val o = TrackersLive.media(listOf(TrackersLive.MediaItem("a.jpg", false, t, 77L, "QUJD"), TrackersLive.MediaItem("b.mp4", true, t - 5, 0L, "")), 1, 1, today, zone)
        val first = o.getJSONArray("recent").getJSONObject(0)
        assertEquals(77L, first.getLong("id")); assertEquals("QUJD", first.getString("thumb"))
        assertEquals("", o.getJSONArray("recent").getJSONObject(1).getString("thumb"))
    }
}
