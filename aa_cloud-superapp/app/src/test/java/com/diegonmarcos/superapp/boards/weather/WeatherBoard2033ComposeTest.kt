package com.diegonmarcos.superapp.boards.weather

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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

    private fun show(m: WeatherBoard.Model, badgeLine: (WeatherBadgeLines.Line) -> Boolean = { WeatherBoard.keptBadgeLine(it.id) }) {   // #2053 the app's own filter
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("root")) {
                WeatherBoard.Content(m, graphic = false, badgeLine = badgeLine)
            }
        }
        compose.waitForIdle()
    }

    /** The kept badge lines the board does not draw (by id, then by text). Empty = every kept line is on the board. */
    private fun missingBadgeLines(b: WeatherBadgeLines.Badge): List<String> {
        val t = tags()
        return b.lines.filter { WeatherBoard.keptBadgeLine(it.id) }.filter { l ->
            WeatherBoardTags.badge(l.id) !in t ||
                compose.onAllNodesWithText(l.text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }.map { it.id }
    }

    @Test fun `T1 every line the badge emits is on the board`() {
        val m = model(forecastState())
        assertTrue(m.badge.lines.map { it.id }.containsAll(listOf("title", "text", "hourly", "position", "subtext", "tap")))
        assertEquals(7, m.badge.lines.count { it.id.startsWith(WeatherBadgeLines.ROW) })
        show(m)
        assertEquals(emptyList<String>(), missingBadgeLines(m.badge))
        assertEquals(listOf("title", "text", "hourly"), m.badge.lines.map { it.id }.filter { WeatherBoard.keptBadgeLine(it) })
    }

    @Test fun `T2 mutation - a board that drops the hourly line goes red`() {
        val m = model(forecastState())
        show(m) { it.id != WeatherBadgeLines.HOURLY }
        assertEquals(listOf(WeatherBadgeLines.HOURLY), missingBadgeLines(m.badge))
    }

    @Test fun `T3 the badge keeps its button, the board's badge part keeps Weather only (2053)`() {
        val m = model(WeatherFace.State.NoLocation(WeatherLocation.Reason.LOCATION_OFF), withBody = false)
        assertTrue(m.badge.lines.any { it.id == WeatherBadgeLines.ACTION })
        show(m)
        assertEquals(emptyList<String>(), missingBadgeLines(m.badge))
        assertTrue(WeatherBoardTags.badge(WeatherBadgeLines.ACTION) !in tags())
        assertTrue(WeatherBoardTags.NO_DATA in tags())
    }

    @Test fun `T4 every field of the source is on the board`() {
        val m = model(forecastState())
        val f = m.full!!
        show(m)
        val t = tags()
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
        assertEquals(emptyList<String>(), want.filter { it !in t })
        // every key any hourly step carries is a column (instant and block)
        val hourlyKeys = f.hourly.flatMap { s -> s.instant.keys + s.blocks.flatMap { (b, x) -> (x.details.keys + x.summary.keys).map { "$b.$it" } } }.toSet()
        assertEquals(hourlyKeys, WeatherBoard.hourlyColumns(f).toSet())
        assertTrue(compose.onAllNodesWithText("not provided by MET Norway", useUnmergedTree = true).fetchSemanticsNodes().size >= 2)
        assertTrue(compose.onAllNodesWithText("HTTP 503 from api.met.no", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }
}
