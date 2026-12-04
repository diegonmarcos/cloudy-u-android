package com.diegonmarcos.cloudagenda

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ui.ClockTags
import com.diegonmarcos.clocktools.ui.EarthAssets
import com.diegonmarcos.clocktools.ui.EarthGlobeGpu
import com.diegonmarcos.clocktools.ui.EarthTags
import com.diegonmarcos.clocktools.ui.WorldClockScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/**
 * #2034 the World clock's day/night map and globe in Cloud Tasks (no host catalogue: the bundled zone table pins the
 * cities): a tap on Tokyo adds it to the ONE zone list the rows read, a second tap on its pin removes it, a city added
 * from the list is a pin the map can remove, the bundled textures decode, and the globe turns on the CPU path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockWorld2034Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    // 2026-12-02 12:00:00 UTC
    private val noon = 1_796_212_800_000L
    private val gpu = EarthGlobeGpu.enabled

    @Before fun setUp() {
        ClockEngine.now = { noon }
        ClockEngine.zone = { ZoneId.of("UTC") }
        EarthGlobeGpu.enabled = { false }
        ClockEngine.update(app) { ClockData(home = "Europe/Madrid", zones = listOf("Europe/Madrid")) }
    }

    @After fun tearDown() {
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        EarthGlobeGpu.enabled = gpu
    }

    private fun zones() = ClockEngine.load(app).zones

    private fun description(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()

    /** The map, scrolled into view once its zone table is there; returns its size in pixels. */
    private fun showMap(): Pair<Float, Float> {
        compose.setContent { WorldClockScreen() }
        // both loads of the bundled zone table are done before any touch: the map's (its city count) and the rows' (#2034 follow-up:
        // no row is estimated any more). No waitForIdle inside the condition: a nested measure during a pending layout throws
        // "performMeasureAndLayout called during measure layout" (arm64 run 47276922221).
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Daylight estimated", substring = true).fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Sunrise", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(EarthTags.MAP))
        compose.waitUntil(10_000) { !description(EarthTags.MAP).contains(": 0 cities") }
        compose.waitForIdle()
        val size = compose.onNodeWithTag(EarthTags.MAP).fetchSemanticsNode().size
        return size.width.toFloat() to size.height.toFloat()
    }

    private fun tap(lat: Double, lon: Double, w: Float, h: Float) {
        compose.onNodeWithTag(EarthTags.MAP).performTouchInput {
            click(Offset(((lon + 180.0) / 360.0 * w).toFloat(), ((90.0 - lat) / 180.0 * h).toFloat()))
        }
        compose.waitForIdle()
    }

    @Test fun `the bundled zone table and textures load`() {
        val table = EarthAssets.zones(app)
        assertTrue("zones: ${table.size}", table.size > 300)
        assertEquals(35.65, table.getValue("Asia/Tokyo").lat, 0.01)
        val day = EarthAssets.day(app)
        assertNotNull("the day texture decodes", day)
        assertEquals(2048, day!!.width)
        assertEquals(1024, EarthAssets.night(app)!!.height)
    }

    @Test fun `a tap on Tokyo adds it to the list, a second tap on its pin removes it`() {
        val (w, h) = showMap()
        assertTrue(description(EarthTags.MAP), description(EarthTags.MAP).contains("1 pinned"))
        tap(35.65, 139.74, w, h)
        assertEquals(listOf("Europe/Madrid", "Asia/Tokyo"), zones())
        compose.onNodeWithText("Added Tokyo").assertExists()
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(ClockTags.row("Asia/Tokyo")))
        compose.onNodeWithTag(ClockTags.row("Asia/Tokyo")).assertExists()
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(EarthTags.MAP))
        assertTrue(description(EarthTags.MAP), description(EarthTags.MAP).contains("2 pinned"))
        tap(35.65, 139.74, w, h)
        assertEquals(listOf("Europe/Madrid"), zones())
        compose.onNodeWithText("Removed Tokyo").assertExists()
    }

    @Test fun `a city added from the list is a pin the map removes, and a tap on the ocean changes nothing`() {
        ClockEngine.setZones(app, listOf("Europe/Madrid", "America/New_York"))
        val (w, h) = showMap()
        tap(-60.0, -125.0, w, h)
        assertEquals(listOf("Europe/Madrid", "America/New_York"), zones())
        tap(40.71, -74.01, w, h)
        assertEquals(listOf("Europe/Madrid"), zones())
    }

    /**
     * #2034 follow-up: with no host catalogue, a row's day bar uses the same bundled zone.tab point the map pins, so its
     * caption gives that city's real sunrise and sunset; the 06-18 h estimate is only for a zone the table does not know.
     */
    @Test fun `every row with a pinned city shows its real sunrise and sunset, not the estimate`() {
        ClockEngine.setZones(app, listOf("Europe/Madrid", "Asia/Tokyo"))
        compose.setContent { WorldClockScreen() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Sunrise", substring = true).fetchSemanticsNodes().size == 2 }
        compose.onAllNodesWithText("Daylight estimated", substring = true).assertCountEquals(0)
        // Tokyo (35.65 N, 139.74 E) on 2026-12-02: sunrise about 06:33, sunset about 16:28 local
        compose.onNodeWithText("Sunrise 06:3", substring = true).assertExists()
        compose.onNodeWithText("sunset 16:2", substring = true).assertExists()
    }

    @Test fun `the globe is drawn under the map and turns with a drag`() {
        compose.setContent { WorldClockScreen() }
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(EarthTags.GLOBE))
        compose.onNodeWithTag(EarthTags.GLOBE).assertExists()
        compose.onNodeWithTag(EarthTags.GLOBE).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(EarthTags.SPIN))
        compose.onNodeWithTag(EarthTags.SPIN).assertExists()
        // the list above is untouched: the default city's row is still first
        compose.onNodeWithTag(ClockTags.WORLD).performScrollToNode(hasTestTag(ClockTags.row("Europe/Madrid")))
        compose.onNodeWithTag(ClockTags.row("Europe/Madrid")).assertExists()
    }
}
