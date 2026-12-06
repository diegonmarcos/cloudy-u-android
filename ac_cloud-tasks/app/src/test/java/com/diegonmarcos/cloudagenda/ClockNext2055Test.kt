package com.diegonmarcos.cloudagenda

import android.app.Notification
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.AlarmMode
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.DndAction
import com.diegonmarcos.clocktools.NextCard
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/**
 * #2055 the persistent next-alarm card on Android (Robolectric), through the one way the Clock changes (ClockEngine):
 *  - saving an alarm that is on posts the card (title, Today / Tomorrow and time, mode, the header counting down to the
 *    ring), on its own silent low channel, with Skip next and Open alarms; switching it off removes it, on brings it back;
 *  - a Do Not Disturb entry alone keeps the card ("DND on"); deleting the last entry removes it;
 *  - Skip next (the card's button, ClockEngine.control) moves the card to the ring after and the Alarms row says so;
 *  - the card is never the ring's card (no AlarmAlert.MARK) and never on the ringing channel.
 * clock-2055.sh plants mutants in the wiring these tests hold; NextCardTest (jvm) holds the rules.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockNext2055Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    // 2026-12-02 07:00:00 UTC (a Wednesday)
    private val seven = 1_796_194_800_000L
    private val hour = 3_600_000L
    private val realFullScreen = ClockAlerts.canFullScreen

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        shadowOf(nm).setNotificationsEnabled(true)
        ClockEngine.update(app) { ClockData() }
    }

    @After fun tearDown() {
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
    }

    private fun card(): Notification? = nm.activeNotifications.singleOrNull { it.tag == NextCard.TAG && it.id == NextCard.ID }?.notification
    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    @Test fun `an alarm switched on posts the card, switched off removes it, on again brings it back`() {
        assertNull("no alarm, no card", card())
        val id = ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym", mode = AlarmMode.HYBRID))
        val n = card()!!
        assertEquals("Gym", title(n))
        assertTrue(text(n), text(n).startsWith("Today 08:00"))
        assertTrue(text(n), text(n).contains("Hybrid"))
        // the time left: the header shows the ring's moment, relative ("in 1h")
        assertEquals(seven + hour, n.`when`)
        assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertFalse("no per-second chronometer", n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(listOf("Skip next", "Open alarms"), n.actions.map { it.title.toString() })
        assertTrue("persistent", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        // its own quiet channel, never the ring's, and never read as the ring's card
        assertEquals(NextCard.CHANNEL, n.channelId)
        val ch = nm.getNotificationChannel(NextCard.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_LOW, ch.importance)
        assertNull(ch.sound)
        assertFalse(ch.shouldVibrate())
        assertFalse(n.extras.containsKey(AlarmAlert.MARK))

        val a = ClockEngine.load(app).alarms.single { it.id == id }
        ClockEngine.saveAlarm(app, a.copy(enabled = false))
        assertNull("switched off: the card goes", card())
        ClockEngine.saveAlarm(app, a.copy(enabled = true))
        assertNotNull("switched on again: it is back", card())
        ClockEngine.deleteAlarm(app, id)
        assertNull("deleted: the card goes", card())
    }

    @Test fun `the soonest entry is shown, a DND entry alone keeps the card`() {
        ClockEngine.saveAlarm(app, Alarm(0, 6 * 60, days = ClockLogic.ALL_DAYS, label = "Wake"))
        val dnd = ClockEngine.saveAlarm(app, Alarm(0, 22 * 60, days = ClockLogic.ALL_DAYS, label = "Night", dnd = DndAction.ON))
        // 06:00 has passed today: 22:00 today is sooner than 06:00 tomorrow
        assertEquals("Night", title(card()!!))
        assertTrue(text(card()!!), text(card()!!).startsWith("Today 22:00") && text(card()!!).contains("DND on"))
        ClockEngine.now = { seven + 16 * hour }
        ClockEngine.reschedule(app)
        assertEquals("Wake", title(card()!!))
        assertTrue(text(card()!!), text(card()!!).startsWith("Tomorrow 06:00"))
        // only the DND entry left on
        val wake = ClockEngine.load(app).alarms.single { it.label == "Wake" }
        ClockEngine.saveAlarm(app, wake.copy(enabled = false))
        assertEquals("Night", title(card()!!))
        ClockEngine.deleteAlarm(app, dnd)
        assertNull(card())
    }

    @Test fun `Skip next moves the card to the ring after and the Alarms row says so`() {
        val id = ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        assertEquals(seven + hour, card()!!.`when`)
        ClockEngine.control(app, NextCard.OP_SKIP, ClockLogic.alarmKey(id))
        assertEquals(seven + 25 * hour, card()!!.`when`)
        assertTrue(text(card()!!), text(card()!!).startsWith("Tomorrow 08:00"))
        assertEquals(seven + hour, ClockEngine.load(app).alarms.single().skipUntil)
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.alarmDetail(id), useUnmergedTree = true).assertTextContains("next skipped", substring = true)
        // a one-off alarm skipped is switched off, and with nothing else on the card goes
        ClockEngine.deleteAlarm(app, id)
        val once = ClockEngine.saveAlarm(app, Alarm(0, 9 * 60, days = 0, label = "Once"))
        assertNotNull(card())
        ClockEngine.control(app, NextCard.OP_SKIP, ClockLogic.alarmKey(once))
        assertFalse(ClockEngine.load(app).alarms.single().enabled)
        assertNull(card())
    }

    @Test fun `the ringing card and the next-alarm card are two cards on two channels`() {
        ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        assertTrue(nm.activeNotifications.none { it.notification.channelId == ClockNotifications.CH_RING && it.tag == NextCard.TAG })
        assertTrue(ClockNotifications.CH_NEXT != ClockNotifications.CH_RING)
    }
}
