package com.diegonmarcos.superapp.notificationcenter

import android.app.Application
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2136 the notification half of the Mesh card's peer rows: the bitmap draws one dot per peer in its colour, the collapsed card keeps the
 * first three and a "+N" line, the sparkline is drawn in the dot's colour, and the notification carries the rows back for the Notify card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PeerRowsNotif2136Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun line(i: Int, color: Int, spark: List<Float> = emptyList()) = CardGraphic.PeerLine("peer$i", "", "7 s", color, spark)
    private val five = CardGraphic.PeerRows((1..5).map { line(it, if (it % 2 == 0) CardGraphic.AMBER else CardGraphic.GREEN, listOf(0f, 1f, 1f, 1f)) }, "mesh")

    @Test fun `the expanded bitmap has one row per peer with its dot`() {
        val d = ctx.resources.displayMetrics.density
        val bmp = CardGraphicNotif.render(ctx, five, night = true)
        assertEquals(CardGraphicNotif.peerHeightDp(five, collapsed = false), (bmp.height / d).toInt())
        assertEquals(5 * 20, (bmp.height / d).toInt())
        for (i in 0 until 5) assertEquals("dot $i", five.peers[i].color, bmp.getPixel((4 * d).toInt(), ((i * 20 + 10) * d).toInt()))
    }

    @Test fun `the collapsed bitmap keeps the first three rows and a +N line`() {
        val d = ctx.resources.displayMetrics.density
        val small = CardGraphicNotif.render(ctx, five, night = true, collapsed = true)
        assertEquals(3 * 15 + 13, CardGraphicNotif.peerHeightDp(five, collapsed = true))
        assertTrue(small.height / d < 5 * 20)
        assertEquals("third dot", five.peers[2].color, small.getPixel((4 * d).toInt(), ((2 * 15 + 7) * d).toInt()))
        val three = CardGraphic.PeerRows(five.peers.take(3), "mesh")
        assertEquals(3 * 15, CardGraphicNotif.peerHeightDp(three, collapsed = true))
    }

    @Test fun `the sparkline is drawn at the row's right in the dot's colour`() {
        val d = ctx.resources.displayMetrics.density
        val bmp = CardGraphicNotif.render(ctx, CardGraphic.PeerRows(listOf(line(1, CardGraphic.GREEN, listOf(1f, 1f, 1f, 1f))), "mesh"), night = false)
        // the full-height bars occupy the right 30 % of the row; this pixel is the middle of the first bar
        assertEquals(CardGraphic.GREEN, bmp.getPixel((bmp.width * 0.7375f).toInt(), (15 * d).toInt()))
        val none = CardGraphicNotif.render(ctx, CardGraphic.PeerRows(listOf(line(1, CardGraphic.GREEN, listOf(0f, 0f, 0f, 0f))), "mesh"), night = false)
        assertEquals("a quiet peer draws a hairline, not a bar", 0, none.getPixel((none.width * 0.7375f).toInt(), (8 * d).toInt()))
    }

    @Test fun `the notification carries the rows and both layouts inflate`() {
        val b = NotificationCompat.Builder(ctx, "c").setSmallIcon(R.drawable.ic_stat_notify)
        val n = CardGraphicNotif.attach(ctx, b, five, "Mesh · Connected", "wg-mesh · 5 peers", "BIG").build()
        assertEquals(CardGraphic.encode(five), n.extras.getString(CardGraphic.EXTRA))
        assertEquals(five, CardGraphic.decode(n.extras.getString(CardGraphic.EXTRA)))
        assertNotNull(n.contentView.apply(ctx, android.widget.FrameLayout(ctx)))
        assertNotNull(n.bigContentView.apply(ctx, android.widget.FrameLayout(ctx)))
        assertEquals(R.layout.notif_card_graphic_small, n.contentView.layoutId)
    }
}
