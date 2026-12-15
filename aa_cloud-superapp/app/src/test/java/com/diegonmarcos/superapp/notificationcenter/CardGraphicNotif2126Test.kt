package com.diegonmarcos.superapp.notificationcenter

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.launcher.orderedBadges
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2126 the graphic is in the Android notification AND on the Notify card, and nothing else changes:
 *   N1 every persistent card that gets a graphic (Mesh, Data, Battery, MyHealth, Weather) posts it in its notification's extras
 *      and the Notify card reads the same graphic back
 *   N2 field parity (rule 16): with the graphic attached the card's headline, supporting text, sub text, big-text lines and every
 *      action are exactly what the same notification carries without it
 *   N3 the notification is a decorated custom view with the title, the text and the bar; a null graphic changes nothing
 *   N4 the bitmap draws the coloured used part and the grey remainder (bar) and one column per day (forecast)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardGraphicNotif2126Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun nm() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    @Before fun setUp() { BadgeCardData.override = null; nm().cancelAll() }
    @After fun tearDown() { nm().cancelAll() }

    private val graphics: Map<String, CardGraphic.G> = mapOf(
        "network_mesh" to CardGraphic.mesh(true, listOf(true, false), "On mesh", "1 of 2 peers answering"),
        "network_data" to CardGraphic.dataAllowance(10L * 1024 * 1024 * 1024, 30.0),
        "battery_status" to CardGraphic.batteryTime(3_600_000L, 7_200_000L, "On battery 1:00", "~2:00 left at avg 1.1 W"),
        "myhealth" to CardGraphic.walk(1.0, 3.0),
        "weather_today" to CardGraphic.forecast((0 until 5).map { CardGraphic.Day("D$it", 10.0 + it, 3.0) }),
    )

    private fun pi(code: Int) = PendingIntent.getActivity(ctx, code, Intent("act$code"), PendingIntent.FLAG_IMMUTABLE)

    private fun builder(channel: String, id: String) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_notify).setContentTitle("T $id").setContentText("X $id").setSubText("S $id")
        .setStyle(NotificationCompat.BigTextStyle().bigText("T $id\nline one\nline two: 5"))
        .let { BadgeModel.add(it, listOf(BadgeModel.Action("refresh", R.drawable.ic_act_refresh, "Refresh", pi(1)),
            BadgeModel.Action("open", R.drawable.ic_act_open, "Open", pi(2)))) }

    @Test fun `N1 the notification carries the graphic and the card reads it back`() {
        val badges = orderedBadges(ctx).associateBy { it.id }
        for ((id, g) in graphics) {
            val b = badges.getValue(id)
            nm().cancelAll()
            val n = CardGraphicNotif.attach(ctx, builder(b.channel, id), g, "T $id", "X $id", "T $id\nline one\nline two: 5").build()
            assertEquals("$id: the extra", CardGraphic.encode(g), n.extras.getString(CardGraphic.EXTRA))
            nm().notify(0x7200 + id.hashCode().and(0xff), n)
            assertEquals("$id: the card reads the notification's graphic", g, BadgeCardData.read(ctx, b).graphic)
        }
    }

    @Test fun `N2 the card loses no field when the graphic is attached`() {
        val badges = orderedBadges(ctx).associateBy { it.id }
        for ((id, g) in graphics) {
            val b = badges.getValue(id)
            nm().cancelAll()
            nm().notify(0x7300, builder(b.channel, id).build())
            val before = BadgeCardData.read(ctx, b)
            nm().cancelAll()
            val n = CardGraphicNotif.attach(ctx, builder(b.channel, id), g, "T $id", "X $id", "T $id\nline one\nline two: 5").build()
            nm().notify(0x7300, n)
            val after = BadgeCardData.read(ctx, b)
            assertNull("$id: no graphic before", before.graphic); assertNotNull("$id: graphic after", after.graphic)
            assertEquals("$id: headline", before.headline, after.headline)
            assertEquals("$id: sub", before.sub, after.sub)
            assertEquals("$id: sub text", before.subText, after.subText)
            assertEquals("$id: lines", before.lines, after.lines)
            assertEquals("$id: actions", before.actions, after.actions)
            assertEquals("$id: progress", before.progress, after.progress)
            assertEquals("$id: open", before.open, after.open)
            assertEquals("$id: two actions kept", 2, after.actions.size)
        }
    }

    @Test fun `N3 a decorated custom view with the title, the text and the bar, and null changes nothing`() {
        val plain = builder("c", "x").build()
        val none = CardGraphicNotif.attach(ctx, builder("c", "x"), null, "T", "X").build()
        assertEquals(plain.extras.keySet().sorted(), none.extras.keySet().sorted())
        assertNull(none.contentView); assertNull(none.bigContentView)
        val n = CardGraphicNotif.attach(ctx, builder("c", "x"), graphics.getValue("network_data"), "T", "X", "BIG").build()
        assertNotNull(n.contentView); assertNotNull(n.bigContentView)
        assertEquals(R.layout.notif_card_graphic_small, n.contentView.layoutId)
        assertEquals(R.layout.notif_card_graphic_big, n.bigContentView.layoutId)
        assertEquals("the expanded text stays readable to the card", "BIG", n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals("T x", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("X x", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        // the system draws it: the views inflate
        assertNotNull(n.bigContentView.apply(ctx, android.widget.FrameLayout(ctx)))
        assertNotNull(n.contentView.apply(ctx, android.widget.FrameLayout(ctx)))
    }

    @Test fun `N4 the bitmap has the coloured used part and the grey remainder`() {
        val g = CardGraphic.Bar(listOf(CardGraphic.Seg(0.5f, CardGraphic.BLUE)), "L", "R", "t")
        val bmp = CardGraphicNotif.render(ctx, g, night = true)
        val d = ctx.resources.displayMetrics.density
        val y = (6 * d).toInt()
        assertEquals(CardGraphic.BLUE, bmp.getPixel((bmp.width * 0.25f).toInt(), y))
        assertEquals(CardGraphic.TRACK, bmp.getPixel((bmp.width * 0.75f).toInt(), y))
        val cols = CardGraphic.forecast((0 until 4).map { CardGraphic.Day("D$it", 10.0 + it * 3, 1.0) })
        val cb = CardGraphicNotif.render(ctx, cols, night = false)
        assertTrue("the columns bitmap is taller than the bar", cb.height > bmp.height)
        val slot = cb.width / 4
        for (i in 0 until 4) assertEquals("column $i is drawn", cols.cols[i].color,
            cb.getPixel(slot * i + slot / 2, cb.height - (20 * d).toInt()))
    }
}
