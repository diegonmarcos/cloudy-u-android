package com.diegonmarcos.cloudme.health

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudme.MeColors
import com.diegonmarcos.cloudme.R
import com.diegonmarcos.superapp.health.ui.GoalRings
import com.diegonmarcos.superapp.health.ui.MetricHead
import com.diegonmarcos.superapp.health.ui.RingSpec
import com.diegonmarcos.superapp.health.ui.SegmentBar
import com.diegonmarcos.superapp.health.ui.TrackerCard
import com.diegonmarcos.superapp.health.ui.TrackerPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2490 the swaps the Health move made, compared directly: the colour resources became [MeColors], and libs:health's card, metric heading,
 * ring and bar (Android only) became commonMain ones. Each new widget is drawn beside the one it replaced, with the same input.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1200dp-xhdpi")
class HealthSwaps2490Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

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

    private fun res(id: Int) = Color(RuntimeEnvironment.getApplication().getColor(id))

    @Test fun `every colour of the shared screens is its resource`() {
        val pairs = listOf(
            R.color.me_bg to MeColors.bg, R.color.me_surface to MeColors.surface, R.color.me_surface_high to MeColors.surfaceHigh,
            R.color.me_outline to MeColors.outline, R.color.me_primary to MeColors.primary, R.color.me_on_primary to MeColors.onPrimary,
            R.color.me_text to MeColors.text, R.color.me_text_dim to MeColors.textDim,
        )
        for ((id, shared) in pairs) assertEquals(RuntimeEnvironment.getApplication().resources.getResourceEntryName(id), res(id), shared)
    }

    private val palette get() = TrackerPalette(
        res(R.color.me_text), res(R.color.me_text_dim), res(R.color.me_surface_high), res(R.color.me_outline),
        surface = res(R.color.me_surface), outline = res(R.color.me_outline),
    )

    private fun shots(now: @Composable () -> Unit, before: @Composable () -> Unit): Pair<android.graphics.Bitmap, android.graphics.Bitmap> {
        compose.setContent {
            Column(Modifier.fillMaxWidth().background(MeColors.bg).padding(8.dp)) {
                Box(Modifier.testTag("now")) { now() }
                Box(Modifier.testTag("before")) { before() }
            }
        }
        compose.waitForIdle()
        return shot("now") to shot("before")
    }

    /** The window drawn into a software bitmap and cropped to the node, as TrackerParity2094Test does. */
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

    /** Equal sizes and at most 1.5 % of the pixels off by more than 24 in a channel (anti-aliased edges). */
    private fun assertSame(what: String, pair: Pair<android.graphics.Bitmap, android.graphics.Bitmap>) {
        val (a, b) = pair
        assertEquals("$what size", "${b.width}x${b.height}", "${a.width}x${a.height}")
        assertTrue("$what pixels differ", far(a, b) <= a.width * a.height * 15 / 1000)
    }

    private fun far(a: android.graphics.Bitmap, b: android.graphics.Bitmap): Int {
        var far = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            if (listOf(16, 8, 0).any { sh -> Math.abs(((p shr sh) and 255) - ((q shr sh) and 255)) > 24 }) far++
        }
        return far
    }

    @Test fun `the card is the trackers' card`() = assertSame(
        "card", shots({ HCard { HText("Resting heart rate") } }, { TrackerCard(palette = palette) { HText("Resting heart rate") } }),
    )

    @Test fun `the metric heading is the trackers' heading`() = assertSame(
        "heading", shots({ PlanHead(PlanColor.heart, "Heart", "2/5 today") }, { MetricHead(PlanColor.heart, "Heart", "2/5 today", palette) }),
    )

    @Test fun `the ring is the goal ring it replaced`() = assertSame(
        "ring",
        shots(
            { Box(Modifier.size(96.dp)) { Ring(0.6f, PlanColor.active, Modifier.fillMaxSize()) } },
            { GoalRings(listOf(RingSpec(0.6f, PlanColor.active)), 96.dp, 10.dp, palette) },
        ),
    )

    @Test fun `the bar is the segment bar it replaced`() = assertSame(
        "bar",
        shots({ PlanBar(0.6f, PlanColor.distance) }, { SegmentBar(listOf(PlanColor.distance to 3.0, Color.Transparent to 2.0), 6.dp, palette) }),
    )

    @Test fun `planted - a ring of another share is seen`() {
        val (a, b) = shots(
            { Box(Modifier.size(96.dp)) { Ring(0.1f, PlanColor.active, Modifier.fillMaxSize()) } },
            { GoalRings(listOf(RingSpec(0.9f, PlanColor.active)), 96.dp, 10.dp, palette) },
        )
        assertFalse("another share must not compare equal", far(a, b) <= a.width * a.height * 15 / 1000)
    }
}
