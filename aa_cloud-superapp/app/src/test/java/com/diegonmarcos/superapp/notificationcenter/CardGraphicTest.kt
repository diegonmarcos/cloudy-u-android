package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.network.NetworkBadgeModel
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Bar
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Col
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Columns
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Seg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * #2126 the pure side of the persistent cards' graphics (Notify > Cards is a replica of the notification centre plus our
 * additions): the codec the notification and the card share, and the figures of the six graphics.
 *   G1 the codec round-trips a bar and columns, and rejects garbage
 *   G2 Data: used so far against the monthly allowance (default 30 GB, configurable), amber from 80 %, red when gone
 *   G3 MyHealth: walked against the daily goal (default 3 km, configurable)
 *   G4 Battery: time on battery against the time left at the average power since the last charge
 *   G5 Mesh: one row per peer (#2136); the bar of the link's own colour with none
 *   G6 Weather: a vertical bar per forecast day, taller for the warmer day, today labelled
 */
class CardGraphicTest {
    private val bar = Bar(listOf(Seg(0.25f, CardGraphic.BLUE), Seg(0.5f, CardGraphic.RED)), "9.8 GB used", "20.2 GB left of 30 GB", "data")
    private val cols = Columns(listOf(Col("Today", "18°", 0.6f, 1), Col("Mon", "21°", 1f, 2)), "weather")

    @Test fun `G1 the codec round-trips a bar and columns`() {
        assertEquals(bar, CardGraphic.decode(CardGraphic.encode(bar)))
        assertEquals(cols, CardGraphic.decode(CardGraphic.encode(cols)))
        assertEquals(Bar(emptyList(), "", "", "bar"), CardGraphic.decode(CardGraphic.encode(Bar(emptyList(), "", "", "bar"))))
        assertNull(CardGraphic.decode(null)); assertNull(CardGraphic.decode("")); assertNull(CardGraphic.decode("nonsense\tx"))
        assertNull(CardGraphic.decode("bar\ta\tb\tc\nseg\tnot-a-number\t1"))
    }

    @Test fun `G1 a caption with a tab or a newline cannot break the encoding`() {
        val g = Bar(listOf(Seg(0.5f, 1)), "a\tb\nc", "d\te", "t")
        val back = CardGraphic.decode(CardGraphic.encode(g)) as Bar
        assertEquals("a b c", back.left); assertEquals("d e", back.right); assertEquals(g.segments, back.segments)
    }

    @Test fun `G2 data usage against the allowance`() {
        val gb = 1024L * 1024 * 1024
        val g = CardGraphic.dataAllowance(10 * gb, 30.0)
        assertEquals(1f / 3f, g.segments.single().frac, 0.001f)
        assertEquals(CardGraphic.BLUE, g.segments.single().color)
        assertEquals("10.0 GB used", g.left); assertEquals("20.0 GB left of 30 GB", g.right)
        assertEquals(CardGraphic.AMBER, CardGraphic.dataAllowance(25 * gb, 30.0).segments.single().color)
        val over = CardGraphic.dataAllowance(31 * gb, 30.0)
        assertEquals(1f, over.segments.single().frac, 0f); assertEquals(CardGraphic.RED, over.segments.single().color)
        assertEquals("0 KB left of 30 GB", over.right)
        assertEquals(0f, CardGraphic.dataAllowance(0, 30.0).segments.single().frac, 0f)
    }

    @Test fun `G2 the allowance and the goal default when the option is unset or unreadable`() {
        assertEquals(30.0, CardGraphic.DEFAULT_ALLOWANCE_GB, 0.0); assertEquals(3.0, CardGraphic.DEFAULT_GOAL_KM, 0.0)
        for (bad in listOf(null, "", "abc", "-5", "0", "NaN")) {
            assertEquals("allowance '$bad'", 30.0, CardGraphic.allowanceGb(bad), 0.0)
            assertEquals("goal '$bad'", 3.0, CardGraphic.goalKm(bad), 0.0)
        }
        assertEquals(50.0, CardGraphic.allowanceGb(" 50 "), 0.0); assertEquals(5.0, CardGraphic.goalKm("5"), 0.0)
        assertEquals(0.5, CardGraphic.goalKm("0.5"), 0.0)
    }

    @Test fun `G3 walked against the goal`() {
        val g = CardGraphic.walk(1.2, 3.0)
        assertEquals(0.4f, g.segments.single().frac, 0.001f)
        assertEquals("1.20 km walked", g.left); assertEquals("1.80 km left of 3 km", g.right)
        val done = CardGraphic.walk(3.4, 3.0)
        assertEquals(1f, done.segments.single().frac, 0f); assertEquals("goal of 3 km reached", done.right)
        assertEquals("a reached goal is not a warning", 0xFFFF6B6B.toInt(), done.segments.single().color)
        assertEquals(0f, CardGraphic.walk(0.0, 3.0).segments.single().frac, 0f)
    }

    @Test fun `G4 time on battery against the time left`() {
        val h = 3_600_000L
        val g = CardGraphic.batteryTime(3 * h, 6 * h, "On battery 3h", "~6h left")
        assertEquals(1f / 3f, g.segments.single().frac, 0.001f)
        assertEquals("On battery 3h", g.left); assertEquals("~6h left", g.right)
        // no estimate yet: nothing coloured, the caption says so
        assertEquals(0f, CardGraphic.batteryTime(3 * h, null, "On battery 3h", "learning").segments.single().frac, 0f)
    }

    @Test fun `G5 mesh is one segment per peer, green or red`() {
        val g = CardGraphic.mesh(true, listOf(true, false, true), "On mesh", "2 of 3")
        assertEquals(listOf(CardGraphic.GREEN, CardGraphic.RED, CardGraphic.GREEN), g.segments.map { it.color })
        assertEquals(1.0f, g.segments.sumOf { it.frac.toDouble() }.toFloat(), 0.001f)
        assertEquals(CardGraphic.GREEN, CardGraphic.mesh(true, emptyList(), "", "").segments.single().color)
        assertEquals(CardGraphic.RED, CardGraphic.mesh(false, emptyList(), "", "").segments.single().color)
    }

    @Test fun `G5 the mesh snapshot becomes one row per peer (#2136), the bar only without peers`() {
        val now = 1_000_000L
        fun peer(hs: Long) = NetworkBadgeModel.PeerRow("p", "e", "a", hs, 0, 0)
        val on = NetworkBadgeModel.graphic(NetworkBadgeModel.Snapshot(true, true, "wg", peers = listOf(peer(now - 10_000), peer(0)), nowMs = now)) as CardGraphic.PeerRows
        assertEquals(listOf(CardGraphic.GREEN, CardGraphic.GREY), on.peers.map { it.color })
        assertEquals(listOf("10 s", "never"), on.peers.map { it.age })
        val stale = NetworkBadgeModel.graphic(NetworkBadgeModel.Snapshot(true, true, "wg", peers = listOf(peer(now - 600_000)), nowMs = now)) as CardGraphic.PeerRows
        assertEquals(listOf(CardGraphic.RED), stale.peers.map { it.color })
        val down = NetworkBadgeModel.graphic(NetworkBadgeModel.Snapshot(true, false, "wg", peers = listOf(peer(now - 1_000)), nowMs = now)) as CardGraphic.PeerRows
        assertEquals(listOf(CardGraphic.GREY), down.peers.map { it.color })
        val none = NetworkBadgeModel.graphic(NetworkBadgeModel.Snapshot(true, false, "wg", nowMs = now)) as Bar
        assertEquals(listOf(CardGraphic.RED), none.segments.map { it.color }); assertEquals("Disconnected", none.left); assertEquals("no peers", none.right)
    }

    @Test fun `G6 a vertical bar per forecast day`() {
        val today = LocalDate.of(2026, 12, 15)
        val days = (0 until 7).map { WeatherModel.Day(today.plusDays(it.toLong()), 10.0 + it, 2.0) }
        val f = WeatherModel.Forecast(11.0, 12.0, 3.0, 10, emptyList(), days)
        val g = WeatherModel.graphic(f, today)
        assertNotNull(g); g!!
        assertEquals(7, g.cols.size)
        assertEquals("Today", g.cols.first().label); assertEquals("Wed", g.cols[1].label)
        assertEquals("10°", g.cols.first().top); assertEquals("16°", g.cols.last().top)
        assertEquals(1f, g.cols.last().frac, 0f); assertEquals(0.25f, g.cols.first().frac, 0f)
        assertTrue(g.cols.zipWithNext().all { (a, b) -> a.frac < b.frac })
        assertNull(WeatherModel.graphic(WeatherModel.Forecast(1.0, 1.0, 1.0, null, emptyList()), today))
    }

    @Test fun `the weather parse keeps every old field and adds the days`() {
        val body = """{"properties":{"timeseries":[
          {"time":"2026-12-15T12:00:00Z","data":{"instant":{"details":{"air_temperature":10.0}}}},
          {"time":"2026-12-15T15:00:00Z","data":{"instant":{"details":{"air_temperature":12.0}}}},
          {"time":"2026-12-16T09:00:00Z","data":{"instant":{"details":{"air_temperature":5.0}}}},
          {"time":"2026-12-16T15:00:00Z","data":{"instant":{"details":{"air_temperature":9.0}}}}]}}"""
        val f = WeatherModel.parse(body, java.time.Instant.parse("2026-12-15T12:10:00Z"), java.time.ZoneId.of("UTC"))!!
        assertEquals(10.0, f.currentC, 0.0); assertEquals(12.0, f.maxC, 0.0); assertEquals(10.0, f.minC, 0.0)
        assertEquals(listOf(12 to 10.0, 15 to 12.0), f.hours)
        assertEquals(listOf(12.0 to 10.0, 9.0 to 5.0), f.days.map { it.maxC to it.minC })
        assertEquals(LocalDate.of(2026, 12, 16), f.days[1].date)
    }
}
