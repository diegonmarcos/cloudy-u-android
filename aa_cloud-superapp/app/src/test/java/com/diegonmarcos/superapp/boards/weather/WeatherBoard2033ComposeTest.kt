package com.diegonmarcos.superapp.boards.weather

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * #2033 point 5 and amendment 2: Notify > Boards > Weather is the FULL data view, a superset of the persistent badge.
 *
 *   T1 badge-to-board parity: every line id the badge emits for a fake State that the board keeps (#2053 owner order: the
 *      Weather and Hourly lines, WeatherBoard.BADGE_KEPT) is drawn on the board, with its text; the badge still emits all
 *   T2 mutation: a board that drops one kept badge line (the hourly line) is caught by the same check
 *   T3 the badge with a button (no position): the badge still emits the button; #2053 the board's badge part keeps only
 *      Weather (title and text) and draws no button line (the persistent card above has it)
 *   T4 full source data: every instant key now, every block key now, every hourly column, every day, every unit,
 *      and the fields the source does not publish read "not provided by MET Norway" (recorded fixture = fake source)
 * #2061 (owner order, owner-named removal recorded in parity/weather-board-parity.json removed_2061): the board draws nothing
 * after the map, so the badge part and the full source tables are gone from it. T1-T4 now hold that removal from the 2033
 * side: the badge still emits every line and the parsed body still carries every field (no data lost at the source), while
 * the board draws none of those parts; T2 is the mutation (a part drawn after the map is caught). WeatherBoard2061Test holds
 * the rest (map height, order, fixture).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WeatherBoard2033ComposeTest : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val body = WeatherBoard2033ComposeTest::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val now = Instant.parse("2026-12-02T16:30:00Z")
    private val zone = ZoneId.of("Europe/Oslo")
    private val fix = WeatherLocation.Fix(59.9139, 10.7522, 1500f, now.toEpochMilli() - 600_000L, "network")

    private fun forecastState(): WeatherFace.State {
        val f = WeatherModel.parse(body, now, zone)!!
        return WeatherFace.State.Forecast(WeatherBadgeService.WeatherToday("Oslo", 59.9139, 10.7522, f), fix)
    }

    /** The badge as WeatherBadgeService posts it for [state]: every row, the hourly line on. */
    private fun badge(state: WeatherFace.State): WeatherBadgeLines.Badge {
        val face = WeatherFace.of(ctx, state)
        val today = (state as? WeatherFace.State.Forecast)?.today
        val hourly = today?.forecast?.takeIf { it.hours.isNotEmpty() }?.let { WeatherBadgeLines.hourly(it) }
        val pos = (state as? WeatherFace.State.Forecast)?.fix?.let { WeatherFace.position(ctx, it, now.toEpochMilli()) }
        return WeatherBadgeLines.assemble(face, WeatherRows.rows(null), hourly, pos, BadgeClick.weatherUrl(today?.lat, today?.lon), face.action)
    }

    private fun model(state: WeatherFace.State, withBody: Boolean = true) = WeatherBoard.Model(
        badge = badge(state),
        full = if (withBody) WeatherFull.parse(body, now, zone) else null,
        cached = if (withBody) WeatherFixStore.Cached("Oslo", 59.9139, 10.7522, body, now.toEpochMilli() - 1_200_000L) else null,
        fix = fix,
        error = WeatherFixStore.FetchError("HTTP 503 from api.met.no", now.toEpochMilli() - 86_400_000L),
        nowMs = now.toEpochMilli(), zone = zone,
    )

    private fun tags(): Set<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("root")), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }.toSet()

    /** #2106 [section]: the graphics section shown (Tables | Maps | Charts); the afterMap seam is drawn in Maps. */
    private fun show(m: WeatherBoard.Model, section: String = WeatherBoard.MAPS, afterMap: @androidx.compose.runtime.Composable () -> Unit = {}) {
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("root")) {
                WeatherBoard.Content(m, mapView = { Box(Modifier.testTag(WeatherBoardTags.MAP_VIEW)) }, afterMap = afterMap, section = section)
            }
        }
        compose.waitForIdle()
    }

    /** #2061 the badge lines the board still draws (by id). Empty = the badge part is gone, as ordered. */
    private fun drawnBadgeLines(b: WeatherBadgeLines.Badge): List<String> {
        val t = tags()
        return b.lines.filter { WeatherBoardTags.badge(it.id) in t }.map { it.id }
    }

    @Test fun `T1 the badge emits every line, the board draws none of them (2061)`() {
        val m = model(forecastState())
        assertTrue(m.badge.lines.map { it.id }.containsAll(listOf("title", "text", "hourly", "position", "subtext", "tap")))
        assertEquals(7, m.badge.lines.count { it.id.startsWith(WeatherBadgeLines.ROW) })
        for (sec in WeatherBoard.SECTIONS) {                      // #2106 in every section
            show(m, sec)
            assertEquals(sec, emptyList<String>(), drawnBadgeLines(m.badge))
            assertTrue(sec, WeatherBoardTags.card("badge") !in tags())
        }
    }

    @Test fun `T2 mutation - a badge line drawn after the map goes red`() {
        val m = model(forecastState())
        show(m) { Text("x", Modifier.testTag(WeatherBoardTags.badge(WeatherBadgeLines.HOURLY))) }
        assertEquals(listOf(WeatherBadgeLines.HOURLY), drawnBadgeLines(m.badge))
    }

    @Test fun `T3 the badge keeps its button, the board draws neither it nor the no-data card (2061)`() {
        val m = model(WeatherFace.State.NoLocation(WeatherLocation.Reason.LOCATION_OFF), withBody = false)
        assertTrue(m.badge.lines.any { it.id == WeatherBadgeLines.ACTION })
        for (sec in WeatherBoard.SECTIONS) {                      // #2106 in every section
            show(m, sec)
            assertEquals(sec, emptyList<String>(), drawnBadgeLines(m.badge))
            assertTrue(sec, WeatherBoardTags.NO_DATA !in tags())
        }
    }

    @Test fun `T4 the source still carries every field, the board draws none of the source tables (2061)`() {
        val m = model(forecastState())
        val f = m.full!!
        val want = ArrayList<String>()
        val nowStep = f.now!!
        want += nowStep.instant.keys.map { WeatherBoardTags.now(it) }
        for ((b, blk) in nowStep.blocks) want += (blk.details.keys + blk.summary.keys).map { WeatherBoardTags.nowBlock(b, it) }
        want += WeatherBoard.hourlyColumns(f).map { WeatherBoardTags.hourlyColumn(it) }
        want += f.hourly.indices.map { WeatherBoardTags.hourlyRow(it) }
        want += f.daily.map { WeatherBoardTags.dailyRow(it.date.toString()) }
        want += WeatherBoard.DAILY_COLUMNS.map { WeatherBoardTags.dailyColumn(it) }
        want += f.units.keys.map { WeatherBoardTags.unit(it) }
        want += listOf("name", "product", "request", "place", "coords", "fix", "fetched", "updated", "error", "steps").map { WeatherBoardTags.source(it) }
        want += listOf("visibility", "air_quality_index").map { WeatherBoardTags.missing(it) }
        // the parsed body still carries every field (nothing lost at the source) ...
        assertTrue(want.size > 40)
        val hourlyKeys = f.hourly.flatMap { s -> s.instant.keys + s.blocks.flatMap { (b, x) -> (x.details.keys + x.summary.keys).map { "$b.$it" } } }.toSet()
        assertEquals(hourlyKeys, WeatherBoard.hourlyColumns(f).toSet())
        assertTrue(WeatherFull.ordered(nowStep.instant.keys).isNotEmpty() && f.units.isNotEmpty())
        // ... and the board draws none of the removed tables nor any of their fields (#2061), in any section (#2106)
        for (sec in WeatherBoard.SECTIONS) {
            show(m, sec)
            val t = tags()
            assertEquals(sec, emptyList<String>(), want.filter { it in t })
            for (x in listOf("now", "missing", "hourly", "daily", "source")) assertTrue("$sec: $x drawn", WeatherBoardTags.card(x) !in t)
            assertTrue(sec, compose.onAllNodesWithText("not provided by MET Norway", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
            assertTrue(sec, compose.onAllNodesWithText("HTTP 503 from api.met.no", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        }
    }
}
