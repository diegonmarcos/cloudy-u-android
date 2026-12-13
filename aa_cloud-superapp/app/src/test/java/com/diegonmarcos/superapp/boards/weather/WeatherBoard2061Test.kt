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
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import com.diegonmarcos.superapp.launcher.NotifCard
import com.diegonmarcos.superapp.launcher.NotifyFixtures
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * #2061 Notify > Boards > Weather (owner order).
 *   H1 the map is twice its #2053 height (260 -> 520 dp) and spans the Map table's full width
 *   R1 nothing is drawn after the map: the Map table is the board's last part and the map is the last thing in it (zero
 *      composables below the map's bottom edge, measured, tagged or not); the link to the site sits above the map
 *   R2 the removal is the one the parity fixture records: removed_2061 lists exactly WeatherBoard.REMOVED_2061, each absent,
 *      with or without a stored forecast; the kept parts (Summary + persistent card, Hourly / Daily, Map) are drawn
 *   R3 mutations through the board's afterMap seam: a removed part drawn after the map, or any other part, turns R1 / R2 red
 *   R4 the data behind the removed parts is not lost: the badge still emits every line, the parsed body still carries now,
 *      the hourly steps, the days and the units
 *   W  screenshot: app/build/board-shots/board-2061-weather.png
 * test-weather-board-2061.sh holds the sources to it with mutations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherBoard2061Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val body = WeatherBoard2061Test::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val parity = JSONObject(WeatherBoard2061Test::class.java.classLoader!!.getResource("parity/weather-board-parity.json")!!.readText())
        .getJSONObject("removed_2061")
    private val now = Instant.parse("2026-12-02T16:30:00Z")
    private val zone = ZoneId.of("Europe/Oslo")
    private val fix = WeatherLocation.Fix(59.9139, 10.7522, 1500f, now.toEpochMilli() - 600_000L, "network")

    @Before fun seed() {
        NotifyFixtures.install()
        ctx.getSharedPreferences("notify_badge_collapse", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun restore() { NotifyFixtures.uninstall() }

    private fun model(cached: Boolean = true): WeatherBoard.Model {
        val f = WeatherModel.parse(body, now, zone)!!
        val state = WeatherFace.State.Forecast(WeatherBadgeService.WeatherToday("Oslo", 59.9139, 10.7522, f), fix)
        val face = WeatherFace.of(ctx, state)
        val badge = WeatherBadgeLines.assemble(face, WeatherRows.rows(null), WeatherBadgeLines.hourly(f),
            WeatherFace.position(ctx, fix, now.toEpochMilli()), BadgeClick.weatherUrl(59.9139, 10.7522), face.action)
        return WeatherBoard.Model(badge, if (cached) WeatherFull.parse(body, now, zone) else null,
            if (cached) WeatherFixStore.Cached("Oslo", 59.9139, 10.7522, body, now.toEpochMilli() - 1_200_000L) else null,
            fix, WeatherFixStore.FetchError("HTTP 503 from api.met.no", now.toEpochMilli() - 86_400_000L), now.toEpochMilli(), zone, "Norway")
    }

    /** #2106 [section]: the graphics section shown (the map is the Maps section; nothing may follow it there). */
    private fun show(m: WeatherBoard.Model, realMap: Boolean = false, section: String = WeatherBoard.MAPS,
                     afterMap: @androidx.compose.runtime.Composable () -> Unit = {}) {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                if (realMap) WeatherBoard.Content(m, afterMap = afterMap, section = section)
                else WeatherBoard.Content(m, mapView = { u -> FakeMap(u) }, afterMap = afterMap, section = section)
            }
        }
        compose.waitForIdle()
    }

    @androidx.compose.runtime.Composable
    private fun FakeMap(u: String) {
        Box(Modifier.fillMaxWidth().height(WeatherMap.HEIGHT_DP.dp).background(Color(0xFF2A3B4C)).testTag(WeatherBoardTags.MAP_VIEW)) {
            Text("yr.no map: $u", color = Color.White)
        }
    }

    private fun tags(): List<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("board")), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    /** The map table's own parts: the only tags allowed after the Map table's tag (the link, then the map). */
    private val mapOwn = setOf(WeatherBoardTags.MAP_VIEW, WeatherBoardTags.MAP_LINK, WeatherBoardTags.MAP_NONE)

    /** Every node of the board (tagged or not, text or not) whose top edge lies at or below the map's bottom edge. */
    private fun belowMap(): List<String> {
        val nodes = compose.onAllNodes(hasAnyAncestor(hasTestTag("board")), useUnmergedTree = true).fetchSemanticsNodes()
        val map = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) in setOf(WeatherBoardTags.MAP_VIEW, WeatherBoardTags.MAP_NONE) }
            ?: return listOf("no map")
        val bottom = map.positionInRoot.y + map.size.height
        return nodes.filter { it.id != map.id && it.positionInRoot.y >= bottom - 0.5f }
            .map { n -> n.config.getOrNull(SemanticsProperties.TestTag) ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: "node ${n.id}" }
    }

    /** Defects: any part after the map that is not the map's own, and any removed part drawn anywhere. */
    private fun defects(): List<String> {
        val t = tags()
        val i = t.indexOf(WeatherBoardTags.MAP)
        val out = ArrayList<String>()
        if (i < 0) out += "no map table"
        else out += t.drop(i + 1).filter { it !in mapOwn }.map { "drawn after the map: $it" }
        out += belowMap().map { "drawn below the map: $it" }
        out += WeatherBoard.REMOVED_2061.filter { it in t }.map { "removed part drawn: $it" }
        return out
    }

    private fun removedFromFixture(): List<String> {
        val a = parity.getJSONArray("items")
        return (0 until a.length()).map { a.getJSONObject(it) }.onEach { assertEquals("removed", it.getString("status")) }.map { it.getString("tag") }
    }

    @Test fun `H1 the map is twice as high, full width`() {
        assertEquals(520, WeatherMap.HEIGHT_DP)
        assertEquals(2 * WeatherMap.HEIGHT_DP_2053, WeatherMap.HEIGHT_DP)
        assertEquals(260, parity.getJSONObject("map_height_dp").getInt("before"))
        assertEquals(WeatherMap.HEIGHT_DP, parity.getJSONObject("map_height_dp").getInt("after"))
        show(model(), realMap = true)
        val density = ctx.resources.displayMetrics.density
        val view = compose.onNodeWithTag(WeatherBoardTags.MAP_VIEW, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithTag(WeatherBoardTags.MAP, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("map height ${view.height} px != 520 dp", abs(view.height - 520 * density) < 2f)
        // full width: the map spans the table from one inner edge to the other (the table's own padding on each side)
        val inner = card.width - 2 * NotifCard.pad.value * density
        assertTrue("map width ${view.width} vs table ${card.width}", view.width >= inner - 2f && view.width <= card.width + 1f)
        assertTrue("the map is wider than half the screen", view.width > ctx.resources.displayMetrics.widthPixels / 2)
    }

    @Test fun `R1 R2 nothing after the map, exactly the recorded removal, the kept parts drawn`() {
        assertEquals(WeatherBoard.REMOVED_2061, removedFromFixture())
        assertEquals(WeatherBoardTags.MAP, parity.getString("after"))
        for (cached in listOf(true, false)) {
            show(model(cached))
            assertEquals("cached=$cached", emptyList<String>(), defects())
            val t = tags()
            val link = compose.onNodeWithTag(WeatherBoardTags.MAP_LINK, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
            // the map, or the no-position line in its place (without a stored forecast the last fix still places the map)
            val mapTag = if (WeatherBoardTags.MAP_VIEW in t) WeatherBoardTags.MAP_VIEW else WeatherBoardTags.MAP_NONE
            val map = compose.onNodeWithTag(mapTag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
            assertTrue("cached=$cached the link is above the map ($link vs $map)", link < map)
            val kept = listOf(WeatherBoardTags.PERSISTENT, WeatherBoardTags.SUMMARY, WeatherBoardTags.MAP, WeatherBoardTags.MAP_LINK) +
                (if (cached) listOf(WeatherBoardTags.MAP_VIEW) else emptyList())
            assertEquals("cached=$cached kept parts", emptyList<String>(), kept.filter { it !in t })
            assertTrue("the persistent card before the map", t.indexOf(WeatherBoardTags.PERSISTENT) < t.indexOf(WeatherBoardTags.MAP))
            // #2106 the forecast is kept in Tables, the section before Maps; nothing removed by #2061 is drawn there either
            show(model(cached), section = WeatherBoard.TABLES)
            val tt = tags()
            if (cached) assertTrue("cached=$cached the forecast is in Tables", WeatherBoardTags.FORECAST in tt &&
                tt.indexOf(WeatherBoardTags.PERSISTENT) < tt.indexOf(WeatherBoardTags.FORECAST))
            assertEquals("cached=$cached Tables", emptyList<String>(), WeatherBoard.REMOVED_2061.filter { it in tt })
            assertTrue(WeatherBoard.SECTIONS.indexOf(WeatherBoard.TABLES) < WeatherBoard.SECTIONS.indexOf(WeatherBoard.MAPS))
        }
    }

    @Test fun `R3 mutations - a part after the map is caught`() {
        for (tag in WeatherBoard.REMOVED_2061 + "wxboard:anything-new") {
            show(model()) { Box(Modifier.fillMaxWidth().height(10.dp).testTag(tag)) }
            val d = defects()
            assertTrue("$tag after the map was not caught: $d", d.contains("drawn after the map: $tag"))
            if (tag in WeatherBoard.REMOVED_2061) assertTrue(d.contains("removed part drawn: $tag"))
        }
    }

    @Test fun `R3b mutations - an untagged line under the map is caught`() {
        // planted: the shape of the removed note, a plain text with no tag, drawn after the map
        show(model()) { Text("Weather map by Yr, www.yr.no") }
        val d = defects()
        assertTrue("an untagged line under the map was not caught: $d", d.any { it.startsWith("drawn below the map:") && "yr.no" in it })
    }

    @Test fun `R4 the data behind the removed parts is not lost`() {
        val m = model()
        assertEquals(7, m.badge.lines.count { it.id.startsWith(WeatherBadgeLines.ROW) })
        assertTrue(m.badge.lines.map { it.id }.containsAll(listOf("title", "text", "hourly", "position", "subtext", "tap")))
        val f = m.full!!
        assertTrue(f.now != null && f.hourly.isNotEmpty() && f.daily.isNotEmpty() && f.units.isNotEmpty())
        assertTrue(WeatherBoard.hourlyColumns(f).isNotEmpty())
    }

    @Test fun `W screenshot of the Weather board`() {
        show(model())
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val dir = File("build/board-shots").apply { mkdirs() }
        File(dir, "board-2061-weather.png").outputStream().use { drawn!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
