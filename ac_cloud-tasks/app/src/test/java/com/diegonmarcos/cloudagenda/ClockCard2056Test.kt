package com.diegonmarcos.cloudagenda

import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.AlarmMode
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.ClockRingReports
import com.diegonmarcos.clocktools.ClockService
import com.diegonmarcos.clocktools.DndAction
import com.diegonmarcos.clocktools.DndRange
import com.diegonmarcos.clocktools.Ring
import com.diegonmarcos.clocktools.RingActivity
import com.diegonmarcos.clocktools.RingReport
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.ZoneId

/**
 * #2056 on Android (Robolectric):
 *  - the phone's failure reproduced: the ring card handed to the system with startForeground never reaches the notification
 *    centre (the Samsung A37 report: every grant given, "card in the notification centre: no", no ring screen). The first look
 *    finds it missing, the card is posted again on its own (same channel, buttons, full-screen intent and mark) and the ring
 *    screen is started directly; the report keeps the look (first posted no, posted again yes, the app's notifications listed).
 *    Red on the code before #2056, which handed the card over once and only looked again to write "no".
 *  - one visible ring card: while the card posted again is up, the service's own notification is minimal (no mark, no full
 *    screen); when the service's card is there, nothing is posted again; the card leaves with its ring;
 *  - every permission is granted in Configs > Perms: the Alarms page shows each one's real state and links there, no Allow;
 *  - every alarm is titled ("Alarm 07:00" prefilled, required, on the row); the mode is three switch rows, exactly one on;
 *  - a Do Not Disturb entry has its own range editor and its row reads "DND 22:00 to 07:00"; #2054 entries migrate.
 * clock-2056.sh plants mutants in the code these tests hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockCard2056Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val main get() = shadowOf(Looper.getMainLooper())

    // 2026-12-02 07:00:00 UTC
    private val seven = 1_796_194_800_000L
    private val key = "alarm:1"
    private val realFullScreen = ClockAlerts.canFullScreen
    private val realScreenOn = ClockAlerts.canTurnScreenOn
    private var service: ServiceController<ClockService>? = null

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        ClockAlerts.canTurnScreenOn = { true }
        shadowOf(nm).setNotificationsEnabled(true)
        shadowOf(nm).setNotificationPolicyAccessGranted(false)
        // the phone: screen off, locked
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        ClockEngine.update(app) { ClockData() }
        app.getSharedPreferences(ClockEngine.PREFS, 0).edit().remove("ring_reports").commit()
    }

    @After fun tearDown() {
        service?.destroy()
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
        ClockAlerts.canTurnScreenOn = realScreenOn
        shadowOf(nm).setNotificationsEnabled(true)
    }

    private fun ring(): ClockService {
        val a = Alarm(1, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Wake up", vibrate = false, sound = Alarm.SILENT, snoozeMinutes = 15, snoozeTimes = 3)
        ClockEngine.update(app) { ClockData(alarms = listOf(a), ringing = listOf(Ring(key, a.label, seven)), seq = 1) }
        val s = Robolectric.buildService(ClockService::class.java).create()
        service = s
        s.startCommand(0, 0)
        main.idle()
        return s.get()
    }

    private fun marked() = nm.activeNotifications.filter { it.notification.extras.getString(AlarmAlert.MARK) == key }
    private fun started(): List<String> = generateSequence { shadowOf(app).nextStartedActivity }.mapNotNull { it.component?.className }.toList()
    private fun stored() = ClockEngine.load(app)
    private fun report() = ClockRingReports.last(app)!!

    /** What the Samsung A37 did: the service's card (startForeground) is not among the notifications. */
    private fun systemDropsTheServiceCard() = nm.cancel(ClockNotifications.ONGOING_ID)

    // ── the ring card ───────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a ring card the system never lists is posted again on its own and the ring screen is started directly`() {
        ring()
        systemDropsTheServiceCard()
        assertTrue("the phone's state: no ring card at all", marked().isEmpty())
        started()
        main.idleFor(Duration.ofMillis(RingReport.CHECK_FIRST_MS + 100))
        val cards = marked()
        assertEquals("the ring card is back, once", 1, cards.size)
        val c = cards.single()
        assertEquals(ClockNotifications.RING_TAG, c.tag)
        assertEquals(ClockNotifications.CH_RING, c.notification.channelId)
        assertEquals(Notification.CATEGORY_ALARM, c.notification.category)
        assertNotNull("it opens the ring screen over the lock screen", c.notification.fullScreenIntent)
        assertEquals("Wake up", c.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(c.notification.actions.orEmpty().map { it.title.toString() }.containsAll(listOf("Stop", "Snooze · 07:15")))
        assertTrue("the ring screen is started directly", RingActivity::class.java.name in started())
        // the ring screen opens; the last look writes the report
        ClockRingReports.launched(app, stored())
        main.idleFor(Duration.ofMillis(ClockRingReports.CHECK_AFTER_MS))
        val r = report()
        assertFalse("the first look found no card", r.firstPosted)
        assertTrue("it was posted again", r.reposted)
        assertTrue("the last look finds it", r.posted && r.checked)
        assertTrue(r.activityTried)
        assertTrue("the app's notifications at the look are listed", r.listed.isNotBlank())
        assertEquals(RingReport.Step.CARD_REPOSTED, r.step())
    }

    @Test fun `there is one visible ring card, the service's is minimal while the card posted again is up, and both leave with the ring`() {
        val s = ring()
        main.idleFor(Duration.ofMillis(RingReport.CHECK_FIRST_MS + 100))
        assertNull("the service's card was there: nothing posted again", s.fallbackKey)
        assertEquals(listOf<String?>(null), marked().map { it.tag })
        assertTrue(report().firstPosted)
        // now the phone's case
        ClockEngine.dismiss(app, key); main.idle()
        ClockEngine.update(app) { d -> d.copy(ringing = listOf(Ring(key, "Wake up", seven))) }; main.idle()
        systemDropsTheServiceCard()
        main.idleFor(Duration.ofMillis(RingReport.CHECK_FIRST_MS + 100))
        assertEquals(key, s.fallbackKey)
        s.refresh(); main.idle()
        assertEquals("one ring card", 1, marked().size)
        assertEquals("one full-screen intent", 1, nm.activeNotifications.count { it.notification.fullScreenIntent != null })
        val fgs = shadowOf(s).lastForegroundNotification
        assertNotNull(fgs)
        assertNull("the service's notification carries no ring mark", fgs.extras.getString(AlarmAlert.MARK))
        assertNull("nor the full-screen intent", fgs.fullScreenIntent)
        assertEquals(ClockNotifications.CH_RUNNING, fgs.channelId)
        ClockEngine.dismiss(app, key); main.idle()
        assertTrue("the card leaves with its ring", marked().isEmpty())
        assertNull(s.fallbackKey)
    }

    // ── permissions: Configs > Perms only ───────────────────────────────────────────────────────────────────────────────

    @Test fun `the Alarms page shows every missing grant's real state and links to Configs Perms, never asking itself`() {
        shadowOf(nm).setNotificationsEnabled(false)
        ClockAlerts.canFullScreen = { false }
        ClockAlerts.canTurnScreenOn = { false }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.BANNER_NOTIFICATIONS).assertExists()
        compose.onNodeWithTag(ClockTags.BANNER_FULL_SCREEN).assertExists()
        compose.onNodeWithTag(ClockTags.BANNER_TURN_SCREEN_ON).assertExists()
        compose.onNodeWithTag(ClockTags.DND_PERMS_LINK).assertExists()
        compose.onNodeWithTag(ClockTags.DND_ALLOW).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.FULL_SCREEN_ASK).assertDoesNotExist()
        compose.onNodeWithText("Allow").assertDoesNotExist()
        started()
        compose.onNodeWithTag(ClockTags.BANNER_FULL_SCREEN + ":link").performClick()
        compose.waitForIdle()
        assertEquals("the link opens Configs > Perms (libs:perms), not a system grant page",
            listOf("com.diegonmarcos.superapp.perms.PermsActivity"), started())
        assertTrue(ClockAlerts.RING_PERMS.containsAll(listOf("notifications", "exact_alarm", "full_screen_intent", "turn_screen_on")))
    }

    // ── titles and the mode rows ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a new alarm's title is prefilled, required and shown on its row, and one stored without reads as its default`() {
        ClockEngine.update(app) { ClockData(alarms = listOf(Alarm(1, 7 * 60 + 30)), seq = 1) }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.alarmTitle(1), useUnmergedTree = true).assertTextContains("Alarm 07:30")
        compose.onNodeWithTag(ClockTags.ADD_ALARM).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.ALARM_NAME).assertTextContains("Alarm 07:00")
        compose.onNodeWithTag(ClockTags.ALARM_NAME).performTextClearance()
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.ALARM_NAME_ERROR).assertExists()
        compose.onNodeWithTag(ClockTags.SAVE).performClick()
        compose.waitForIdle()
        assertEquals("a blank title is not saved", 1, stored().alarms.size)
        compose.onNodeWithTag(ClockTags.ALARM_NAME).performTextInput("Gym")
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.SAVE).performClick()
        compose.waitForIdle()
        val gym = stored().alarms.single { it.id != 1L }
        assertEquals("Gym", gym.label)
        compose.onNodeWithTag(ClockTags.alarmTitle(gym.id), useUnmergedTree = true).assertTextContains("Gym")
    }

    @Test fun `the mode is three switch rows with exactly one on, and the sound and the vibration pattern stay`() {
        ClockEngine.update(app) { ClockData(alarms = listOf(Alarm(1, 7 * 60, label = "Gym", mode = AlarmMode.SOUND)), seq = 1) }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.alarmRow(1)).performClick()
        compose.waitForIdle()
        for (m in AlarmMode.entries) compose.onNodeWithTag(ClockTags.modeRow(m.id)).performScrollTo().assertExists()
        compose.onNodeWithText("1 min vibration, then sound").assertExists()
        compose.onNodeWithTag(ClockTags.ROW_SOUND).performScrollTo().assertExists()
        compose.onNodeWithTag(ClockTags.ROW_VIBRATION).performScrollTo().assertExists()
        compose.onNodeWithTag(ClockTags.ROW_MODE).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.modeRow(AlarmMode.VIBRATION.id)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.SAVE).performClick()
        compose.waitForIdle()
        assertEquals(AlarmMode.VIBRATION, stored().alarms.single().mode)
    }

    // ── Do Not Disturb ranges ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a DND entry has its own range editor and its row reads DND 22 00 to 07 00`() {
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.ADD_DND).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.DND_EDITOR).assertExists()
        compose.onNodeWithTag(ClockTags.DND_RANGE_SUMMARY).assertTextContains("22:00 to 07:00", substring = true).assertTextContains("9 h", substring = true)
        compose.onNodeWithTag(ClockTags.ROW_SOUND).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.ROW_SNOOZE).assertDoesNotExist()
        compose.onNodeWithTag(ClockTags.DND_EDITOR_PERMS).assertExists()
        compose.onNodeWithTag(ClockTags.DND_SAVE).performClick()
        compose.waitForIdle()
        val e = stored().alarms.single()
        assertEquals(DndAction.ON, e.dnd)
        assertEquals(22 * 60, e.minuteOfDay)
        assertEquals(7 * 60, e.dndEnd)
        assertEquals("Do Not Disturb", e.label)
        compose.onNodeWithTag(ClockTags.alarmTime(e.id), useUnmergedTree = true).assertTextContains("DND 22:00 to 07:00")
    }

    @Test fun `a #2054 ON and OFF pair is one range on the page, and the range turns Do Not Disturb on and then off`() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        // a phone always holds a policy (ClockDnd.fire adds alarms to it); Robolectric starts with none
        nm.notificationPolicy = NotificationManager.Policy(0, 0, 0, 0)
        ClockEngine.update(app) { ClockData(alarms = listOf(
            Alarm(1, 22 * 60, days = ClockLogic.ALL_DAYS, label = "Night", dnd = DndAction.ON),
            Alarm(2, 7 * 60, days = ClockLogic.ALL_DAYS, dnd = DndAction.OFF)), seq = 2) }
        assertEquals(listOf(1L), stored().alarms.map { it.id })
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.alarmTime(1), useUnmergedTree = true).assertTextContains("DND 22:00 to 07:00")
        compose.onNodeWithTag(ClockTags.alarmRow(2)).assertDoesNotExist()
        val ten = seven + 15 * 60 * ClockLogic.MINUTE_MS
        ClockEngine.now = { ten }
        ClockEngine.fire(app, "alarm:1")
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        val end = stored().alarms.single().dndOffAt
        assertEquals(seven + 24 * 60 * ClockLogic.MINUTE_MS, end)
        ClockEngine.now = { end }
        ClockEngine.fire(app, DndRange.key(1))
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        assertEquals(0L, stored().alarms.single().dndOffAt)
    }
}
