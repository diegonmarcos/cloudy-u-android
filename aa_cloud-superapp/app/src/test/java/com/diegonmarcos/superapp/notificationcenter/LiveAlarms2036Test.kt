package com.diegonmarcos.superapp.notificationcenter

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.clocktools.Alarm
import com.diegonmarcos.clocktools.AlarmAlert
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.clocktools.ClockLogic
import com.diegonmarcos.clocktools.ClockNotifications
import com.diegonmarcos.clocktools.Ring
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

/**
 * #2036 the Notify page's live alarm card: built from the ring notification libs:clock-tools posts (any fleet app's, read
 * through the notification listener) and from this app's own clock store, with the ring's own buttons.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveAlarms2036Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    // 2026-12-02 07:00:00 UTC
    private val seven = 1_796_194_800_000L
    private val tasks = "com.diegonmarcos.cloudagenda"

    @Before fun setUp() {
        ClockEngine.now = { seven }
        ClockEngine.zone = { ZoneId.of("UTC") }
        ClockEngine.update(ctx) { ClockData() }
    }

    @After fun tearDown() {
        ClockEngine.update(ctx) { ClockData() }
        ClockEngine.now = { System.currentTimeMillis() }
        ClockEngine.zone = { ZoneId.systemDefault() }
    }

    private fun ringing(): ClockData = ClockEngine.update(ctx) {
        ClockData(alarms = listOf(Alarm(1, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Wake up", snoozeMinutes = 15, snoozeTimes = 3)),
            ringing = listOf(Ring("alarm:1", "Wake up", seven)), seq = 1)
    }

    @Test fun `a ring notification becomes a live card with every button of the ring`() {
        val n = ClockNotifications.ongoing(ctx, ringing(), seven)
        assertTrue(LiveAlarms.marked(n))
        val card = LiveAlarms.card(tasks, "Cloud Tasks", own = false, n = n)!!
        assertEquals("$tasks/alarm:1", card.id)
        assertEquals("Cloud Tasks", card.app)
        assertEquals("Wake up", card.title)
        assertTrue(card.text, card.text.contains("Ringing since 07:00"))
        assertFalse(card.snoozed)
        assertEquals(listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss"), card.buttons.map { it.label })
    }

    @Test fun `a snoozed card of another app keeps Dismiss only, this app's own keeps Ring now too`() {
        ringing()
        ClockEngine.snooze(ctx, "alarm:1")
        val n = nm.activeNotifications.single { it.tag == ClockNotifications.SNOOZED_TAG }.notification
        assertTrue(LiveAlarms.marked(n))
        val foreign = LiveAlarms.card(tasks, "Cloud Tasks", own = false, n = n)!!
        assertTrue(foreign.snoozed)
        assertEquals(listOf("Dismiss"), foreign.buttons.map { it.label })
        assertEquals(listOf("Dismiss", "Ring now"), LiveAlarms.card(ctx.packageName, "SuperApp", own = true, n = n)!!.buttons.map { it.label })
        assertEquals(1, LiveAlarms.shownButtons(ringing = false, own = false, count = 2))
        assertEquals(5, LiveAlarms.shownButtons(ringing = true, own = false, count = 5))
        assertEquals(0, LiveAlarms.shownButtons(ringing = false, own = false, count = 0))
    }

    @Test fun `a notification without the clock mark is not a live alarm`() {
        val plain = Notification.Builder(ctx, "any").setContentTitle("Mail").build()
        assertFalse(LiveAlarms.marked(plain))
        assertNull(LiveAlarms.card(tasks, "Cloud Tasks", own = false, n = plain))
        assertFalse(LiveAlarms.marked(null))
    }

    @Test fun `ringing cards come first, one card per alarm`() {
        fun c(id: String, snoozed: Boolean, since: Long) = LiveAlarms.Card(id, tasks, "Cloud Tasks", id, "", snoozed, since, emptyList())
        val a = c("a", true, 1); val b = c("b", false, 9); val d = c("d", false, 3)
        assertEquals(listOf("d", "b", "a"), LiveAlarms.order(listOf(a, b, d, c("b", false, 9))).map { it.id })
    }

    @Test fun `an alarm ringing in this app's own store is a live card without the listener`() {
        assertEquals(emptyList<LiveAlarms.Card>(), LiveAlarms.cards(ctx, "SuperApp"))
        ringing()
        val card = LiveAlarms.cards(ctx, "SuperApp").single()
        assertEquals(ctx.packageName + "/alarm:1", card.id)
        assertEquals(listOf("Stop", "Snooze · 07:15", "+5 min", "+10 min", "Dismiss"), card.buttons.map { it.label })
        val before = LiveAlarms.epoch.value
        LiveAlarms.changed()
        assertEquals(before + 1, LiveAlarms.epoch.value)
    }

    @Test fun `the Notify page draws the live alarm cards first and the listener feeds them`() {
        val main = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp")
        val page = File(main, "launcher/AggregatorStackFragment.kt").readText()
        val i = page.indexOf("RefreshNote(st)"); val j = page.indexOf("if (shade) LiveAlarmCards()"); val k = page.indexOf("for ((i, panel) in above)")
        assertTrue("the live alarm cards are the first cards of a notification page", i in 0 until j && j < k)
        val listener = File(main, "notificationcenter/PhoneNotificationListenerService.kt").readText()
        assertEquals("posted, removed and on connect", 3, Regex("""LiveAlarms\.changed\(\)""").findAll(listener).count())
        assertTrue(listener.contains("fun liveAlarms(): List<LiveAlarms.Posted>?"))
        val cards = File(main, "launcher/LiveAlarmCards.kt").readText()
        assertTrue(cards.contains("b.intent.send()") && cards.contains("LiveAlarms.epoch.collectAsState()") && cards.contains("ClockEngine.changes.collectAsState()"))
    }
}
