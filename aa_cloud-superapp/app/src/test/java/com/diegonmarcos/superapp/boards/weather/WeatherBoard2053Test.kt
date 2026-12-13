package com.diegonmarcos.superapp.boards.weather

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import com.diegonmarcos.superapp.launcher.NotifyFixtures
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import com.diegonmarcos.superapp.notificationcenter.PlaceName
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * #2053 Notify > Boards > Weather (owner order).
 *   P1 field parity of the badge part against parity/weather-board-parity.json: every item `kept` (Weather = title and text,
 *      Hourly) is drawn with its text, every item `removed` is absent; the fixture names every line the badge emits and its
 *      kept set is WeatherBoard.BADGE_KEPT. Mutations: a board that still draws every line, and one that drops Hourly, are red
 *   S1 the first table is titled Summary with city and country, coordinates (3 decimals) and the last update (time + age),
 *      inside the first block, above the persistent card. Mutations: no country, a coordinates-only place, another update
 *      time, another position are each caught
 *   M1 the third table is the Map: after Hourly / Daily, before the badge part; the map is loaded on
 *      https://www.yr.no/en/map/weather/<lat>,<lon> of the board's own position; the link opens that page in the browser.
 *      Mutations: another position changes the URL; no position draws no map and says so
 *   M2 WeatherMap.url / point (pure): rounding, signs, the fix fallback, invalid positions; PlaceName.country cache
 *   M3 the real map view (CloudWeb BROWSER) is built in the board
 *   W  screenshot: app/build/board-shots/board-2053-weather.png
 * #2061 (owner order, owner-named removal, parity fixture removed_2061): the whole badge part went with everything after the
 * map, so P1 now proves that part is absent (every item of the 2053 record, kept ones included) while the fixture still names
 * every line the badge emits; M1's order ends at the map (WeatherBoard2061Test holds the rest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherBoard2053Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val body = WeatherBoard2053Test::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val parity = JSONObject(WeatherBoard2053Test::class.java.classLoader!!.getResource("parity/weather-board-parity.json")!!.readText())
    private val now = Instant.parse("2026-12-02T16:30:00Z")          // 17:30 in Oslo
    private val zone = ZoneId.of("Europe/Oslo")
    private val fix = WeatherLocation.Fix(59.9139, 10.7522, 1500f, now.toEpochMilli() - 600_000L, "network")
    private val savedMs = now.toEpochMilli() - 1_200_000L               // 17:10, 20 min ago

    @Before fun seed() {
        NotifyFixtures.install()
        ctx.getSharedPreferences("notify_badge_collapse", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun restore() { NotifyFixtures.uninstall() }

    private fun forecastState(): WeatherFace.State {
        val f = WeatherModel.parse(body, now, zone)!!
        return WeatherFace.State.Forecast(WeatherBadgeService.WeatherToday("Oslo", 59.9139, 10.7522, f), fix)
    }

    private fun model(place: String = "Oslo", lat: Double = 59.9139, lon: Double = 10.7522, country: String? = "Norway",
                      saved: Long = savedMs, cached: Boolean = true, withFix: Boolean = true): WeatherBoard.Model {
        val state = forecastState()
        val face = WeatherFace.of(ctx, state)
        val today = (state as WeatherFace.State.Forecast).today
        val badge = WeatherBadgeLines.assemble(face, WeatherRows.rows(null), WeatherBadgeLines.hourly(today.forecast),
            WeatherFace.position(ctx, fix, now.toEpochMilli()), BadgeClick.weatherUrl(today.lat, today.lon), face.action)
        return WeatherBoard.Model(badge, WeatherFull.parse(body, now, zone),
            if (cached) WeatherFixStore.Cached(place, lat, lon, body, saved) else null, if (withFix) fix else null, null,
            now.toEpochMilli(), zone, country)
    }

    private val mapUrls = ArrayList<String>()

    /** #2106 [section]: the graphics section shown; the map tests read the Maps section. */
    private fun show(m: WeatherBoard.Model, realMap: Boolean = false, section: String = WeatherBoard.MAPS,
                     afterMap: @androidx.compose.runtime.Composable () -> Unit = {}) {
        mapUrls.clear()
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                if (realMap) WeatherBoard.Content(m, afterMap = afterMap, section = section)                   // the app's own map view
                else WeatherBoard.Content(m, mapView = { u -> FakeMap(u) }, afterMap = afterMap, section = section)
            }
        }
        compose.waitForIdle()
    }

    /** The map seam in the JVM: records the URL the board asks for and draws a box where the web view goes. */
    @androidx.compose.runtime.Composable
    private fun FakeMap(u: String) {
        mapUrls += u
        Box(Modifier.fillMaxWidth().height(WeatherMap.HEIGHT_DP.dp).background(Color(0xFF2A3B4C)).testTag(WeatherBoardTags.MAP_VIEW)) {
            Text("yr.no map: $u", color = Color.White)
        }
    }

    private fun tagsUnder(root: String): List<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag(root)), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text }.orEmpty()

    private data class Item(val id: String, val kept: Boolean)

    private fun items(): List<Item> {
        val a = parity.getJSONArray("items")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.getString("id"), it.getString("status") == "kept") }
    }

    /** #2061 parity defects of the board against the fixture: any item of the 2053 badge part still drawn (the part is gone). */
    private fun parityDefects(): List<String> {
        val t = tagsUnder("board").toSet()
        val out = items().filter { WeatherBoardTags.badge(it.id) in t }.map { "${it.id} still drawn" }
        return if (WeatherBoardTags.card("badge") in t) out + "the badge part still drawn" else out
    }

    @Test fun `P1 the badge part is gone (2061), the fixture still names every line the badge emits`() {
        val m = model()
        // the fixture names every line the badge emits (forecast with rows, and the button of the no-position badge)
        val emitted = m.badge.lines.map { it.id } + WeatherBadgeLines.ACTION
        assertEquals(emptyList<String>(), emitted.filter { id -> items().none { it.id == id } })
        assertEquals(WeatherBoard.BADGE_KEPT, items().filter { it.kept }.map { it.id })
        assertEquals(listOf("title", "text", "hourly"), WeatherBoard.BADGE_KEPT)
        assertEquals(11, items().count { !it.kept })   // 7 day rows, position, button, info line, tap
        // #2061 the whole part is recorded as removed after the map
        val removed = parity.getJSONObject("removed_2061").getJSONArray("items")
        assertTrue((0 until removed.length()).any { removed.getJSONObject(it).getString("tag") == parity.getString("part") })
        show(m)
        assertEquals(emptyList<String>(), parityDefects())
        // the badge itself still emits every line (the removal is the board's, not the badge's)
        assertEquals(7, m.badge.lines.count { it.id.startsWith(WeatherBadgeLines.ROW) })
    }

    @Test fun `P1 mutation - a board that still draws a badge line goes red`() {
        val m = model()
        show(m) { Text("x", Modifier.testTag(WeatherBoardTags.badge(WeatherBadgeLines.HOURLY))) }
        assertEquals(listOf("hourly still drawn"), parityDefects())
    }

    @Test fun `P1 mutation - a board that still draws the badge part goes red`() {
        show(model()) { Box(Modifier.testTag(WeatherBoardTags.card("badge"))) }
        assertEquals(listOf("the badge part still drawn"), parityDefects())
    }

    /** What the Summary title must read for [m]; empty = the drawn title line is right. */
    private fun summaryDefects(want: Map<String, String>): List<String> = want.mapNotNull { (k, v) ->
        val got = if (k == "title") textOf(WeatherBoardTags.SUMMARY_TITLE) else textOf(WeatherBoardTags.summary(k))
        if (v in got) null else "$k: '$got' lacks '$v'"
    }

    private val wantOslo = mapOf("title" to "Summary", "place" to "Oslo, Norway", "coords" to "59.914, 10.752", "updated" to "17:10 (20 min ago)")

    @Test fun `S1 the first table is titled Summary with place, country, coordinates and the last update`() {
        show(model())
        assertEquals(emptyList<String>(), summaryDefects(wantOslo))
        assertEquals("Summary", textOf(WeatherBoardTags.SUMMARY_TITLE))
        // the title is the first thing of the first block, above the persistent card
        val order = tagsUnder("board")
        assertEquals(WeatherBoardTags.PERSISTENT, order.first())
        assertEquals(WeatherBoardTags.SUMMARY, order[1])
        val inFirst = tagsUnder(WeatherBoardTags.PERSISTENT)
        assertTrue(inFirst.indexOf(WeatherBoardTags.SUMMARY_TITLE) < inFirst.indexOf(com.diegonmarcos.superapp.launcher.BadgeCardTags.card(WeatherBadgeService.BADGE_ID)))
    }

    @Test fun `S1 mutations - a wrong or missing field in the title is caught`() {
        show(model(country = null))
        assertNotEquals(emptyList<String>(), summaryDefects(wantOslo))
        assertTrue(textOf(WeatherBoardTags.summary("place")) == "Oslo")
        show(model(place = "59.91, 10.75"))                         // a coordinates fallback is not a city
        assertEquals("Norway", textOf(WeatherBoardTags.summary("place")))
        assertNotEquals(emptyList<String>(), summaryDefects(wantOslo))
        show(model(saved = savedMs - 3_600_000L))
        assertNotEquals(emptyList<String>(), summaryDefects(wantOslo))
        assertTrue(textOf(WeatherBoardTags.summary("updated")).contains("16:10 (1 h 20 min ago)"))
        show(model(lat = 48.8566, lon = 2.3522, place = "Paris", country = "France"))
        assertNotEquals(emptyList<String>(), summaryDefects(wantOslo))
        assertTrue(textOf(WeatherBoardTags.summary("coords")).contains("48.857, 2.352"))
        show(model(cached = false, withFix = false, country = null))
        assertTrue(textOf(WeatherBoardTags.summary("updated")).contains("not updated yet"))
        assertTrue(textOf(WeatherBoardTags.summary("place")).contains("not known"))
    }

    @Test fun `M1 the third table is the yr no map pinned on our position, with a link to the site`() {
        // #2106 the forecast is the Tables section, the map the Maps section after it (Tables | Maps | Charts)
        show(model(), section = WeatherBoard.TABLES)
        val tablesOrder = tagsUnder("board")
        assertTrue(tablesOrder.indexOf(WeatherBoardTags.PERSISTENT) in 0 until tablesOrder.indexOf(WeatherBoardTags.FORECAST))
        assertEquals(listOf(WeatherBoard.TABLES, WeatherBoard.MAPS, WeatherBoard.CHARTS), WeatherBoard.SECTIONS)
        show(model())
        val order = tagsUnder("board")
        val iP = order.indexOf(WeatherBoardTags.PERSISTENT)
        val iM = order.indexOf(WeatherBoardTags.MAP)
        // #2061 the map is the last table: nothing but its own parts after it
        val after = order.drop(iM + 1).filter { it !in setOf(WeatherBoardTags.MAP_VIEW, WeatherBoardTags.MAP_LINK) }
        assertTrue("order $iP $iM, after the map: $after", iP in 0 until iM && after.isEmpty())
        val want = "https://www.yr.no/en/map/weather/59.914,10.752"
        assertEquals(listOf(want), mapUrls.distinct())
        assertTrue(WeatherBoardTags.MAP_VIEW in order)
        // #2061 the URL line under the map is removed (owner order); the link opens the same address
        assertTrue(WeatherBoardTags.MAP_URL !in order)
        compose.onNodeWithTag(WeatherBoardTags.MAP_LINK, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        val i = shadowOf(ctx).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals(want, i.dataString)
    }

    @Test fun `M1 mutations - the map follows the position and is not drawn without one`() {
        show(model(lat = -33.8688, lon = 151.2093, place = "Sydney", country = "Australia"))
        assertEquals(listOf("https://www.yr.no/en/map/weather/-33.869,151.209"), mapUrls.distinct())
        show(model(cached = false))                                  // no stored forecast: the last fix
        assertEquals(listOf("https://www.yr.no/en/map/weather/59.914,10.752"), mapUrls.distinct())
        show(model(cached = false, withFix = false))
        assertEquals(emptyList<String>(), mapUrls)
        val t = tagsUnder("board")
        assertTrue(WeatherBoardTags.MAP_NONE in t && WeatherBoardTags.MAP_VIEW !in t && WeatherBoardTags.MAP_LINK in t)
        compose.onNodeWithTag(WeatherBoardTags.MAP_LINK, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(WeatherMap.SITE, shadowOf(ctx).nextStartedActivity.dataString)
    }

    @Test fun `M2 the map URL carries the coordinates`() {
        assertEquals("https://www.yr.no/en/map/weather/48.857,2.352", WeatherMap.url(48.85661, 2.35222))
        assertEquals("https://www.yr.no/en/map/weather/-33.869,151.209", WeatherMap.url(-33.8688, 151.2093))
        assertEquals("https://www.yr.no/en/map/weather", WeatherMap.SITE)
        assertNotEquals(WeatherMap.url(59.9139, 10.7522), WeatherMap.url(59.9139, 10.7622))
        assertEquals(59.9139 to 10.7522, WeatherMap.point(model()))
        assertEquals(fix.lat to fix.lon, WeatherMap.point(model(cached = false)))
        assertNull(WeatherMap.point(model(cached = false, withFix = false)))
        assertEquals(fix.lat to fix.lon, WeatherMap.point(model(lat = Double.NaN, lon = Double.NaN)))
        assertEquals(fix.lat to fix.lon, WeatherMap.point(model(lat = 0.0, lon = 0.0)))
    }

    @Test fun `M2 the country is cached per cell and never a coordinates string`() {
        val store = HashMap<String, String>()
        val cache = object : PlaceName.Cache { override fun get(cell: String) = store[cell]; override fun put(cell: String, city: String) { store[cell] = city } }
        var calls = 0
        val src = object : PlaceName.Source { override fun lookup(lat: Double, lon: Double): String? { calls++; return "Norway" } }
        assertEquals("Norway", PlaceName.country(59.9139, 10.7522, src, cache))
        assertEquals("Norway", PlaceName.country(59.9140, 10.7521, src, cache))
        assertEquals(1, calls)
        val none = object : PlaceName.Source { override fun lookup(lat: Double, lon: Double): String? = "59.91, 10.75" }
        assertNull(PlaceName.country(1.0, 1.0, none, cache))
        assertNull(PlaceName.country(2.0, 2.0, object : PlaceName.Source { override fun lookup(lat: Double, lon: Double): String? = null }, cache))
    }

    @Test fun `M3 the real map view is built in the board`() {
        show(model(), realMap = true)
        assertTrue(WeatherBoardTags.MAP_VIEW in tagsUnder("board"))
    }

    @Test fun `W screenshot of the Weather board`() {
        show(model())
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val bmp = drawn!!
        val dir = File("build/board-shots").apply { mkdirs() }
        File(dir, "board-2053-weather.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 9) for (y in 0 until bmp.height step 9) seen += bmp.getPixel(x, y)
        assertTrue("board-2053-weather.png is blank (${seen.size} colours)", seen.size > 8)
    }
}
