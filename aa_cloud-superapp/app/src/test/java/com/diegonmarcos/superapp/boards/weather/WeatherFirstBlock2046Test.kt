package com.diegonmarcos.superapp.boards.weather

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.daytimelines.WeatherRows
import com.diegonmarcos.superapp.launcher.BadgeCardTags
import com.diegonmarcos.superapp.launcher.BadgeCards
import com.diegonmarcos.superapp.launcher.NotifyFixtures
import com.diegonmarcos.superapp.notificationcenter.BadgeClick
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeLines
import com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService
import com.diegonmarcos.superapp.notificationcenter.WeatherFace
import com.diegonmarcos.superapp.notificationcenter.WeatherFixStore
import com.diegonmarcos.superapp.notificationcenter.WeatherLocation
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.ZoneId

/**
 * #2046 Notify > Boards > Weather.
 *   W1 identity by render: the board's first block IS the Notify > Persistent cards > Weather card: drawn side by side from
 *      one model, its expanded view has the very same tags and texts as the Persistents page's (every field and action);
 *      mutation: a re-implementation of the card (same tag, one field less) is caught
 *   W2 identity by source: WeatherBoard draws BoardBadgeBody(weather) first, which draws BadgeCard; mutations red
 *   W3 Hourly / Daily in the reference layout on the recorded MET answer: Now header, 24 hours in the strip and in each
 *      section, 7 day chips; a chip tap switches the strip and the sections to that day; the #2033 content stays below
 *   W4 screenshot: app/build/board-shots/board-2046-weather.png
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherFirstBlock2046Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val body = WeatherFirstBlock2046Test::class.java.classLoader!!.getResource("weather/met-complete-oslo-2026-12-02.json")!!.readText()
    private val now = Instant.parse("2026-12-02T16:30:00Z")
    private val zone = ZoneId.of("Europe/Oslo")
    private val fix = WeatherLocation.Fix(59.9139, 10.7522, 1500f, now.toEpochMilli() - 600_000L, "network")

    @Before fun seed() {
        NotifyFixtures.install()
        ctx.getSharedPreferences("notify_badge_collapse", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun restore() { NotifyFixtures.uninstall() }

    private fun model(): WeatherBoard.Model {
        val f = WeatherModel.parse(body, now, zone)!!
        val state = WeatherFace.State.Forecast(WeatherBadgeService.WeatherToday("Oslo", 59.9139, 10.7522, f), fix)
        val face = WeatherFace.of(ctx, state)
        val badge = WeatherBadgeLines.assemble(face, WeatherRows.rows(null), WeatherBadgeLines.hourly(f),
            WeatherFace.position(ctx, fix, now.toEpochMilli()), BadgeClick.weatherUrl(59.9139, 10.7522), face.action)
        return WeatherBoard.Model(badge, WeatherFull.parse(body, now, zone),
            WeatherFixStore.Cached("Oslo", 59.9139, 10.7522, body, now.toEpochMilli() - 1_200_000L), fix, null, now.toEpochMilli(), zone)
    }

    private fun signature(n: SemanticsNode, out: MutableList<String> = mutableListOf()): List<String> {
        n.config.getOrNull(SemanticsProperties.TestTag)?.let { out += "tag:$it" }
        n.config.getOrNull(SemanticsProperties.Text)?.let { out += "text:" + it.joinToString("|") { t -> t.text } }
        for (c in n.children) signature(c, out)
        return out
    }

    private fun tagsUnder(root: String): List<String> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag(root)), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private val id = WeatherBadgeService.BADGE_ID

    /** The Persistents page and the board side by side; returns (persistents signature, board first-block signature). */
    private fun sideBySide(mutate: Boolean = false): Pair<List<String>, List<String>> {
        val m = model()
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.testTag("persistents")) { BadgeCards(summary = false) }
                Column(Modifier.testTag("board")) {
                    if (!mutate) WeatherBoard.Content(m)
                    // what a copy looks like: same tag, the headline only
                    else WeatherBoard.Content(m, persistentCard = {
                        Column(Modifier.testTag(BadgeCardTags.card(WeatherBadgeService.BADGE_ID))) { Text("18° · 💧20%") }
                    })
                }
            }
        }
        compose.waitForIdle()
        fun pair(): Pair<List<String>, List<String>> {
            val nodes = compose.onAllNodesWithTag(BadgeCardTags.card(id), useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals("one Weather card on Persistents and one on the board", 2, nodes.size)
            return signature(nodes[0]) to signature(nodes[1])
        }
        // the card's day timelines load their forecast off the main thread, each instance on its own: compare once both
        // have settled (the same model then draws the same card), never a half-loaded one against a loaded one
        if (!mutate) runCatching {
            compose.waitUntil(15_000) { pair().let { (a, b) -> a.none { "loading" in it } && b.none { "loading" in it } } }
        }
        compose.waitForIdle()
        return pair()
    }

    @Test fun `W1 the first block is the persistent Weather card itself`() {
        val (persistents, board) = sideBySide()
        assertEquals(persistents, board)
        assertTrue("tag:${BadgeCardTags.title(id)}" in board)
        assertTrue("tag:${BadgeCardTags.weatherDetailToggle(id)}" in board)
        // first: the persistent block precedes every other block of the board
        val order = tagsUnder("board")
        assertEquals(WeatherBoardTags.PERSISTENT, order.first())
        assertTrue(order.indexOf(WeatherBoardTags.FORECAST) > order.indexOf(BadgeCardTags.card(id)))
        // #2061 nothing after the map: the badge part is gone; #2106 the map is the Maps section, after Tables (the forecast)
        assertTrue(WeatherBoardTags.card("badge") !in order)
        val tables = order.indexOf(com.diegonmarcos.superapp.uikit.KitPartTags.segment(WeatherBoardTags.SECTIONS, WeatherBoard.TABLES))
        val maps = order.indexOf(com.diegonmarcos.superapp.uikit.KitPartTags.segment(WeatherBoardTags.SECTIONS, WeatherBoard.MAPS))
        assertTrue("sections $tables $maps", tables >= 0 && maps > tables && order.indexOf(WeatherBoardTags.FORECAST) > maps)
    }

    @Test fun `W1 mutation - a re-implemented card is caught`() {
        val (persistents, board) = sideBySide(mutate = true)
        assertNotEquals(persistents, board)
    }

    @Test fun `W2 the board calls the Persistents renderer, by source`() {
        val src = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp/boards/weather/WeatherBoard.kt").readText()
        val panels = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp/launcher/BoardsStatusPanels.kt").readText()
        fun violations(board: String, body: String): List<String> = buildList {
            if (!board.contains("fun PersistentCard() = com.diegonmarcos.superapp.launcher.BoardBadgeBody(WeatherBadgeService.BADGE_ID)"))
                add("PersistentCard is not BoardBadgeBody(weather)")
            if (!board.contains("persistentCard: @Composable () -> Unit = { PersistentCard() }")) add("the board's default first block is not PersistentCard")
            val content = board.substringAfter("fun Content(").substringBefore("Forecast(it, m.nowMs, m.zone, m.extras, seaFetch, onRetrySea)")
            if (!content.contains("persistentCard()")) add("Content does not draw the persistent card before the forecast")
            val bb = body.substringAfter("internal fun BoardBadgeBody(")
            if (!bb.contains("BadgeCard(data)")) add("BoardBadgeBody does not draw BadgeCard")
            if (!bb.contains("BadgeCardData.read(ctx, badge)")) add("BoardBadgeBody does not read BadgeCardData")
        }
        assertEquals(emptyList<String>(), violations(src, panels))
        val mutations = mapOf(
            "own renderer" to (src.replace("com.diegonmarcos.superapp.launcher.BoardBadgeBody(WeatherBadgeService.BADGE_ID)", "Text(\"18°\")") to panels),
            "card moved below the forecast" to (src.replace("                persistentCard()\n", "\n").also { check(it != src) } to panels),   // #2053 the call sits under the Summary title
            "BoardBadgeBody stops drawing BadgeCard" to (src to panels.replace("BadgeCard(data)", "Text(data.headline)")),
        )
        for ((name, m) in mutations) assertTrue("mutation '$name' was not caught", violations(m.first, m.second).isNotEmpty())
    }

    private fun showBoard(m: WeatherBoard.Model) {
        showKit {
            Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp).verticalScroll(rememberScrollState()).testTag("board")) {
                WeatherBoard.Content(m)
            }
        }
        compose.waitForIdle()
    }

    @Test fun `W3 hourly and daily in the reference layout, a day chip switches the hours`() {
        val m = model()
        showBoard(m)
        val t = tagsUnder("board").toSet()
        for (x in listOf(WeatherBoardTags.NOW_HEADER, WeatherBoardTags.NOW_TEMP, WeatherBoardTags.NOW_CONDITION, WeatherBoardTags.NOW_FEELS,
                WeatherBoardTags.HOUR_STRIP, WeatherBoardTags.CHIPS)) assertTrue("$x missing", x in t)
        assertEquals(24, t.count { it.startsWith("wxboard:fc:hour:") })
        for (s in listOf("precip", "wind", "humidity")) {
            assertTrue(WeatherBoardTags.sectionDay(s) in t)
            assertEquals("$s cells", 24, t.count { it.startsWith("wxboard:fc:cell:$s:") })
        }
        assertEquals(7, t.count { it.startsWith("wxboard:fc:day:") || it.startsWith("wxboard:fc:day-selected:") })
        assertTrue(WeatherBoardTags.chipSelected(0) in t)
        // #2061 (owner-named removal, parity fixture removed_2061): the #2033 content that sat after the map is gone
        for (x in listOf(WeatherBoardTags.card("badge"), WeatherBoardTags.card("now"), WeatherBoardTags.card("hourly"),
                WeatherBoardTags.card("daily"), WeatherBoardTags.card("source"))) assertTrue("$x still drawn", x !in t)
        // a chip switches the strip and the sections to that day (Dec 7: four 6-hourly steps)
        compose.onNodeWithTag(WeatherBoardTags.chip(5), useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        val t2 = tagsUnder("board").toSet()
        assertTrue(WeatherBoardTags.chipSelected(5) in t2)
        assertEquals(4, t2.count { it.startsWith("wxboard:fc:hour:") })
        assertEquals(4, t2.count { it.startsWith("wxboard:fc:cell:precip:") })
        // a section folds and unfolds
        compose.onNodeWithTag(WeatherBoardTags.sectionToggle("wind"), useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(0, tagsUnder("board").count { it.startsWith("wxboard:fc:cell:wind:") })
    }

    @Test fun `W4 screenshot of the Weather board`() {
        showBoard(model())
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val bmp = drawn!!
        val dir = File("build/board-shots").apply { mkdirs() }
        File(dir, "board-2046-weather.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 9) for (y in 0 until bmp.height step 9) seen += bmp.getPixel(x, y)
        assertTrue("board-2046-weather.png is blank (${seen.size} colours)", seen.size > 8)
    }
}
