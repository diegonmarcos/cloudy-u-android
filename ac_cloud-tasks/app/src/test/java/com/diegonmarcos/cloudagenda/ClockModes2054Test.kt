package com.diegonmarcos.cloudagenda

import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmMode
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockDnd
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.ClockRingReports
import com.diegonmarcos.clocktools.ClockService
import com.diegonmarcos.clocktools.DndAction
import com.diegonmarcos.clocktools.DndRule
import com.diegonmarcos.clocktools.RING_MODE_TAG
import com.diegonmarcos.clocktools.RING_TITLE_TAG
import com.diegonmarcos.clocktools.Ring
import com.diegonmarcos.clocktools.RingPlan
import com.diegonmarcos.clocktools.RingReport
import com.diegonmarcos.clocktools.RingScreen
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
 * #2054 the alarm modes, the fade-in, titles and Do Not Disturb entries on Android (Robolectric), on a fake clock
 * (ClockEngine.now) and the main looper's fake time:
 *  - Hybrid vibrates first and its sound joins at exactly 60 s; stopped or snoozed before that, no sound ever starts;
 *  - Vibration never plays; Sound plays at once, fading in to the alarm's maximum, and the ramp's steps are never taken for a
 *    Volume Down (the level is the player's gain, no stream moves), while a real Volume Down mid-ramp stops it;
 *  - the ring report records the mode and when the sound started; the card and the ring screen show the mode and the title;
 *  - a DND entry turns Do Not Disturb on (alarms still ring) or off and posts a note; without the access it says why.
 * clock-2054.sh plants mutants in the code these tests hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockModes2054Test {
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
    private var service: ServiceController<ClockService>? = null

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        shadowOf(nm).setNotificationsEnabled(true)
        shadowOf(nm).setNotificationPolicyAccessGranted(false)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        ClockEngine.update(app) { ClockData() }
        app.getSharedPreferences(ClockEngine.PREFS, 0).edit().remove("ring_reports").commit()
    }

    @After fun tearDown() {
        service?.destroy()
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
    }

    private fun alarm(mode: AlarmMode, volume: Int = 100, label: String = "Wake up") =
        Alarm(1, 7 * 60, days = ClockLogic.ALL_DAYS, label = label, vibrate = false, mode = mode, volume = volume)

    /** [a] rings since seven and the service runs it. */
    private fun ring(a: Alarm): ClockService {
        ClockEngine.update(app) { ClockData(alarms = listOf(a), ringing = listOf(Ring(key, a.label, seven)), seq = 1) }
        val s = Robolectric.buildService(ClockService::class.java).create()
        service = s
        s.startCommand(0, 0)
        main.idle()
        return s.get()
    }

    /** The fake clock moves to [at] and the main looper runs what was due on the way. */
    private fun advanceTo(at: Long) {
        val step = 250L
        while (ClockEngine.now() < at) {
            val next = minOf(at, ClockEngine.now() + step)
            ClockEngine.now = { next }
            main.idleFor(Duration.ofMillis(step))
        }
    }

    private fun report() = ClockRingReports.last(app)!!
    private fun stored() = ClockEngine.load(app)

    // ── modes ───────────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `Hybrid vibrates first and its sound joins at exactly 60 s, the vibration going on`() {
        val s = ring(alarm(AlarmMode.HYBRID))
        assertTrue("it vibrates from the start", s.isVibrating)
        assertEquals(0L, s.ringRun!!.soundAt)
        assertEquals(0f, s.level)
        assertEquals(AlarmMode.HYBRID.id, report().mode)
        advanceTo(seven + 59_750)
        assertEquals("no sound before the minute", 0L, s.ringRun!!.soundAt)
        advanceTo(seven + 60_000)
        assertEquals(seven + 60_000, s.ringRun!!.soundAt)
        assertTrue("the vibration goes on", s.isVibrating)
        assertEquals("the sound starts low", RingPlan.ramp(100, 0), s.level, 0f)
        assertEquals("the report says when the sound started", seven + 60_000, report().soundAt)
        assertEquals(listOf(key), stored().ringing.map { it.key })
    }

    @Test fun `a Hybrid ring stopped before 60 s never plays a sound`() {
        val s = ring(alarm(AlarmMode.HYBRID))
        advanceTo(seven + 30_000)
        ClockEngine.dismiss(app, key)
        main.idle()
        advanceTo(seven + 3 * 60_000)
        assertNull(s.ringRun)
        assertFalse(s.soundPlaying)
        assertEquals(0f, s.level)
        assertEquals(0L, report().soundAt)
        assertEquals(RingReport.BY_STOP, report().stoppedBy)
    }

    @Test fun `a Hybrid ring snoozed before 60 s never plays a sound`() {
        val s = ring(alarm(AlarmMode.HYBRID))
        advanceTo(seven + 45_000)
        ClockEngine.snooze(app, key)
        main.idle()
        advanceTo(seven + 3 * 60_000)
        assertNull(s.ringRun)
        assertEquals(0f, s.level)
        assertEquals(0L, report().soundAt)
        assertEquals(RingReport.BY_SNOOZE, report().stoppedBy)
    }

    @Test fun `Vibration only vibrates, never a sound`() {
        val s = ring(alarm(AlarmMode.VIBRATION))
        advanceTo(seven + 3 * 60_000)
        assertTrue(s.isVibrating)
        assertFalse(s.soundPlaying)
        assertEquals(0L, s.ringRun!!.soundAt)
        assertEquals(0f, s.level)
        assertEquals(AlarmMode.VIBRATION.id, report().mode)
    }

    // ── #2054 (3b) the fade-in ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `Sound fades in to exactly the alarm's maximum and the ramp is never taken for a Volume Down`() {
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 4, 0)
        val s = ring(alarm(AlarmMode.SOUND, volume = 60))
        assertEquals(seven, report().soundAt)
        assertEquals(60, report().volumeMax)
        var last = s.level
        assertTrue("starts low", last > 0f && last <= 0.06f)
        var t = seven
        while (t < seven + RingPlan.RAMP_MS + 1_000) {
            t += 500
            advanceTo(t)
            // whatever volume broadcast the system sends meanwhile, no stream moved: it is not a Volume Down
            app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
            main.idle()
            assertTrue("never down", s.level >= last)
            assertTrue("never above the maximum", s.level <= 0.6f)
            last = s.level
        }
        assertEquals(0.6f, s.level, 0f)
        assertEquals("still ringing: no step of the ramp was a Volume Down", listOf(key), stored().ringing.map { it.key })
        assertEquals("no stream was moved", 4, am.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    @Test fun `Volume Down mid-ramp stops the sound at once`() {
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        val s = ring(alarm(AlarmMode.SOUND))
        advanceTo(seven + 10_000)
        assertTrue(s.level > 0f && s.level < 1f)
        am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_LOWER, 0)
        app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
        main.idle()
        assertTrue(stored().ringing.isEmpty())
        assertNull(s.ringRun)
        assertEquals(0f, s.level)
        assertEquals(RingReport.BY_VOLUME_DOWN, report().stoppedBy)
        advanceTo(seven + 40_000)
        assertEquals("no later step brings it back", 0f, s.level)
    }

    @Test fun `Stop mid-ramp stops the sound at once`() {
        val s = ring(alarm(AlarmMode.SOUND))
        advanceTo(seven + 12_000)
        ClockEngine.dismiss(app, key)
        main.idle()
        advanceTo(seven + 40_000)
        assertNull(s.ringRun)
        assertEquals(0f, s.level)
    }

    // ── the card, the ring screen, the page (modes and titles) ────────────────────────────────────────────────────────────

    @Test fun `the card and the ring screen show the title and the mode`() {
        ring(alarm(AlarmMode.HYBRID, label = "Gym"))
        val n = nm.activeNotifications.single { it.id == ClockNotifications.ONGOING_ID }.notification
        assertEquals("Gym", n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        assertTrue(n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("Hybrid: sound at 07:01"))
        assertEquals("Gym", report().label)
        compose.setContent { RingScreen {} }
        compose.waitForIdle()
        compose.onNodeWithTag(RING_TITLE_TAG).assertTextContains("Gym")
        compose.onNodeWithTag(RING_MODE_TAG).assertTextContains("Hybrid", substring = true)
    }

    @Test fun `the editor picks the mode and the row shows it with the title`() {
        ClockEngine.update(app) { ClockData(alarms = listOf(alarm(AlarmMode.SOUND, label = "Gym")), seq = 1) }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        // #2056 the title is the row's own line, the mode stays in its detail line
        compose.onNodeWithTag(ClockTags.alarmTitle(1), useUnmergedTree = true).assertTextContains("Gym", substring = true)
        compose.onNodeWithTag(ClockTags.alarmDetail(1), useUnmergedTree = true).assertTextContains("Sound", substring = true)
        compose.onNodeWithTag(ClockTags.alarmRow(1)).performClick()
        compose.waitForIdle()
        // #2056 the mode is a switch row (Sound, Vibration, Hybrid, exactly one on)
        compose.onNodeWithTag(ClockTags.modeRow(AlarmMode.HYBRID.id)).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.SAVE).performClick()
        compose.waitForIdle()
        assertEquals(AlarmMode.HYBRID, stored().alarms.single().mode)
        assertEquals("Gym", stored().alarms.single().label)
        compose.onNodeWithTag(ClockTags.alarmDetail(1), useUnmergedTree = true).assertTextContains("Hybrid", substring = true)
    }

    // ── #2054 (6) Do Not Disturb entries ────────────────────────────────────────────────────────────────────────────────

    private fun dndEntry(action: DndAction) = Alarm(2, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Focus", dnd = action)

    private fun dndNote() = nm.activeNotifications.singleOrNull { it.tag == ClockNotifications.DND_TAG }?.notification

    @Test fun `a DND-on entry turns Do Not Disturb on with alarms let through, and a ringing alarm still rings`() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        nm.notificationPolicy = NotificationManager.Policy(0, 0, 0, 0)
        ClockEngine.update(app) { ClockData(alarms = listOf(alarm(AlarmMode.SOUND), dndEntry(DndAction.ON)), seq = 2) }
        ClockEngine.fire(app, "alarm:2")
        main.idle()
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        assertTrue("alarms pass", nm.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0)
        assertTrue(stored().ringing.isEmpty())
        val note = dndNote()
        assertNotNull("the entry posts a short note", note)
        assertEquals("Focus", note!!.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        assertTrue(note.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().startsWith("Do Not Disturb turned on"))
        // the alarm at the same minute rings while Do Not Disturb is on
        ClockEngine.fire(app, key)
        assertEquals(listOf(key), stored().ringing.map { it.key })
        val s = Robolectric.buildService(ClockService::class.java).create().also { service = it }
        s.startCommand(0, 0); main.idle()
        assertEquals(seven, s.get().ringRun!!.soundAt)
        assertTrue(s.get().level > 0f)
        val card = nm.activeNotifications.single { it.id == ClockNotifications.ONGOING_ID }.notification
        assertEquals(android.app.Notification.CATEGORY_ALARM, card.category)
        assertTrue("the phone's filter and policy let it ring", DndRule.alarmsRing(nm.currentInterruptionFilter, nm.notificationPolicy.priorityCategories))
    }

    @Test fun `a DND-off entry turns Do Not Disturb off`() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        ClockEngine.update(app) { ClockData(alarms = listOf(dndEntry(DndAction.OFF)), seq = 2) }
        ClockEngine.fire(app, "alarm:2")
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        assertTrue(dndNote()!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().startsWith("Do Not Disturb turned off"))
    }

    @Test fun `without the access an entry changes nothing and says why, and the page shows the real grant`() {
        shadowOf(nm).setNotificationPolicyAccessGranted(false)
        val before = nm.currentInterruptionFilter
        ClockEngine.update(app) { ClockData(alarms = listOf(dndEntry(DndAction.ON)), seq = 2) }
        ClockEngine.fire(app, "alarm:2")
        assertEquals(before, nm.currentInterruptionFilter)
        assertFalse(ClockDnd.granted(app))
        assertTrue(dndNote()!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("no Do Not Disturb access"))
        ClockEngine.update(app) { ClockData(alarms = listOf(dndEntry(DndAction.ON)), seq = 2) }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        // the row's detail is merged into its clickable card, the access card's line is a child of the card: read unmerged
        compose.onNodeWithTag(ClockTags.DND_ACCESS).assertExists()
        compose.onNodeWithText("Do Not Disturb access: not granted", substring = true, useUnmergedTree = true).assertExists()
        // #2056 the access is granted in Configs > Perms: the card links there
        compose.onNodeWithTag(ClockTags.DND_PERMS_LINK).assertExists()
        compose.onNodeWithTag(ClockTags.alarmDetail(2), useUnmergedTree = true).assertTextContains("needs Do Not Disturb access", substring = true)
    }
}
