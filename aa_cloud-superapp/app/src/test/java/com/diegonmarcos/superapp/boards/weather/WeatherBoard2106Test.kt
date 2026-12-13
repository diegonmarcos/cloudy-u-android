package com.diegonmarcos.superapp.boards.weather

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import com.diegonmarcos.superapp.launcher.NotifyFixtures
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.uikit.KitPartTags
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * #2106 Notify > Boards > Weather (owner order), drawn at the owner's phone density (Galaxy A37: 411 dp wide at 420 dpi) from recorded
 * answers at the owner's coast (Weligama, 5.97 N 80.39 E, 2026-12-13: MET Norway locationforecast + sunrise, Open-Meteo Marine).
 *   S1 the graphics are Tables | Maps | Charts, in that order, on the shared segment component (KitSegmented), Tables first; a tap switches
 *   P1 FIELD PARITY (rule 16, reorganise): every part drawn before #2106 (parity/weather-board-parity.json sections_2106, main 7807f1c6) is
 *      drawn in its section now, nothing dropped; the planted mutations (a part expected in the wrong section, an unknown part) go red
 *   M1 the metric cards are Temperature, Precipitation, Humidity, Wind, Tides, Swell, top to bottom, with today's figures and their cells
 *   M2 inland (Open-Meteo answers null) the Tides and Swell cards and Chart 3 say "No sea data here"; never fetched says so too
 *   C1 the Charts section draws the three charts (panels, fixed axes, scroll, legend) and names the three sources
 *   F1 first open: sea / sunrise never fetched -> fetched at once on demand, "Sea data not fetched yet" only while it is in flight
 *   F2 a failed on-demand fetch keeps the line and adds a Retry; Retry fetches again and the sea data is drawn
 *   F3 stored data: no fetch on open; the pure decisions (needsFetch, note)
 *   W  screenshots at A37 density: app/build/board-shots/board-2106-weather-charts.png (Charts) and board-2106-weather-tables.png
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h2600dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherBoard2106Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun res(n: String) = WeatherBoard2106Test::class.java.classLoader!!.getResource(n)!!.readText()
    private val body = res("weather/met-complete-weligama-2026-12-13.json")
    private val parity = JSONObject(res("parity/weather-board-parity.json")).getJSONObject("sections_2106")
    private val now = Instant.parse("2026-12-13T08:00:00Z")
    private val zone = ZoneId.of("Asia/Colombo")
    private val lat = 5.97; private val lon = 80.39
    private val fix = WeatherLocation.Fix(lat, lon, 1500f, now.toEpochMilli() - 600_000L, "network")
    private val sun = (13..15).map { d -> WeatherSea.parseSun(res("weather/sun-weligama-2026-12-$d.json"), LocalDate.of(2026, 12, d))!! }
    private val coast = WeatherSea.Extras(sun, WeatherSea.parseSea(res("weather/marine-weligama-2026-12-13.json")), WeatherSea.SeaState.OK, now.toEpochMilli())
    private val inland = WeatherSea.Extras(sun, WeatherSea.parseSea(res("weather/marine-inland-munich-2026-12-13.json")), WeatherSea.SeaState.NO_SEA, now.toEpochMilli())

    @Before fun seed() {
        NotifyFixtures.install()
        ctx.getSharedPreferences("notify_badge_collapse", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun restore() { NotifyFixtures.uninstall(); WeatherBoard.override = null; WeatherSea.fetcher = null }

    private fun model(extras: WeatherSea.Extras? = coast): WeatherBoard.Model {
        val f = WeatherModel.parse(body, now, zone)!!
        val state = WeatherFace.State.Forecast(WeatherBadgeService.WeatherToday("Weligama", lat, lon, f), fix)
        val face = WeatherFace.of(ctx, state)
        val badge = WeatherBadgeLines.assemble(face, WeatherRows.rows(null), WeatherBadgeLines.hourly(f),
            WeatherFace.position(ctx, fix, now.toEpochMilli()), BadgeClick.weatherUrl(lat, lon), face.action)
        return WeatherBoard.Model(badge, WeatherFull.parse(body, now, zone), WeatherFixStore.Cached("Weligama", lat, lon, body, now.toEpochMilli() - 1_200_000L),
            fix, null, now.toEpochMilli(), zone, "Sri Lanka", extras)
    }

    private fun show(m: WeatherBoard.Model, section: String? = null) {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                WeatherBoard.Content(m, mapView = { Box(Modifier.fillMaxWidth().height(80.dp).testTag(WeatherBoardTags.MAP_VIEW)) }, section = section)
            }
        }
        compose.waitForIdle()
    }

    private fun tags(): List<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("board")), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun top(tag: String): Float = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
    private fun left(tag: String): Float = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
    private fun seg(id: String) = KitPartTags.segment(WeatherBoardTags.SECTIONS, id)

    private data class Item(val tag: String, val section: String)
    private fun items(): List<Item> {
        val a = parity.getJSONArray("items")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("tag"), it.getString("section")) }
    }

    /** Parity defects: every item drawn when its section is shown ("always" = in every section). */
    private fun parityDefects(list: List<Item>, m: WeatherBoard.Model = model()): List<String> {
        val out = ArrayList<String>()
        for (sec in WeatherBoard.SECTIONS) {
            show(m, sec)
            val t = tags().toSet()
            out += list.filter { (it.section == sec || it.section == "always") && it.tag !in t }.map { "$sec lacks ${it.tag}" }
        }
        return out
    }

    @Test fun `S1 Tables, Maps, Charts in that order on the shared segment component`() {
        assertEquals(listOf("tables", "maps", "charts"), WeatherBoard.SECTIONS)
        val declared = parity.getJSONArray("sections"); assertEquals(WeatherBoard.SECTIONS, (0 until declared.length()).map { declared.getString(it) })
        show(model())
        val t = tags()
        for (s in WeatherBoard.SECTIONS) assertTrue("segment $s", seg(s) in t)
        assertTrue(left(seg("tables")) < left(seg("maps")) && left(seg("maps")) < left(seg("charts")))
        // the segments sit under the Summary block, above the section; Tables is first
        assertTrue(top(WeatherBoardTags.PERSISTENT) < top(seg("tables")) && top(seg("tables")) < top(WeatherBoardTags.FORECAST))
        assertTrue(WeatherBoardTags.MAP !in t && WeatherBoardTags.CHARTS !in t)
        // a tap switches the section
        compose.onNodeWithTag(seg("charts"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertTrue(WeatherBoardTags.CHARTS in tags() && WeatherBoardTags.FORECAST !in tags())
        compose.onNodeWithTag(seg("maps"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertTrue(WeatherBoardTags.MAP in tags() && WeatherBoardTags.CHARTS !in tags())
        compose.onNodeWithTag(seg("tables"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertTrue(WeatherBoardTags.FORECAST in tags())
    }

    @Test fun `P1 field parity - every part drawn before 2106 is drawn in its section`() {
        val list = items()
        assertTrue(list.size >= 35)
        assertEquals(emptyList<String>(), parityDefects(list))
        // the texts the cards carried before are still drawn (Tables), the map link in Maps
        show(model(), WeatherBoard.TABLES)
        for (x in listOf("Precipitation", "Wind", "Humidity"))
            assertTrue("$x", compose.onAllNodesWithText(x, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // the metric cards before #2106 are all still in the order list
        val before = parity.getJSONArray("metrics_before"); val after = parity.getJSONArray("metrics_after")
        assertTrue(WeatherBoard.METRICS.containsAll((0 until before.length()).map { before.getString(it) }))
        assertEquals(WeatherBoard.METRICS, (0 until after.length()).map { after.getString(it) })
    }

    @Test fun `P1 mutations - a part in the wrong section or a dropped part is caught`() {
        assertNotEquals(emptyList<String>(), parityDefects(listOf(Item(WeatherBoardTags.MAP, "tables"))))
        assertNotEquals(emptyList<String>(), parityDefects(listOf(Item(WeatherBoardTags.FORECAST, "charts"))))
        assertNotEquals(emptyList<String>(), parityDefects(listOf(Item("wxboard:fc:section:dropped", "tables"))))
        // a board without a stored forecast loses the Tables card: caught
        assertNotEquals(emptyList<String>(), parityDefects(items(), model().copy(full = null)))
    }

    @Test fun `M1 metric cards in order with today's figures and cells`() {
        show(model(), WeatherBoard.TABLES)
        val t = tags()
        val ys = WeatherBoard.METRICS.map { id -> assertTrue("card $id", WeatherBoardTags.section(id) in t); top(WeatherBoardTags.section(id)) }
        assertEquals("cards top to bottom in METRICS order", ys.sorted(), ys)
        for (id in WeatherBoard.METRICS) {
            assertTrue("$id day figure", WeatherBoardTags.sectionDay(id) in t)
            assertEquals("$id cells", 24, t.count { it.startsWith("wxboard:fc:cell:$id:") })
        }
        // the Tides card names its high and low waters, the Swell card its height, period, direction and the waves
        assertTrue(compose.onAllNodesWithText("▲", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("▼", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("waves up to", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        val f = model().full!!
        val d = f.daily.first { it.date == LocalDate.of(2026, 12, 13) }
        assertTrue(compose.onAllNodesWithText("${Math.round(d.maxC!!)}° / ${Math.round(d.minC!!)}°", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `M2 inland and never fetched say so in the cards and in Chart 3`() {
        show(model(inland), WeatherBoard.TABLES)
        assertTrue(compose.onAllNodesWithText("No sea data here", useUnmergedTree = true).fetchSemanticsNodes().size >= 2)
        assertEquals(0, tags().count { it.startsWith("wxboard:fc:cell:tides:") || it.startsWith("wxboard:fc:cell:swell:") })
        show(model(inland), WeatherBoard.CHARTS)
        assertTrue(WeatherBoardTags.SEA_NONE in tags())
        assertTrue(compose.onAllNodesWithText("No sea data here", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        show(model(null), WeatherBoard.CHARTS)
        assertTrue(compose.onAllNodesWithText("Sea data not fetched yet", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        show(model(coast), WeatherBoard.CHARTS)
        assertTrue(WeatherBoardTags.SEA_NONE !in tags())
    }

    @Test fun `C1 the Charts section draws three charts with axes, scroll and legend`() {
        show(model(), WeatherBoard.CHARTS)
        val t = tags()
        for (c in listOf("meteo", "wind", "sea")) {
            val tag = WeatherBoardTags.chart(c)
            for (part in listOf(tag, "$tag:hours", "$tag:scroll", "$tag:legend", "$tag:panel:$c", "$tag:axis-left:$c", "$tag:axis-right:$c"))
                assertTrue("$part missing", part in t)
        }
        assertTrue(top(WeatherBoardTags.chart("meteo")) < top(WeatherBoardTags.chart("wind")) && top(WeatherBoardTags.chart("wind")) < top(WeatherBoardTags.chart("sea")))
        // the hour axis is wider than the screen: it scrolls
        val scroll = compose.onNodeWithTag(WeatherBoardTags.chart("meteo") + ":scroll", useUnmergedTree = true).fetchSemanticsNode()
        val hours = compose.onNodeWithTag(WeatherBoardTags.chart("meteo") + ":hours", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("hours ${hours.size.width} vs view ${scroll.size.width}", hours.size.width > scroll.size.width)
        for (x in listOf("Temperature °C", "Precipitation mm", "Wind km/h", "Sea level m", "Swell m", "Waves m", "Daylight", "Sunrise", "Sunset"))
            assertTrue("legend $x", compose.onAllNodesWithText(x, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Open-Meteo Marine", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // no forecast stored: the section says so
        show(model().copy(full = null), WeatherBoard.CHARTS)
        assertTrue(WeatherBoardTags.CHARTS_NONE in tags())
    }

    private fun shot(name: String) {
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val bmp = drawn!!
        val dir = File("build/board-shots").apply { mkdirs() }
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 7) for (y in 0 until bmp.height step 7) seen += bmp.getPixel(x, y)
        assertTrue("$name is blank (${seen.size} colours)", seen.size > 12)
    }

    @Test fun `W screenshots of Charts and Tables at A37 density`() {
        assertEquals(420, ctx.resources.displayMetrics.densityDpi)
        show(model(), WeatherBoard.CHARTS)
        shot("board-2106-weather-charts.png")
        show(model(), WeatherBoard.TABLES)
        shot("board-2106-weather-tables.png")
    }

    // ── #2106 first-open fetch ──────────────────────────────────────

    private fun showBoard() {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                WeatherBoard.Board()
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun tideCells() = tags().any { it.startsWith("wxboard:fc:cell:tides:") }

    @Test fun `F1 first open fetches at once, not fetched shows only while in flight`() {
        val stored = AtomicReference<WeatherSea.Extras?>(null)
        val gate = CountDownLatch(1); val calls = AtomicInteger()
        WeatherBoard.override = { model(stored.get()) }
        WeatherSea.fetcher = { _, la, lo ->
            assertEquals(lat, la, 1e-6); assertEquals(lon, lo, 1e-6)
            calls.incrementAndGet(); gate.await(20, TimeUnit.SECONDS); stored.set(coast); true
        }
        showBoard()
        compose.waitUntil(15_000) { calls.get() == 1 }
        compose.waitUntil(15_000) { shown("Sea data not fetched yet") }
        assertTrue("no Retry while the fetch is in flight", WeatherBoardTags.SEA_RETRY !in tags())
        assertFalse(tideCells())
        gate.countDown()
        compose.waitUntil(15_000) { tideCells() }
        assertFalse(shown("Sea data not fetched yet"))
        assertTrue(WeatherBoardTags.SEA_RETRY !in tags())
        assertEquals("one fetch per open", 1, calls.get())
    }

    @Test fun `F2 a failed fetch shows Retry, and Retry fetches again`() {
        val stored = AtomicReference<WeatherSea.Extras?>(null)
        val calls = AtomicInteger()
        WeatherBoard.override = { model(stored.get()) }
        WeatherSea.fetcher = { _, _, _ -> if (calls.incrementAndGet() == 1) false else { stored.set(coast); true } }
        showBoard()
        compose.waitUntil(15_000) { WeatherBoardTags.SEA_RETRY in tags() }
        assertTrue(shown("Sea data not fetched yet"))
        assertEquals(1, calls.get())
        compose.onAllNodesWithTag(WeatherBoardTags.SEA_RETRY, useUnmergedTree = true)[0].performScrollTo().performClick()
        compose.waitUntil(15_000) { tideCells() }
        assertEquals(2, calls.get())
        assertTrue(WeatherBoardTags.SEA_RETRY !in tags())
        assertFalse(shown("Sea data not fetched yet"))
    }

    @Test fun `F3 stored data opens without a fetch, and the decisions`() {
        val calls = AtomicInteger()
        WeatherBoard.override = { model(coast) }
        WeatherSea.fetcher = { _, _, _ -> calls.incrementAndGet(); true }
        showBoard()
        compose.waitUntil(15_000) { tideCells() }
        compose.waitForIdle()
        assertEquals(0, calls.get())
        // needsFetch: nothing stored, the sea never fetched, or no sunrise day
        assertTrue(WeatherSea.needsFetch(null))
        assertTrue(WeatherSea.needsFetch(coast.copy(seaState = WeatherSea.SeaState.NOT_FETCHED, sea = null)))
        assertTrue(WeatherSea.needsFetch(coast.copy(sun = emptyList())))
        assertFalse(WeatherSea.needsFetch(coast)); assertFalse(WeatherSea.needsFetch(inland))
        // note: "not fetched" only in flight (no Retry) or after a failure / no start (Retry)
        val F = WeatherSea.SeaFetch.values()
        for (f in F) assertEquals(WeatherSea.SeaNote.OK, WeatherSea.note(coast, true, f))
        for (f in F) assertEquals(WeatherSea.SeaNote.NO_SEA, WeatherSea.note(inland, false, f))
        assertEquals(WeatherSea.SeaNote.FETCHING, WeatherSea.note(null, false, WeatherSea.SeaFetch.RUNNING))
        assertEquals(WeatherSea.SeaNote.NOT_FETCHED_RETRY, WeatherSea.note(null, false, WeatherSea.SeaFetch.FAILED))
        assertEquals(WeatherSea.SeaNote.NOT_FETCHED_RETRY, WeatherSea.note(null, false, WeatherSea.SeaFetch.IDLE))
        val err = coast.copy(sea = null, seaState = WeatherSea.SeaState.ERROR, error = "x")
        assertEquals(WeatherSea.SeaNote.ERROR_RETRY, WeatherSea.note(err, false, WeatherSea.SeaFetch.IDLE))
        assertEquals(WeatherSea.SeaNote.FETCHING, WeatherSea.note(err, false, WeatherSea.SeaFetch.RUNNING))
    }
}
