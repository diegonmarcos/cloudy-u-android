package com.diegonmarcos.clocktools

import com.diegonmarcos.clocktools.ClockLogic.MINUTE_MS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.TimeZone

/**
 * #2036 a ringing alarm's card and full-screen alert, as rules: the channel move, the buttons (Stop, Snooze, +5, +10,
 * Dismiss), the fixed snoozes, the snoozed card (Dismiss, Ring now), and what the phone shows for the grants it holds.
 * test-clock-1970.yml plants a mutant for each rule and this suite must turn red on every one.
 */
class AlarmAlertTest {
    private val now = 1_800_000_000_000L
    private fun card(key: String, snoozable: Boolean) = RingCard.of(key, snoozable, "07:10")
    private fun labels(key: String, snoozable: Boolean, own: Int) = AlarmAlert.actions(card(key, snoozable), key, snoozable, own).map { it.label }
    private val granted = AlarmAlert.State(notifications = true, channelImportance = AlarmAlert.IMPORTANCE_HIGH, fullScreenAllowed = true)

    @Test fun `the ring is posted on a new channel and the old one is retired`() {
        assertEquals("clock_alarm_v2", AlarmAlert.CHANNEL)
        assertFalse(AlarmAlert.CHANNEL in AlarmAlert.OLD_CHANNELS, "the new channel is not one of the retired ids")
        assertEquals(listOf("clock_ring"), AlarmAlert.stale(listOf("clock_running", "clock_ring", "clock_alarm_v2")))
        assertEquals(emptyList<String>(), AlarmAlert.stale(listOf("clock_running", "clock_alarm_v2")))
        assertFalse(AlarmAlert.CHANNEL_SNOOZED == AlarmAlert.CHANNEL)
    }

    @Test fun `a ringing alarm's card has Stop, Snooze, the fixed snoozes and Dismiss, in that order`() {
        assertEquals(listOf(RingCard.STOP, "snooze:07:10", "snooze_plus:5", "snooze_plus:10", RingCard.DISMISS), labels("alarm:7", true, 15))
        val acts = AlarmAlert.actions(card("alarm:7", true), "alarm:7", true, 15)
        assertEquals(listOf("dismiss" to "alarm:7", "snooze" to "alarm:7", "snooze_5" to "alarm:7", "snooze_10" to "alarm:7", "dismiss_all" to ""), acts.map { it.op to it.key })
        // Stop, the alarm's own Snooze and +5 are the three the stock template draws
        assertEquals(listOf("dismiss", "snooze", "snooze_5"), acts.take(AlarmAlert.TEMPLATE_BUTTONS).map { it.op })
    }

    @Test fun `a fixed snooze equal to the alarm's own is not drawn twice`() {
        assertEquals(listOf(RingCard.STOP, "snooze:07:10", "snooze_plus:10", RingCard.DISMISS), labels("alarm:7", true, 5))
        assertEquals(listOf(RingCard.STOP, "snooze:07:10", "snooze_plus:5", RingCard.DISMISS), labels("alarm:7", true, 10))
    }

    @Test fun `an alarm that cannot be snoozed, a timer and a Pomodoro get no snooze buttons`() {
        assertEquals(listOf(RingCard.STOP, RingCard.DISMISS), labels("alarm:7", false, 15))
        assertEquals(listOf(RingCard.STOP, RingCard.PLUS_MINUTE), labels("timer:3", true, 15))
        assertEquals(listOf(RingCard.STOP, RingCard.START), labels(ClockLogic.POMODORO, true, 15))
    }

    @Test fun `a fixed snooze op carries its minutes`() {
        assertEquals(5, AlarmAlert.snoozeMinutes("snooze_5"))
        assertEquals(10, AlarmAlert.snoozeMinutes("snooze_10"))
        assertNull(AlarmAlert.snoozeMinutes("snooze"))
        assertNull(AlarmAlert.snoozeMinutes("snooze_0"))
        assertNull(AlarmAlert.snoozeMinutes("snooze_dismiss"))
        assertNull(AlarmAlert.snoozeMinutes("dismiss"))
    }

    @Test fun `snoozes left counts down, unlimited is null, off is none`() {
        assertEquals(3, AlarmAlert.snoozesLeft(Alarm(1, 420, snoozeTimes = 3)))
        assertEquals(1, AlarmAlert.snoozesLeft(Alarm(1, 420, snoozeTimes = 3, snoozeCount = 2)))
        assertEquals(0, AlarmAlert.snoozesLeft(Alarm(1, 420, snoozeTimes = 3, snoozeCount = 5)))
        assertNull(AlarmAlert.snoozesLeft(Alarm(1, 420, snoozeTimes = 0, snoozeCount = 9)))
        assertEquals(0, AlarmAlert.snoozesLeft(Alarm(1, 420, snoozeOn = false, snoozeTimes = 3)))
    }

    @Test fun `ringing minutes are whole minutes since the ring started`() {
        assertEquals(0L, AlarmAlert.ringingMinutes(now, now + MINUTE_MS - 1))
        assertEquals(2L, AlarmAlert.ringingMinutes(now, now + 2 * MINUTE_MS))
        assertEquals(0L, AlarmAlert.ringingMinutes(now, now - 5 * MINUTE_MS))
    }

    @Test fun `a fixed snooze rings again after its own minutes and counts as a snooze`() {
        val d = ClockData(alarms = listOf(Alarm(1, 420, enabled = false, snoozeMinutes = 9, snoozeTimes = 3, snoozeCount = 1), Alarm(2, 480)),
            ringing = listOf(Ring("alarm:1", "up", now), Ring("timer:6", "tea", now)))
        val s = AlarmAlert.snoozeFor(d, "alarm:1", now, 5)
        assertEquals(now + 5 * MINUTE_MS, s.alarms[0].snoozedUntil)
        assertEquals(2, s.alarms[0].snoozeCount)
        assertTrue(s.alarms[0].enabled, "a snoozed one-off is switched back on")
        assertEquals(Alarm(2, 480), s.alarms[1], "the other alarm is untouched")
        assertEquals(listOf("timer:6"), s.ringing.map { it.key })
        // no minutes: the alarm's own
        assertEquals(ClockLogic.snooze(d, "alarm:1", now), AlarmAlert.snoozeFor(d, "alarm:1", now, 0))
        // the count used up, or not an alarm: dismissed, as ClockLogic.snooze does
        val used = d.copy(alarms = listOf(Alarm(1, 420, snoozeTimes = 3, snoozeCount = 3)))
        assertEquals(ClockLogic.dismiss(used, "alarm:1"), AlarmAlert.snoozeFor(used, "alarm:1", now, 5))
        assertEquals(ClockLogic.dismiss(d, "timer:6"), AlarmAlert.snoozeFor(d, "timer:6", now, 5))
    }

    @Test fun `the snoozed card lists what waits on a snooze, the soonest first`() {
        val d = ClockData(alarms = listOf(
            Alarm(1, 420, snoozedUntil = now + 9 * MINUTE_MS), Alarm(2, 430, snoozedUntil = now + 2 * MINUTE_MS),
            Alarm(3, 440, snoozedUntil = now - 1), Alarm(4, 450, enabled = false, snoozedUntil = now + MINUTE_MS),
            Alarm(5, 460, quiet = true, snoozedUntil = now + MINUTE_MS), Alarm(6, 470, snoozedUntil = now + MINUTE_MS), Alarm(7, 480),
        ), ringing = listOf(Ring("alarm:6", "", now)))
        assertEquals(listOf(2L, 1L), AlarmAlert.snoozed(d, now).map { it.id })
        assertEquals(listOf(AlarmAlert.OP_UNSNOOZE to RingCard.DISMISS, AlarmAlert.OP_RING_NOW to AlarmAlert.RING_NOW),
            AlarmAlert.snoozedActions("alarm:2").map { it.op to it.label })
        assertEquals(listOf("alarm:2", "alarm:2"), AlarmAlert.snoozedActions("alarm:2").map { it.key })
    }

    @Test fun `Dismiss on the snoozed card ends the snooze, a one-off alarm is done and a repeating one stays on`() {
        val d = ClockData(alarms = listOf(
            Alarm(1, 420, enabled = true, snoozedUntil = now + MINUTE_MS, snoozeCount = 2),
            Alarm(2, 430, days = ClockLogic.ALL_DAYS, snoozedUntil = now + MINUTE_MS, snoozeCount = 1),
            Alarm(3, 440, snoozeCount = 1),
        ))
        val one = AlarmAlert.unsnooze(d, "alarm:1")
        assertEquals(Alarm(1, 420, enabled = false), one.alarms[0])
        assertEquals(d.alarms.drop(1), one.alarms.drop(1), "the others are untouched")
        assertEquals(Alarm(2, 430, days = ClockLogic.ALL_DAYS), AlarmAlert.unsnooze(d, "alarm:2").alarms[1])
        assertEquals(d, AlarmAlert.unsnooze(d, "alarm:3"), "an alarm that is not snoozed is left alone")
        assertEquals(emptyList<Alarm>(), AlarmAlert.snoozed(one, now).filter { it.id == 1L })
    }

    @Test fun `Ring now on the snoozed card rings at once`() {
        val d = ClockData(alarms = listOf(Alarm(1, 420, enabled = true, label = "up", snoozedUntil = now + MINUTE_MS, snoozeCount = 1),
            Alarm(2, 430, days = ClockLogic.WEEKDAYS, snoozedUntil = now + MINUTE_MS), Alarm(3, 440)),
            ringing = listOf(Ring("timer:6", "tea", now - 5)))
        val r = AlarmAlert.ringNow(d, "alarm:1", now)
        assertEquals(listOf(Ring("timer:6", "tea", now - 5), Ring("alarm:1", "up", now)), r.ringing)
        assertEquals(Alarm(1, 420, enabled = false, label = "up", snoozeCount = 1), r.alarms[0], "the snooze is over, its count is kept for this ring, a one-off is off again")
        assertTrue(AlarmAlert.ringNow(d, "alarm:2", now).alarms[1].enabled, "a repeating alarm stays on")
        assertEquals(0L, AlarmAlert.ringNow(d, "alarm:2", now).alarms[1].snoozedUntil)
        assertEquals(d, AlarmAlert.ringNow(d, "alarm:3", now), "nothing snoozed, nothing rings")
        assertEquals(d, AlarmAlert.ringNow(d, "alarm:99", now))
        assertTrue(ClockLogic.plan(r, now, TimeZone.of("UTC"), 10 * MINUTE_MS).any { it.key == ClockLogic.SILENCE }, "the silence wakeup is planned for the new ring")
    }

    @Test fun `with every grant an alarm shows full screen and nothing is asked`() {
        val p = AlarmAlert.plan(granted)
        assertTrue(p.post && p.fullScreen)
        assertEquals(AlarmAlert.Shows.FULL_SCREEN, p.shows)
        assertEquals(emptyList<AlarmAlert.Banner>(), p.banners)
    }

    @Test fun `full screen is the default of every alarm and one alarm can switch it off`() {
        assertTrue(Alarm(1, 420).fullScreen)
        val off = AlarmAlert.plan(granted, alarmFullScreen = false)
        assertFalse(off.fullScreen)
        assertTrue(off.post)
        assertEquals(AlarmAlert.Shows.HEADS_UP, off.shows)
        assertEquals(emptyList<AlarmAlert.Banner>(), off.banners)
    }

    @Test fun `without the full-screen grant the card is still posted as a heads-up and a banner asks`() {
        val p = AlarmAlert.plan(granted.copy(fullScreenAllowed = false))
        assertTrue(p.post, "the card is posted")
        assertTrue(p.fullScreen, "the full-screen intent stays on the card: the phone shows it as a heads-up")
        assertEquals(AlarmAlert.Shows.HEADS_UP, p.shows)
        assertEquals(listOf(AlarmAlert.Banner.FULL_SCREEN_OFF), p.banners)
    }

    @Test fun `with notifications off nothing can show, the card is posted all the same and both banners ask`() {
        val p = AlarmAlert.plan(AlarmAlert.State(notifications = false, channelImportance = AlarmAlert.IMPORTANCE_HIGH, fullScreenAllowed = false))
        assertTrue(p.post)
        assertEquals(AlarmAlert.Shows.NOTHING, p.shows)
        assertEquals(listOf(AlarmAlert.Banner.NOTIFICATIONS_OFF, AlarmAlert.Banner.FULL_SCREEN_OFF), p.banners)
    }

    @Test fun `a blocked or lowered alarm channel is its own banner`() {
        val blocked = AlarmAlert.plan(granted.copy(channelImportance = AlarmAlert.IMPORTANCE_NONE))
        assertEquals(AlarmAlert.Shows.NOTHING, blocked.shows)
        assertEquals(listOf(AlarmAlert.Banner.CHANNEL_OFF), blocked.banners)
        val quiet = AlarmAlert.plan(granted.copy(channelImportance = 3))
        assertEquals(AlarmAlert.Shows.SHADE_ONLY, quiet.shows)
        assertEquals(listOf(AlarmAlert.Banner.CHANNEL_QUIET), quiet.banners)
        assertTrue(quiet.post && blocked.post)
    }

    @Test fun `the per-alarm full-screen switch is stored`() {
        val d = ClockData(alarms = listOf(Alarm(1, 420, fullScreen = false), Alarm(2, 430)))
        assertEquals(d, ClockCodec.decode(ClockCodec.encode(d)))
        assertFalse(ClockCodec.decode(ClockCodec.encode(d)).alarms[0].fullScreen)
        assertTrue(ClockCodec.decode("""{"alarms":[{"id":3,"minute":420}]}""").alarms.single().fullScreen, "an alarm stored before #2036 rings full screen")
    }
}
