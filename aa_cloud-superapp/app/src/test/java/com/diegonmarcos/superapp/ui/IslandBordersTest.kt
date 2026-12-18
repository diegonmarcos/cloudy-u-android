package com.diegonmarcos.superapp.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.media.IslandMediaCard
import com.diegonmarcos.superapp.media.IslandMediaCardState
import com.diegonmarcos.superapp.media.NowPlayingLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The islands' borders, proven on what is painted at two moments of the animation clock.
 *
 *   B1 the Island Glowbar Card's neon ring stays WHERE THE PILL IS and only its colours move. The first Compose port rotated the whole
 *      canvas, which spun the pill's outline itself: a coloured bar sweeping through the island, clipped at its edges.
 *   B2 the Island Media Card has NO animated border: its outline pixels are identical at both moments (its wave moves INSIDE it).
 *   B3 the Island Media Card never hosts the neon ring (the ring belongs to the Island Glowbar Card only).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandBordersTest : KitPageHarness() {

    private fun paint(): Bitmap {
        val v = compose.activity.findViewById<View>(android.R.id.content)
        return compose.runOnUiThread {
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
    }

    /** Two paints of the same content, 1.8 s of animation apart (half a lap of the ring). */
    private fun twice(content: @androidx.compose.runtime.Composable () -> Unit): Pair<Bitmap, Bitmap> {
        ShellFxState.frozen = false
        compose.mainClock.autoAdvance = false
        showKit(content)
        compose.mainClock.advanceTimeBy(100)
        val a = paint()
        compose.mainClock.advanceTimeBy(1_800)
        val b = paint()
        return a to b
    }

    private fun mask(b: Bitmap, w: Int, h: Int) = (0 until h).map { y -> (0 until w).map { x -> (b.getPixel(x, y) ushr 24) != 0 } }

    @Test fun `B1 the neon ring stays on the pill and only its colours move`() {
        val (a, b) = twice { Box(Modifier.wrapContentSize()) { Box(Modifier.size(120.dp, 22.dp)) { PrismaticShimmer() } } }
        val w = minOf(a.width, b.width); val h = minOf(a.height, b.height)
        assertEquals("the ring's footprint moved: the pill's outline is spinning, not just its colours", mask(a, w, h), mask(b, w, h))
        var changed = 0
        for (y in 0 until h) for (x in 0 until w) if (a.getPixel(x, y) != b.getPixel(x, y)) changed++
        assertTrue("the ring's colours did not move at all", changed > 0)
    }

    @Test fun `B2 the Island Media Card's border is static`() {
        val state = IslandMediaCardState().also { it.playing = NowPlayingLine("com.example.none", "Artist — Song") }
        val (a, b) = twice { Box(Modifier.wrapContentSize()) { Box(Modifier.size(90.dp, 16.dp)) { IslandMediaCard(state, onTap = {}) } } }
        // Where the pill actually is in the window, then a 3 px ring just inside its outline: only the border lives there.
        val r = compose.onNodeWithTag("islandmediacard").fetchSemanticsNode().boundsInRoot
        val x0 = r.left.toInt(); val y0 = r.top.toInt(); val x1 = r.right.toInt(); val y1 = r.bottom.toInt()
        val band = 3
        var checked = 0
        // Top and bottom runs only, clear of the rounded ends: the thin wave line starts AT the pill's left edge at mid-height by
        // design (the View's did too), so the ends legitimately animate; the straight runs are the border and nothing else.
        val capW = (y1 - y0)
        for (y in y0 until y1) for (x in (x0 + capW) until (x1 - capW)) {
            val edge = y < y0 + band || y >= y1 - band
            if (!edge) continue
            checked++
            assertEquals("border pixel ($x,$y) changed between two moments: the Island Media Card has an animated border",
                a.getPixel(x, y), b.getPixel(x, y))
        }
        assertTrue("no outline pixels were compared", checked > 20)
    }

    @Test fun `B3 the Island Media Card does not host the neon ring`() {
        val src = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "src/main/java/com/diegonmarcos/superapp/media/IslandMediaCardUi.kt") }.first { it.isFile }.readText()
        assertTrue("IslandMediaCardUi must not draw the Island Glowbar Card's neon frame", !src.contains("PrismaticShimmer") && !src.contains("sweepGradient") && !src.contains("SweepGradient"))
        assertNotEquals("", src)
    }
}
