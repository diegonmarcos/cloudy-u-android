package com.diegonmarcos.cloudagenda

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockBootReceiver
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockReceiver
import com.diegonmarcos.clocktools.ClockStartup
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/**
 * #2060 the next-alarm card stays in the notification centre whenever an alarm is on (Robolectric, through ClockEngine):
 *  - Android 14+ lets a swipe remove an ongoing card: the card carries a delete intent to this app's own receiver, and that
 *    intent (what the system sends on a swipe) posts it again and counts the swipe; with nothing on it does not come back;
 *  - a force-stop / app update / system kill cancels the app's notifications: the lib's startup provider (every process
 *    start) and the boot / package-replaced receiver put it back; a card already listed is not counted again;
 *  - the Alarms page shows the card's real state (listed or missing) and the put-back counts.
 * clock-2060.sh plants mutants in this wiring; Clock2060Test (jvm) holds the rules.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockPersist2060Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)

    // 2026-12-02 07:00:00 UTC
    private val seven = 1_796_194_800_000L
    private val realFullScreen = ClockAlerts.canFullScreen

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        shadowOf(nm).setNotificationsEnabled(true)
        ClockEngine.update(app) { ClockData() }
        app.getSharedPreferences(ClockEngine.PREFS, 0).edit().remove("next_guard").commit()
    }

    @After fun tearDown() {
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
    }

    private fun card(): Notification? = nm.activeNotifications.singleOrNull { it.tag == NextCard.TAG && it.id == NextCard.ID }?.notification

    /** What the system does on a swipe: the card leaves the shade and its delete intent is sent. */
    private fun swipe() {
        val pi: PendingIntent = card()!!.deleteIntent
        nm.cancel(NextCard.TAG, NextCard.ID)
        assertNull("the swipe removed it", card())
        ClockReceiver().onReceive(app, shadowOf(pi).savedIntent)
    }

    @Test fun `a swipe sends the card's delete intent to this app and the card is posted again`() {
        ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        val n = card()!!
        assertTrue("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull("the card carries a delete intent", n.deleteIntent)
        val sent = shadowOf(n.deleteIntent).savedIntent
        assertEquals("to this app's own (unexported) receiver", ClockReceiver::class.java.name, sent.component?.className)
        assertEquals(ClockEngine.ACTION_CONTROL, sent.action)
        assertEquals(NextCard.OP_REPOST, sent.getStringExtra(ClockEngine.EXTRA_OP))
        swipe()
        assertEquals("Gym", card()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(1, ClockEngine.nextGuard(app).dismissed)
        swipe(); swipe()
        assertNotNull("back after every swipe", card())
        assertEquals(3, ClockEngine.nextGuard(app).dismissed)
        assertEquals(NextCard.Restore.DISMISSED.id, ClockEngine.nextGuard(app).lastReason)
    }

    @Test fun `with nothing on a swipe does not bring a card back`() {
        val id = ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        val pi = card()!!.deleteIntent
        ClockEngine.saveAlarm(app, ClockEngine.load(app).alarms.single { it.id == id }.copy(enabled = false))
        assertNull(card())
        ClockReceiver().onReceive(app, shadowOf(pi).savedIntent)
        assertNull("switched off: no card after a late delete intent", card())
        assertEquals(0, ClockEngine.nextGuard(app).dismissed)
    }

    @Test fun `a new process puts a missing card back (force-stop, update, system kill) and leaves a listed one alone`() {
        ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        assertNotNull(card())
        // the provider runs on a listed card: nothing to put back, nothing counted
        Robolectric.buildContentProvider(ClockStartup::class.java).create()
        assertNotNull(card())
        assertEquals(0, ClockEngine.nextGuard(app).restarts)
        // a force-stop cancels every notification of the app; the next process start brings the card back
        nm.cancelAll()
        assertNull(card())
        Robolectric.buildContentProvider(ClockStartup::class.java).create()
        assertNotNull("put back at process start", card())
        assertEquals(1, ClockEngine.nextGuard(app).restarts)
        assertEquals(NextCard.Restore.PROCESS_START.id, ClockEngine.nextGuard(app).lastReason)
    }

    @Test fun `boot and an app update re-post the card`() {
        ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED)) {
            nm.cancelAll()
            assertNull(card())
            ClockBootReceiver().onReceive(app, Intent(action))
            assertNotNull("after $action", card())
        }
    }

    @Test fun `the Alarms page shows the card's real state and the put-back counts`() {
        ClockEngine.saveAlarm(app, Alarm(0, 8 * 60, days = ClockLogic.ALL_DAYS, label = "Gym"))
        swipe()
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        val line = compose.onNodeWithTag(ClockTags.NEXT_GUARD, useUnmergedTree = true)
        line.assertTextContains("in the notification centre", substring = true)
        line.assertTextContains("put back 1× after a swipe", substring = true)
        line.assertTextContains("swiped away", substring = true)
        // gone and not yet put back: the page says it is missing (the real state, never a flag)
        nm.cancelAll()
        ClockEngine.changes.value = ClockEngine.changes.value + 1
        compose.waitForIdle()
        line.assertTextContains("missing from the notification centre", substring = true)
        assertFalse(ClockEngine.load(app).alarms.isEmpty())
    }
}
