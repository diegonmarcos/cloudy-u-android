package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.core.NotifyCardModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2088 part 4 (owner order 2026-12-11): the Notify card model is the source of truth for the Android notification-centre card.
 * collapsed = Android collapsed (1 row), expanded-1 = Android big style (13 rows), expanded-2 = this app's extra (all rows).
 *   A1 the in-app stages are the model: CardStage reads NotifyCardModel's limits
 *   A2 a keep-alive posts collapsed and big style through the model (Cloud Mail, Cloud C3 Webserver post through it), and the
 *      data widget too (planted: a 14-row big style, a two-row collapsed text, red)
 *   A3 the hub child and summary post through the model (the Background Apps group)
 *   A4 expanded-2 loses nothing: the card the hub reads keeps every row past the big style's 13
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotifyCardModel2088Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val twenty = (1..20).map { "row $it" }
    private fun pi(): PendingIntent = PendingIntent.getBroadcast(ctx, 0, Intent("stop"), PendingIntent.FLAG_IMMUTABLE)

    private fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    private fun big(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().split("\n")
    private fun inbox(n: Notification) = n.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()

    /** What the Android card shows vs what the model allows for [lines]: collapsed one row, big style the first 13. */
    private fun violations(collapsed: String, bigRows: List<String>, lines: List<String>): List<String> = buildList {
        if (collapsed.split("\n").size > NotifyCardModel.COLLAPSED_ROWS || collapsed != lines.first()) add("collapsed '$collapsed'")
        if (bigRows.size > NotifyCardModel.EXPANDED_1_ROWS) add("big style ${bigRows.size} rows")
        if (bigRows != lines.take(NotifyCardModel.EXPANDED_1_ROWS)) add("big style is not the first 13 rows")
    }

    @Test fun `A1 the in-app stages are the model`() {
        assertEquals(1, NotifyCardModel.COLLAPSED_ROWS)
        assertEquals(13, NotifyCardModel.EXPANDED_1_ROWS)
        assertEquals(NotifyCardModel.COLLAPSED_ROWS, CardStage.COLLAPSED.maxRows)
        assertEquals(NotifyCardModel.EXPANDED_1_ROWS, CardStage.EXPANDED_1.maxRows)
        assertEquals(Int.MAX_VALUE, CardStage.EXPANDED_2.maxRows)
        assertEquals(listOf("row 1"), twenty.take(CardStage.COLLAPSED.maxRows))
        assertEquals(NotifyCardModel.expanded1(twenty), twenty.take(CardStage.EXPANDED_1.maxRows))
    }

    @Test fun `A2 a keep-alive posts collapsed and big style through the model`() {
        val n = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "Cloud Mail", twenty, stop = pi())
        assertEquals(emptyList<String>(), violations(text(n), big(n), twenty))
        val w = FleetNotify.dataWidgetNotification(ctx, android.R.drawable.ic_dialog_info, "Weather", twenty)
        assertEquals(emptyList<String>(), violations(text(w), big(w), twenty))
        // planted: a 14-row big style, a two-row collapsed text
        assertTrue(violations(text(n), twenty.take(14), twenty).isNotEmpty())
        assertTrue(violations("row 1\nrow 2", big(n), twenty).isNotEmpty())
    }

    @Test fun `A3 the hub child and summary post through the model`() {
        val card = BackgroundApps.Card(ctx.packageName, 1, BackgroundCards.OTHER, "Cloud Store", "Updates", BackgroundApps.freeFields(twenty))
        val c = BackgroundApps.childNotification(ctx, card)
        assertEquals(emptyList<String>(), violations(text(c), big(c), twenty))
        val s = BackgroundApps.summaryNotification(ctx, twenty)
        assertEquals(twenty.take(13), inbox(s))
        val g = FleetNotify.backgroundSummary(ctx, android.R.drawable.ic_dialog_info, "Cloud Mail", twenty)
        assertEquals(twenty.take(13), inbox(g))
        assertEquals("row 1", text(g))
    }

    @Test fun `A4 expanded-2 loses nothing`() {
        val n = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "Cloud Mail", twenty, stop = pi())
        val card = BackgroundApps.fromNotification(n, 1)!!
        assertEquals(twenty, BackgroundApps.lines(card))
        assertEquals(twenty, twenty.take(CardStage.EXPANDED_2.maxRows))
    }

    @Test fun `A5 the shared builder steps cap every app's text rows`() {
        fun builder() = androidx.core.app.NotificationCompat.Builder(ctx, "t").setSmallIcon(android.R.drawable.ic_dialog_info)
        val n = NotifyCardModel.style(builder(), twenty).build()
        assertEquals(emptyList<String>(), violations(text(n), big(n), twenty))
        // an explicit collapsed row (the one-line summary of several parts) stays one row
        val s = NotifyCardModel.style(builder(), listOf("a", "b"), collapsedRow = "a · b").build()
        assertEquals("a · b", text(s)); assertEquals(listOf("a", "b"), big(s))
        val m = NotifyCardModel.collapsedOnly(builder(), twenty).build()
        assertEquals("row 1", text(m))
        val i = NotifyCardModel.inbox(androidx.core.app.NotificationCompat.InboxStyle(), twenty)
        val ib = builder().setStyle(i).build()
        assertEquals(twenty.take(13), inbox(ib))
        assertEquals("+7", ib.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT).toString())
        assertEquals(twenty.take(13), NotifyCardModel.customRows(twenty))
        // planted: a 14-row custom layout and a 14-row big style are red
        assertTrue(NotifyCardModel.customRows(twenty).size <= NotifyCardModel.EXPANDED_1_ROWS)
        assertTrue(violations(text(n), twenty.take(14), twenty).isNotEmpty())
    }
}
