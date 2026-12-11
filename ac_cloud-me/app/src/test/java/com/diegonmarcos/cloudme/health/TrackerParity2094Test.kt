package com.diegonmarcos.cloudme.health

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import android.content.ComponentName
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.health.ui.MetricColor
import com.diegonmarcos.superapp.health.ui.TrackerPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.diegonmarcos.superapp.health.ui.GoalRings as LibGoalRings
import com.diegonmarcos.superapp.health.ui.MiniRing as LibMiniRing
import com.diegonmarcos.superapp.health.ui.RingSpec as LibRingSpec
import com.diegonmarcos.superapp.health.ui.SegmentBar as LibSegmentBar
import com.diegonmarcos.superapp.health.ui.Sparkline as LibSparkline
import com.diegonmarcos.superapp.health.ui.BarsChart as LibBarsChart

/**
 * #2094 The Me board's widgets are Cloud Me's own: the SuperApp's Notify > Boards > Me draws the libs:health chart set with [TrackerPalette.Me], Cloud Me's
 * Health screens draw the same set through HealthCharts with the palette from res/values/colors.xml. For the same data the two are the same pixels,
 * widget by widget (goal rings, mini ring, sparkline, bars, segment bar), so the board cannot drift from the screens.
 *   P1 each widget: Cloud Me's own = the board's (planted: a board palette with another ink colour must differ, or the comparison proves nothing)
 *   P2 TrackerPalette.Me equals the resource palette, colour by colour
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1200dp-xhdpi")
class TrackerParity2094Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    // the app manifest declares no bare ComponentActivity: register it with Robolectric's package manager (as DataPageRepeat2085Test does)
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val week = listOf(3000.0, 5200.0, null, 8000.0, 6100.0, 7400.0, 6432.0)
    private val bg = Color(0xFF0A0A0A)

    /** [own] draws with Cloud Me's wrappers, the board side with the lib and [board]'s palette; both sit on the same background. */
    private fun shotsOf(board: TrackerPalette, widget: String): Pair<android.graphics.Bitmap, android.graphics.Bitmap> {
        compose.setContent {
            Column(Modifier.fillMaxWidth().background(bg).padding(8.dp)) {
                Box(Modifier.testTag("own")) {
                    when (widget) {
                        "rings" -> GoalRings(listOf(LibRingSpec(0.64f, MetricColor.steps), LibRingSpec(0.4f, MetricColor.active), LibRingSpec(1f, MetricColor.calories)))
                        "mini" -> MiniRing(0.7f, MetricColor.sleep, "Sleep", "7.1 h")
                        "spark" -> Sparkline(week, MetricColor.steps)
                        "bars" -> BarsChart(week, listOf("M", "T", "W", "T", "F", "S", "S"), MetricColor.steps, 6000.0)
                        else -> SegmentBar(listOf(MetricColor.steps to 0.6, Color.Transparent to 0.4), 6.dp)
                    }
                }
                Box(Modifier.testTag("board")) {
                    when (widget) {
                        "rings" -> LibGoalRings(listOf(LibRingSpec(0.64f, MetricColor.steps), LibRingSpec(0.4f, MetricColor.active), LibRingSpec(1f, MetricColor.calories)), palette = board)
                        "mini" -> LibMiniRing(0.7f, MetricColor.sleep, "Sleep", "7.1 h", palette = board)
                        "spark" -> LibSparkline(week, MetricColor.steps)
                        "bars" -> LibBarsChart(week, listOf("M", "T", "W", "T", "F", "S", "S"), MetricColor.steps, 6000.0, palette = board)
                        else -> LibSegmentBar(listOf(MetricColor.steps to 0.6, Color.Transparent to 0.4), 6.dp, board)
                    }
                }
            }
        }
        compose.waitForIdle()
        return shot("own") to shot("board")
    }

    /** One node's pixels: the window drawn into a software bitmap (captureToImage waits for a hardware redraw Robolectric never delivers), cropped to the node. */
    private fun shot(tag: String): android.graphics.Bitmap {
        var full: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            full = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(full!!))
        }
        val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        return android.graphics.Bitmap.createBitmap(full!!, b.left.toInt(), b.top.toInt(), b.width.toInt(), b.height.toInt())
    }

    /**
     * The same picture: sizes equal and at most 1.5 % of the pixels differ by more than 24 in any channel. Curved edges are anti-aliased and the software canvas
     * rounds them differently at a different place in the window (the first run of this test showed arcs and the sparkline 1 px apart), so exact equality would
     * test the rasteriser; a wrong colour moves far more than 1.5 % of the pixels (the planted test below moves about a sixth).
     */
    private fun same(a: android.graphics.Bitmap, b: android.graphics.Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        var far = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            if (listOf(16, 8, 0).any { sh -> Math.abs(((p shr sh) and 255) - ((q shr sh) and 255)) > 24 }) far++
        }
        return far <= a.width * a.height * 15 / 1000
    }

    @Test fun `P1 goal rings, as Cloud Me draws them and as the board does`() { val (o, b) = shotsOf(TrackerPalette.Me, "rings"); assertTrue("rings differ (${o.width}x${o.height} vs ${b.width}x${b.height})", same(o, b)) }
    @Test fun `P1 mini ring`() { val (o, b) = shotsOf(TrackerPalette.Me, "mini"); assertTrue("mini ring differs", same(o, b)) }
    @Test fun `P1 sparkline`() { val (o, b) = shotsOf(TrackerPalette.Me, "spark"); assertTrue("sparkline differs", same(o, b)) }
    @Test fun `P1 bars`() { val (o, b) = shotsOf(TrackerPalette.Me, "bars"); assertTrue("bars differ", same(o, b)) }
    @Test fun `P1 segment bar`() { val (o, b) = shotsOf(TrackerPalette.Me, "segment"); assertTrue("segment bar differs", same(o, b)) }

    @Test fun `P1 planted - a board palette with another ink colour is seen`() {
        val (o, b) = shotsOf(TrackerPalette.Me.copy(ink = Color(0xFFFF0000), track = Color(0xFF00FF00)), "mini")
        assertFalse("a different palette must not compare equal", same(o, b))
    }

    @Test fun `P2 the board palette is the resource palette`() {
        val res = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>().resources
        fun c(id: Int) = Color(res.getColor(id, null))
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_text), TrackerPalette.Me.ink)
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_text_dim), TrackerPalette.Me.dim)
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_surface_high), TrackerPalette.Me.track)
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_outline), TrackerPalette.Me.grid)
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_surface), TrackerPalette.Me.surface)
        assertEquals(c(com.diegonmarcos.cloudme.R.color.me_outline), TrackerPalette.Me.outline)
    }
}
