package com.diegonmarcos.cloudagenda

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.ClockReceiver
import com.diegonmarcos.clocktools.ClockService
import com.diegonmarcos.clocktools.Ring
import com.diegonmarcos.clocktools.RingActivity
import com.diegonmarcos.clocktools.ui.AlarmsScreen
import com.diegonmarcos.clocktools.ui.ClockTags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/**
 * #2036 a ringing alarm on the phone, under Robolectric: the card the service posts (alarm channel, Stop / Snooze / +5 /
 * +10 / Dismiss, the full-screen intent to the ring screen), what its buttons do to the store and to the cards, the
 * snoozed card (Dismiss, Ring now), the move to the new channel id, and the path with notifications and the full-screen
 * access refused (the card is still posted; the Alarms page shows a banner for each and says what a ring will show).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockAlarm2036Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    // 2026-12-02 07:00:00 UTC
    private val seven = 1_796_194_800_000L
    private var now = seven
    private val key = "alarm:1"
    private val realFullScreen = ClockAlerts.canFullScreen

    @Before fun setUp() {
        now = seven
        ClockEngine.now = { now }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        ClockEngine.update(app) { ClockData() }
    }

    @After fun tearDown() {
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
    }

    /** One alarm (07:00, snooze 15 min, three snoozes; silent and still, the suite has no speaker or motor) ringing since [seven]. */
    private fun ringing(alarm: Alarm = Alarm(1, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Wake up", vibrate = false, sound = Alarm.SILENT,
        snoozeMinutes = 15, snoozeTimes = 3)): ClockData =
        ClockEngine.update(app) { ClockData(alarms = listOf(alarm), ringing = listOf(Ring(key, alarm.label, seven)), seq = 1) }

    private fun titles(n: Notification) = n.actions.orEmpty().map { it.title.toString() }
    private fun press(n: Notification, title: String) = send(n.actions.first { it.title.toString() == title }.actionIntent)
    private fun send(pi: PendingIntent) = ClockReceiver().onReceive(app, shadowOf(pi).savedIntent)
    private fun snoozedCards() = nm.activeNotifications.filter { it.tag == ClockNotifications.SNOOZED_TAG }
    private fun stored() = ClockEngine.load(app)

    @Test fun `a ringing alarm posts the card on the alarm channel with Stop, Snooze, +5, +10, Dismiss and the full-screen intent`() {
        val d = ringing()
        ClockNotifications.channels(app)
        val n = ClockNotifications.ongoing(app, d, now)
        assertEquals(AlarmAlert.CHANNEL, n.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel(n.channelId).importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, nm.getNotificationChannel(n.channelId).lockscreenVisibility)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertTrue("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("Wake up", n.extras.getString(Notification.EXTRA_TITLE))
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains("Ringing since 07:00") && text.contains("3 snoozes left"))
        assertEquals(listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss"), titles(n))
        assertNotNull("the full-screen intent", n.fullScreenIntent)
        assertEquals(RingActivity::class.java.name, shadowOf(n.fullScreenIntent).savedIntent.component?.className)
        assertEquals("a tap opens the ring screen", RingActivity::class.java.name, shadowOf(n.contentIntent).savedIntent.component?.className)
        assertNotNull("a swiped card comes back", n.deleteIntent)
        assertEquals(key, n.extras.getString(AlarmAlert.MARK))
    }

    @Test fun `the service shows the ring card as its own notification and removes it on Stop`() {
        ringing()
        val service = Robolectric.buildService(ClockService::class.java).create()
        service.startCommand(0, 0)
        val posted = nm.activeNotifications.single { it.id == ClockNotifications.ONGOING_ID }
        assertEquals(AlarmAlert.CHANNEL, posted.notification.channelId)
        assertNotNull(posted.notification.fullScreenIntent)
        press(posted.notification, "Stop")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(stored().ringing.isEmpty())
        assertTrue("the card is gone", nm.activeNotifications.none { it.id == ClockNotifications.ONGOING_ID })
        assertTrue(snoozedCards().isEmpty())
        service.destroy()
    }

    @Test fun `Snooze replaces the ring by the snoozed card, whose Dismiss ends it`() {
        val n = ClockNotifications.ongoing(app, ringing(), now)
        press(n, "Snooze · 07:15")
        val a = stored().alarms.single()
        assertTrue(stored().ringing.isEmpty())
        assertEquals(seven + 15 * ClockLogic.MINUTE_MS, a.snoozedUntil)
        assertEquals(1, a.snoozeCount)
        val card = snoozedCards().single()
        assertEquals(1, card.id)
        assertEquals(AlarmAlert.CHANNEL_SNOOZED, card.notification.channelId)
        val text = card.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains("Snoozed until 07:15") && text.contains("2 snoozes left"))
        assertEquals(listOf("Dismiss", "Ring now"), titles(card.notification))
        press(card.notification, "Dismiss")
        assertEquals(0L, stored().alarms.single().snoozedUntil)
        assertEquals(0, stored().alarms.single().snoozeCount)
        assertTrue("the snoozed card is cancelled", snoozedCards().isEmpty())
    }

    @Test fun `+5 min and +10 min snooze for five and ten minutes, and Ring now rings again`() {
        press(ClockNotifications.ongoing(app, ringing(), now), "+5 min")
        assertEquals(seven + 5 * ClockLogic.MINUTE_MS, stored().alarms.single().snoozedUntil)
        assertTrue(stored().ringing.isEmpty())
        now = seven + 2 * ClockLogic.MINUTE_MS
        press(snoozedCards().single().notification, "Ring now")
        assertEquals(listOf(key), stored().ringing.map { it.key })
        assertEquals(now, stored().ringing.single().since)
        assertTrue("the snoozed card left when it rang", snoozedCards().isEmpty())
        press(ClockNotifications.ongoing(app, stored(), now), "+10 min")
        assertEquals(now + 10 * ClockLogic.MINUTE_MS, stored().alarms.single().snoozedUntil)
        assertEquals(2, stored().alarms.single().snoozeCount)
    }

    @Test fun `an alarm out of snoozes has Stop and Dismiss only, and one with full screen off has no full-screen intent`() {
        val out = ClockNotifications.ongoing(app, ringing(Alarm(1, 7 * 60, snoozeTimes = 2, snoozeCount = 2)), now)
        assertEquals(listOf("Stop", "Dismiss"), titles(out))
        assertNotNull(out.fullScreenIntent)
        val cardOnly = ClockNotifications.ongoing(app, ringing(Alarm(1, 7 * 60, fullScreen = false)), now)
        assertNull(cardOnly.fullScreenIntent)
        assertEquals(AlarmAlert.CHANNEL, cardOnly.channelId)
        assertTrue(titles(cardOnly).containsAll(listOf("Stop", "+5 min")))
    }

    @Test fun `the ring moves to the new channel id and the old channel is deleted`() {
        // the channel as an older build left it, lowered on the phone
        nm.createNotificationChannel(NotificationChannel("clock_ring", "Ringing alarms and timers", NotificationManager.IMPORTANCE_LOW))
        ClockNotifications.channels(app)
        assertNull("the old channel is retired", nm.getNotificationChannel("clock_ring"))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel(AlarmAlert.CHANNEL).importance)
        assertEquals("clock_alarm_v2", ClockNotifications.CH_RING)
        assertNotNull(nm.getNotificationChannel(ClockNotifications.CH_RUNNING))
        assertNotNull(nm.getNotificationChannel(AlarmAlert.CHANNEL_SNOOZED))
    }

    @Test fun `with every grant the Alarms page shows no banner and says card and full-screen alert`() {
        shadowOf(nm).setNotificationsEnabled(true)
        assertEquals(AlarmAlert.State(true, NotificationManager.IMPORTANCE_HIGH, true), ClockAlerts.state(app))
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.BANNER_NOTIFICATIONS).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.BANNER_FULL_SCREEN).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.BANNER_CHANNEL).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.ALERT_STATUS).assertExists()
    }

    @Test fun `with notifications and full screen refused the card is still posted and the Alarms page shows both banners`() {
        shadowOf(nm).setNotificationsEnabled(false)
        ClockAlerts.canFullScreen = { false }
        try {
            val state = ClockAlerts.state(app)
            assertFalse(state.notifications)
            assertFalse(state.fullScreenAllowed)
            val plan = AlarmAlert.plan(state)
            assertTrue("the card is posted whatever the grants are", plan.post)
            assertEquals(listOf(AlarmAlert.Banner.NOTIFICATIONS_OFF, AlarmAlert.Banner.FULL_SCREEN_OFF), plan.banners)
            // the service still builds and hands over the same card: alarm channel, buttons, full-screen intent
            ringing()
            val service = Robolectric.buildService(ClockService::class.java).create()
            service.startCommand(0, 0)
            val n = shadowOf(service.get()).lastForegroundNotification
            assertNotNull("the ring card is handed to the system", n)
            assertEquals(AlarmAlert.CHANNEL, n.channelId)
            assertTrue(titles(n).containsAll(listOf("Stop", "Snooze · 07:15")))
            assertNotNull(n.fullScreenIntent)
            service.destroy()
            ClockEngine.update(app) { ClockData() }
            compose.setContent { AlarmsScreen() }
            compose.waitForIdle()
            compose.onNodeWithTag(ClockTags.BANNER_NOTIFICATIONS).assertExists()
            compose.onNodeWithTag(ClockTags.BANNER_FULL_SCREEN).assertExists()
            compose.onNodeWithTag(ClockTags.ALERT_STATUS).assertExists()
        } finally {
            shadowOf(nm).setNotificationsEnabled(true)
        }
    }

    @Test fun `a lowered alarm channel is a banner of its own`() {
        ClockNotifications.channels(app)
        nm.getNotificationChannel(AlarmAlert.CHANNEL).importance = NotificationManager.IMPORTANCE_LOW
        assertEquals(listOf(AlarmAlert.Banner.CHANNEL_QUIET), AlarmAlert.plan(ClockAlerts.state(app)).banners)
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.BANNER_CHANNEL).assertExists()
        nm.deleteNotificationChannel(AlarmAlert.CHANNEL)
    }
}
