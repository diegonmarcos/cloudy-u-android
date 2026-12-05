package com.diegonmarcos.cloudagenda

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.PowerManager
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.pm.PackageInfoCompat
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.ClockAlerts
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.ClockReceiver
import com.diegonmarcos.clocktools.ClockRingReports
import com.diegonmarcos.clocktools.ClockService
import com.diegonmarcos.clocktools.Ring
import com.diegonmarcos.clocktools.RingActivity
import com.diegonmarcos.clocktools.RingReport
import com.diegonmarcos.clocktools.ui.AlarmsScreen
import com.diegonmarcos.clocktools.ui.ClockTags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowPowerManager
import java.time.Duration
import java.time.ZoneId

/**
 * #2036 reopened 2026-12-05 (the card and the ring screen missing on a Samsung phone), under Robolectric:
 *  - the full-screen access refused (Android 14+'s default for an app outside the alarm/calling role): the service still posts
 *    the heads-up card on the alarm channel with every button, and the ring screen is started directly beside it;
 *  - notifications off for the app: nothing can be posted, the report names that step and the ring screen is started directly;
 *  - Volume Down stops the ring through the service's media session (any screen state), through a lowered stream, and on
 *    the ring screen; Volume Up does not;
 *  - the ring report's fields (host app and build, notifications, channel importance, full-screen access, card posted, ring
 *    screen opened, how it ended), its log line, and its card on the Alarms page.
 * clock-2036b.sh plants mutants in the code these tests hold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClockRing2036bTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules = composeChain(compose)

    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private val main get() = shadowOf(Looper.getMainLooper())

    // 2026-12-02 07:00:00 UTC
    private val seven = 1_796_194_800_000L
    private val key = "alarm:1"
    private val DAY = 24 * 60 * ClockLogic.MINUTE_MS
    private val realFullScreen = ClockAlerts.canFullScreen
    private var service: ServiceController<ClockService>? = null

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockAlerts.canFullScreen = { true }
        shadowOf(nm).setNotificationsEnabled(true)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        ClockEngine.update(app) { ClockData() }
        app.getSharedPreferences(ClockEngine.PREFS, 0).edit().remove("ring_reports").commit()
        ShadowLog.clear()
    }

    @After fun tearDown() {
        service?.destroy()
        ClockEngine.update(app) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
        ClockAlerts.canFullScreen = realFullScreen
        shadowOf(nm).setNotificationsEnabled(true)
    }

    private fun ringing(): ClockData {
        val alarm = Alarm(1, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Wake up", vibrate = false, sound = Alarm.SILENT, snoozeMinutes = 15, snoozeTimes = 3)
        return ClockEngine.update(app) { ClockData(alarms = listOf(alarm), ringing = listOf(Ring(key, alarm.label, seven)), seq = 1) }
    }

    /** The alarm rings and the service shows it (its card handed to the system, the report written). */
    private fun ring(): ClockService {
        ringing()
        val s = Robolectric.buildService(ClockService::class.java).create()
        service = s
        s.startCommand(0, 0)
        main.idle()
        return s.get()
    }

    private fun card() = nm.activeNotifications.singleOrNull { it.id == ClockNotifications.ONGOING_ID }?.notification
    private fun titles(n: Notification) = n.actions.orEmpty().map { it.title.toString() }
    private fun stored() = ClockEngine.load(app)
    private fun report() = ClockRingReports.last(app)!!
    private fun afterCheck() = main.idleFor(Duration.ofMillis(ClockRingReports.CHECK_AFTER_MS + 500))

    /** Every activity started since the last call, by class name. */
    private fun started(): List<String> = generateSequence { shadowOf(app).nextStartedActivity }.mapNotNull { it.component?.className }.toList()

    @Test fun `with the full-screen access refused the heads-up card is still posted with every button and the ring screen is started directly`() {
        ClockAlerts.canFullScreen = { false }
        started()
        ring()
        val n = card()
        assertNotNull("the ring card is posted without the full-screen access", n)
        n!!
        assertEquals(AlarmAlert.CHANNEL, n.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, nm.getNotificationChannel(n.channelId).importance)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertEquals(listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss"), titles(n))
        assertNotNull("the card still asks for full screen (the system shows it as a heads-up)", n.fullScreenIntent)
        assertEquals(RingActivity::class.java.name, shadowOf(n.contentIntent).savedIntent.component?.className)
        assertTrue("the ring screen is started directly beside the card", RingActivity::class.java.name in started())
        afterCheck()
        val r = report()
        assertFalse(r.canFullScreen)
        assertTrue(r.notificationsEnabled)
        assertTrue("the card is among the active notifications", r.posted && r.checked)
        assertTrue(r.activityTried)
        assertEquals(RingReport.Step.FULL_SCREEN_DENIED, r.step())
        assertEquals(AlarmAlert.Shows.HEADS_UP, r.shows())
        // and each button still works from the posted card
        ClockReceiver().onReceive(app, shadowOf(n.actions.first { it.title.toString() == "Stop" }.actionIntent).savedIntent)
        main.idle()
        assertTrue(stored().ringing.isEmpty())
        assertEquals(RingReport.BY_STOP, report().stoppedBy)
    }

    @Test fun `with notifications off the report names that step and the ring screen is started directly`() {
        shadowOf(nm).setNotificationsEnabled(false)
        started()
        ring()
        assertTrue(RingActivity::class.java.name in started())
        afterCheck()
        val r = report()
        assertFalse(r.notificationsEnabled)
        assertFalse("nothing reaches the notification centre", r.posted)
        assertTrue(r.checked)
        assertEquals(RingReport.Step.NOTIFICATIONS_OFF, r.step())
        assertEquals(AlarmAlert.Shows.NOTHING, r.shows())
    }

    @Test fun `the ring's media session takes the volume keys on the alarm stream, Volume Down stops the alarm and Volume Up does not`() {
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 4, 0)
        val s = ring()
        val session = s.volumeSession
        assertNotNull("a ringing alarm holds a media session (the system's default volume session)", session)
        assertTrue("the session is active", session!!.isActive)
        // what the system does with a volume key routed to that session: it steps the session's (alarm) stream
        am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_RAISE, 0)
        app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
        main.idle()
        assertEquals("Volume Up leaves it ringing", listOf(key), stored().ringing.map { it.key })
        am.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_LOWER, 0)
        app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
        main.idle()
        assertTrue("Volume Down stopped it", stored().ringing.isEmpty())
        assertTrue("its card is gone", card() == null)
        assertEquals(RingReport.BY_VOLUME_DOWN, report().stoppedBy)
        assertEquals("the step is undone", 5, am.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals("the session is released once nothing rings", null, s.volumeSession)
    }

    @Test fun `the screen is turned on while it rings, again when it is switched off, and let go when it stops`() {
        ring()
        val first = ShadowPowerManager.getLatestWakeLock()
        assertNotNull(first)
        assertEquals(ClockService.SCREEN_WAKE_TAG, shadowOf(first).tag)
        assertTrue("the screen wake lock is held while it rings", first!!.isHeld)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        main.idle()
        val again = ShadowPowerManager.getLatestWakeLock()!!
        assertTrue("switched off while ringing, the screen is turned on again", again !== first && again.isHeld && shadowOf(again).tag == ClockService.SCREEN_WAKE_TAG)
        ClockEngine.dismiss(app, key)
        main.idle()
        assertFalse("let go once nothing rings", again.isHeld)
    }

    @Test fun `a Stop is recorded on the ring that ends, never on an older ring of the same alarm left open`() {
        ring()
        // the same alarm a day later, its first ring never answered (a phone that lost the process mid-ring)
        service?.destroy(); service = null
        ClockEngine.now = { seven + DAY }
        ClockEngine.update(app) { d -> d.copy(ringing = listOf(Ring(key, "Wake up", seven + DAY))) }
        val s = Robolectric.buildService(ClockService::class.java).create(); service = s; s.startCommand(0, 0); main.idle()
        ClockEngine.dismiss(app, key)
        val all = ClockRingReports.all(app)
        assertEquals(RingReport.BY_STOP, all.single { it.at == seven + DAY }.stoppedBy)
        assertEquals("the older ring's report is untouched", "", all.single { it.at == seven }.stoppedBy)
    }

    @Test fun `a stream lowered by the volume key while ringing stops the alarm and the step is undone`() {
        val am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        ring()
        am.setStreamVolume(AudioManager.STREAM_ALARM, 6, 0)
        app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
        main.idle()
        assertEquals("a step up does nothing", listOf(key), stored().ringing.map { it.key })
        am.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        app.sendBroadcast(Intent(ClockService.VOLUME_CHANGED))
        main.idle()
        assertTrue("a step down stopped it", stored().ringing.isEmpty())
        assertEquals("the step is undone", 6, am.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals(RingReport.BY_VOLUME_DOWN, report().stoppedBy)
    }

    @Test fun `Volume Down on the ring screen stops the alarm, and with nothing ringing it is a plain volume key`() {
        ringing()
        val c = Robolectric.buildActivity(RingActivity::class.java).setup()
        assertTrue(c.get().onKeyDown(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertTrue(stored().ringing.isEmpty())
        assertFalse(ClockEngine.volumeDown(app))
        c.destroy()
    }

    @Test fun `the ring report records the app, its build, every grant, the card, the ring screen and the end`() {
        ring()
        var r = report()
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        assertEquals(seven, r.at)
        assertEquals(key, r.key)
        assertEquals("Wake up", r.label)
        assertEquals(app.packageName, r.host)
        assertEquals(info.versionName.orEmpty(), r.version)
        assertEquals(PackageInfoCompat.getLongVersionCode(info), r.versionCode)
        assertEquals(34, r.sdk)
        assertTrue(r.notificationsEnabled)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, r.channelImportance)
        assertTrue(r.canFullScreen)
        assertTrue(r.fullScreenAttached)
        assertFalse("not checked before the post had time to land", r.checked)
        assertFalse("every grant held: no direct start", r.activityTried)
        afterCheck()
        r = report()
        assertTrue(r.checked && r.posted)
        assertEquals(RingReport.Step.OK, r.step())
        val c = Robolectric.buildActivity(RingActivity::class.java).setup()
        assertTrue("the ring screen opened", report().activityLaunched)
        c.destroy()
        // a lowered channel is read again at the check
        nm.getNotificationChannel(AlarmAlert.CHANNEL).importance = NotificationManager.IMPORTANCE_LOW
        ClockRingReports.check(app, key, seven)
        assertEquals(NotificationManager.IMPORTANCE_LOW, report().channelImportance)
        assertEquals(RingReport.Step.CHANNEL_LOW, report().step())
        nm.deleteNotificationChannel(AlarmAlert.CHANNEL)
        ClockNotifications.channels(app)
        ClockEngine.snooze(app, key)
        assertEquals(RingReport.BY_SNOOZE, report().stoppedBy)
        assertEquals(seven, report().stoppedAt)
        // one line per write in the app's log route (logcat, tag ClockRingReport)
        val lines = ShadowLog.getLogsForTag(ClockRingReports.TAG).map { it.msg }
        assertTrue(lines.toString(), lines.size >= 3 && lines.all { it.contains("\"step\"") && it.contains("\"host\":\"${app.packageName}\"") })
        assertTrue(lines.last().contains("\"stopped_by\":\"snooze\""))
    }

    @Test fun `the Alarms page shows the last ring's report and its failed step`() {
        shadowOf(nm).setNotificationsEnabled(false)
        ring()
        afterCheck()
        service?.destroy(); service = null
        ClockEngine.update(app) { ClockData() }
        compose.setContent { AlarmsScreen() }
        compose.waitForIdle()
        compose.onNodeWithTag(ClockTags.RING_REPORT).assertExists()
        compose.onNodeWithTag(ClockTags.RING_REPORT_STEP).assertExists()
        assertEquals(RingReport.Step.NOTIFICATIONS_OFF, report().step())
    }
}
