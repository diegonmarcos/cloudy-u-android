package com.diegonmarcos.superapp.core

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.ServerSocket

/**
 * The two persistent-notification kinds: a keep-alive is ongoing, has a Stop action and rides startForeground; a data
 * widget is ongoing but is never a foreground-service notification, so Android does not list the app as kept alive.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FleetNotifyTest {

    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun pi(): PendingIntent = PendingIntent.getBroadcast(ctx, 0, Intent("stop"), PendingIntent.FLAG_IMMUTABLE)

    private fun keepAlive(lines: List<String> = listOf("8002 up", "mesh up")) =
        FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "Server", lines, stop = pi())

    /** Starts foreground the way every keep-alive owner does: through the helper. */
    class KeepAliveSvc : Service() {
        override fun onBind(intent: Intent?): IBinder? = null
        override fun onCreate() {
            super.onCreate()
            FleetNotify.startKeepAlive(this, 7, FleetNotify.keepAliveNotification(
                this, android.R.drawable.ic_dialog_info, "Server", listOf("ports up"),
                PendingIntent.getService(this, 0, Intent(this, KeepAliveSvc::class.java), PendingIntent.FLAG_IMMUTABLE)))
        }
    }

    /** A data widget's owner: posts with notify and never startForeground. */
    class WidgetSvc : Service() {
        override fun onBind(intent: Intent?): IBinder? = null
        override fun onCreate() {
            super.onCreate()
            FleetNotify.post(this, 8, FleetNotify.dataWidgetNotification(this, android.R.drawable.ic_dialog_info, "Weather", listOf("12 C")))
        }
    }

    @Test fun keepAliveIsOngoingAndNotDismissable() {
        val n = keepAlive()
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_NO_CLEAR != 0)
        assertEquals(FleetNotify.CHANNEL_BACKGROUND_SERVICE, n.channelId)   // #1965 (was CHANNEL_KEEP_ALIVE)
    }

    @Test fun keepAliveHasAStopActionAndLiveData() {
        val n = keepAlive(listOf("8002 up", "mesh up"))
        assertEquals(listOf(FleetNotify.STOP_LABEL), n.actions.map { it.title.toString() })
        assertEquals("8002 up", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("8002 up\nmesh up", n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals("Server", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    /** #1965 was keepAliveChannelIsLowAndSilent: the keep-alive moved to the MIN "Background service" channel. */
    @Test fun keepAliveChannelIsMinAndSilent() {
        keepAlive()
        val ch = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(FleetNotify.CHANNEL_BACKGROUND_SERVICE)
        assertEquals(FleetNotify.CHANNEL_BACKGROUND_SERVICE_NAME, ch.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_MIN, ch.importance)
        assertNull(ch.sound)
    }

    @Test fun keepAliveIsUsedWithStartForeground() {
        val svc = Robolectric.buildService(KeepAliveSvc::class.java).create().get()
        val shadow = shadowOf(svc)
        assertNotNull(shadow.lastForegroundNotification)
        assertTrue(shadow.isLastForegroundNotificationAttached)
        assertEquals(FleetNotify.CHANNEL_BACKGROUND_SERVICE, shadow.lastForegroundNotification.channelId)
    }

    @Test fun extraActionsFollowStop() {
        val n = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "T", listOf("l"), pi(),
            extraActions = listOf(FleetNotify.Action(0, "Wake lock", pi())))
        assertEquals(listOf("Stop", "Wake lock"), n.actions.map { it.title.toString() })
    }

    @Test fun dataWidgetIsOngoingButNotAForegroundServiceNotification() {
        val n = FleetNotify.dataWidgetNotification(ctx, android.R.drawable.ic_dialog_info, "Battery", listOf("80%", "2h to full"))
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_NO_CLEAR != 0)
        assertEquals(0, n.flags and Notification.FLAG_FOREGROUND_SERVICE)
        assertEquals(FleetNotify.CHANNEL_DATA_WIDGET, n.channelId)
        assertTrue(n.actions == null || n.actions.isEmpty())
    }

    @Test fun dataWidgetOwnerNeverStartsForeground() {
        val svc = Robolectric.buildService(WidgetSvc::class.java).create().get()
        assertNull(shadowOf(svc).lastForegroundNotification)
        val posted = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications
        assertEquals(1, posted.size)
        assertEquals(0, posted[0].flags and Notification.FLAG_FOREGROUND_SERVICE)
    }

    @Test fun unpinnedDataWidgetIsSwipeable() {
        val n = FleetNotify.dataWidgetNotification(ctx, android.R.drawable.ic_dialog_info, "W", listOf("x"), pinned = false)
        assertEquals(0, n.flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test fun portsLineAndProbe() {
        assertEquals("ports 8002 up · 8024 down", KeepAliveStatus.portsLine("ports", linkedMapOf(8002 to true, 8024 to false)))
        ServerSocket(0).use { assertTrue(KeepAliveStatus.portUp(it.localPort)) }
        val closed = ServerSocket(0).use { it.localPort }
        assertFalse(KeepAliveStatus.portUp(closed))
    }

    @Test fun meshIsUpOnlyForAnUpTunnel() {
        assertTrue(KeepAliveStatus.meshUp(listOf("wlan0" to true, "wg0" to true)))
        assertFalse(KeepAliveStatus.meshUp(listOf("wlan0" to true, "wg0" to false)))
        assertFalse(KeepAliveStatus.meshUp(emptyList()))
        assertEquals("mesh down", KeepAliveStatus.meshLine(false))
    }

    // ── #1944 the one "running in the background" group ──────────────────

    @Test fun backgroundCardJoinsTheSharedGroupOnlyWhenAsked() {
        val grouped = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "Mail", listOf("2 unread"), pi(), groupKey = FleetNotify.GROUP_RUNNING)
        assertEquals(FleetNotify.GROUP_RUNNING, grouped.group)
        assertTrue(grouped.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(grouped.channelId.startsWith(FleetNotify.CHANNEL_BACKGROUND_SERVICE))
        assertTrue("an existing consumer that passes no group stays ungrouped", keepAlive().group != FleetNotify.GROUP_RUNNING)
    }

    @Test fun backgroundSummaryIsTheGroupsOngoingSummary() {
        val n = FleetNotify.backgroundSummary(ctx, android.R.drawable.ic_dialog_info, "Cloud Mail", listOf("0_inbox 3"))
        assertEquals(FleetNotify.GROUP_RUNNING, n.group)
        assertTrue(n.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_NO_CLEAR != 0)
        assertEquals(FleetNotify.SUMMARY_TITLE, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun backgroundSummaryIsPostedAndRemoved() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        FleetNotify.postBackgroundSummary(ctx, android.R.drawable.ic_dialog_info, "Cloud Nav")
        assertNotNull(shadowOf(nm).getNotification(FleetNotify.SUMMARY_ID))
        FleetNotify.cancelBackgroundSummary(ctx)
        assertNull(shadowOf(nm).getNotification(FleetNotify.SUMMARY_ID))
    }

    /** #2101 the SuperApp card of an app that posts nothing of its own carries exactly the card a keep-alive notification carried. */
    @Test fun keepAliveCardIsTheSameCardTheKeepAliveNotificationCarried() {
        val n = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, "Mail", listOf("a", "b"), stop = pi(), contentIntent = pi(),
            cardKind = BackgroundCards.MAIL, cardFields = listOf(BackgroundApps.Field("Unread", "3 unread")))
        val fromN = BackgroundApps.fromNotification(n, 9)!!
        val c = FleetNotify.keepAliveCard(ctx, "Mail", listOf("a", "b"), pi(), pi(), cardKind = BackgroundCards.MAIL,
            cardFields = listOf(BackgroundApps.Field("Unread", "3 unread")), id = 9)
        assertEquals(fromN.copy(at = 0, buttons = emptyList(), content = null), c.copy(at = 0, buttons = emptyList(), content = null))
        assertEquals(fromN.buttons.map { it.kind to it.label }, c.buttons.map { it.kind to it.label })
    }

    /** #2101 publishing a card posts NO notification of the app: it is a broadcast to the SuperApp's hub. */
    @Test fun publishCardPostsNothingOfItsOwn() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        FleetNotify.publishCard(ctx, 5, FleetNotify.keepAliveCard(ctx, "Store", listOf("idle"), pi()))
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        val sent = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.last { it.action == BackgroundApps.ACTION_CARD }
        assertEquals(5, BackgroundApps.fromBundle(sent.getBundleExtra(BackgroundApps.X_MARK))!!.id)
    }

    /** #2101 the first start of the new version cancels every old card and deletes the old channels, once per version. */
    @Test fun retireOwnNotificationsCancelsAndDeletesOncePerVersion() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(android.app.NotificationChannel(FleetNotify.CHANNEL_BACKGROUND_HIDDEN, "x", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(android.app.NotificationChannel(FleetNotify.CHANNEL_BACKGROUND_HIDDEN + SilentChannels.SUFFIX, "x", NotificationManager.IMPORTANCE_LOW))
        nm.notify(1, keepAlive())
        assertTrue(FleetNotify.retireOwnNotifications(ctx, 42L, FleetNotify.RETIRED_OWN_CHANNELS))
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertNull(nm.getNotificationChannel(FleetNotify.CHANNEL_BACKGROUND_HIDDEN))
        assertNull(nm.getNotificationChannel(FleetNotify.CHANNEL_BACKGROUND_HIDDEN + SilentChannels.SUFFIX))
        nm.notify(2, keepAlive())   // a later alert of the same version is left alone
        assertFalse(FleetNotify.retireOwnNotifications(ctx, 42L, FleetNotify.RETIRED_OWN_CHANNELS))
        assertNotNull(shadowOf(nm).getNotification(2))
        assertTrue(FleetNotify.retireOwnNotifications(ctx, 43L, FleetNotify.RETIRED_OWN_CHANNELS))
    }

    /** #2101 no FleetNotify channel is IMPORTANCE_NONE: Android raises it to LOW for a foreground service, the root cause of the phone shot. */
    @Test fun noBlockedChannelIsLeft() {
        val src = listOf("src/main/java/com/diegonmarcos/superapp/core/FleetNotify.kt", "libs/fleet-notify/src/main/java/com/diegonmarcos/superapp/core/FleetNotify.kt")
            .map { java.io.File(it) }.firstOrNull { it.exists() }?.readText() ?: return
        assertFalse(src.contains("IMPORTANCE_NONE"))
        assertFalse(src.contains("fun hiddenChannel("))
    }
}
