package com.diegonmarcos.clocktools

import com.diegonmarcos.clocktools.ClockLogic.Effect
import com.diegonmarcos.clocktools.ClockLogic.MINUTE_MS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * #2054 (5) alarm titles and (6) Do Not Disturb entries, on a fake clock. A Do Not Disturb entry fires at its time and on its
 * repeat days, turns Do Not Disturb on or off and never rings; a ringing alarm still rings while Do Not Disturb is on; an
 * alarm's title travels from the store to the ring and its report. Planted mutants (test-clock-1970.yml jvm job, dnd-* /
 * title-*) must each turn this suite red.
 */
class DndEntryTest {
    private val madrid = TimeZone.of("Europe/Madrid")
    private fun at(d: Int, h: Int, mi: Int) = LocalDateTime(2026, 10, d, h, mi).toInstant(madrid).toEpochMilliseconds()
    private val ring = 10 * MINUTE_MS

    private fun entry(id: Long, action: DndAction, minute: Int = 22 * 60, days: Int = ClockLogic.ALL_DAYS, label: String = "Night") =
        Alarm(id, minute, days = days, label = label, dnd = action)

    @Test fun `a DND entry turns Do Not Disturb on at its time and never rings`() {
        val d = ClockData(alarms = listOf(entry(1, DndAction.ON)))
        val f = ClockLogic.fire(d, "alarm:1", at(2, 22, 0), madrid, ring)
        assertEquals(Effect.DND_ON, f.effect)
        assertEquals("Night", f.label)
        assertTrue(f.data.ringing.isEmpty(), "it never rings")
        assertTrue(f.data.alarms.single().enabled, "a repeating entry stays on")
    }

    @Test fun `a DND entry turns it off, and a one-off entry switches itself off after it acted`() {
        val d = ClockData(alarms = listOf(entry(2, DndAction.OFF, minute = 7 * 60, days = 0, label = "Morning")))
        val f = ClockLogic.fire(d, "alarm:2", at(3, 7, 0), madrid, ring)
        assertEquals(Effect.DND_OFF, f.effect)
        assertEquals("Morning", f.label)
        assertTrue(f.data.ringing.isEmpty())
        assertFalse(f.data.alarms.single().enabled)
    }

    @Test fun `a DND entry acts only on its repeat days and not before its time`() {
        val weekdays = ClockLogic.dayBit(DayOfWeek.MONDAY) or ClockLogic.dayBit(DayOfWeek.FRIDAY)
        val d = ClockData(alarms = listOf(entry(3, DndAction.ON, days = weekdays)))
        // 2026-10-03 is a Saturday: not one of its days
        assertEquals(Effect.NONE, ClockLogic.fire(d, "alarm:3", at(3, 22, 0), madrid, ring).effect)
        // Friday 2026-10-02, a minute early
        assertEquals(Effect.NONE, ClockLogic.fire(d, "alarm:3", at(2, 21, 59), madrid, ring).effect)
        assertEquals(Effect.DND_ON, ClockLogic.fire(d, "alarm:3", at(2, 22, 0), madrid, ring).effect)
    }

    @Test fun `a DND entry is not the next alarm, not an alarm clock and not the end of the sleep window`() {
        val dnd = entry(4, DndAction.ON, minute = 6 * 60)
        val wake = Alarm(5, 7 * 60, days = ClockLogic.ALL_DAYS, label = "Wake")
        val bed = Alarm(6, 23 * 60, days = ClockLogic.ALL_DAYS, quiet = true)
        val d = ClockData(alarms = listOf(dnd, wake, bed))
        val now = at(2, 12, 0)
        assertEquals(5L, ClockLogic.nextAlarm(d, now, madrid)!!.first.id)
        val plan = ClockLogic.plan(d, now, madrid, ring)
        assertFalse(plan.single { it.key == "alarm:4" }.clock, "its wakeup is no alarm clock")
        assertTrue(plan.single { it.key == "alarm:5" }.clock)
        val window = ClockLogic.sleepWindow(d, now, madrid)!!
        assertEquals(at(3, 7, 0), window.second)
        assertFalse(dnd.rings); assertTrue(wake.rings); assertFalse(bed.rings)
    }

    @Test fun `the DND action survives the store, and an alarm stored before #2054 is an ordinary alarm`() {
        for (a in DndAction.entries) {
            val back = ClockCodec.decode(ClockCodec.encode(ClockData(alarms = listOf(entry(1, a)), seq = 1))).alarms.single()
            assertEquals(a, back.dnd)
        }
        assertEquals(DndAction.NONE, ClockCodec.decode("""{"alarms":[{"id":1,"minute":0}]}""").alarms.single().dnd)
        assertEquals(DndAction.NONE, DndAction.of("maybe"))
        assertEquals(DndAction.NONE, DndAction.of(""))
        assertEquals(DndAction.ON, DndAction.of("on"))
        assertEquals(DndAction.OFF, DndAction.of("off"))
    }

    @Test fun `on sets the priority filter, off sets all, and nothing happens without the access`() {
        assertEquals(DndRule.FILTER_PRIORITY, DndRule.filterFor(DndAction.ON))
        assertEquals(DndRule.FILTER_ALL, DndRule.filterFor(DndAction.OFF))
        assertNull(DndRule.filterFor(DndAction.NONE))
        assertEquals(DndRule.Outcome.APPLIED, DndRule.outcome(DndAction.ON, granted = true))
        assertEquals(DndRule.Outcome.NO_ACCESS, DndRule.outcome(DndAction.ON, granted = false))
        assertEquals(DndRule.Outcome.NO_ACCESS, DndRule.outcome(DndAction.OFF, granted = false))
        assertEquals(DndRule.Outcome.NOTHING, DndRule.outcome(DndAction.NONE, granted = true))
        // the platform's numbers (NotificationManager.INTERRUPTION_FILTER_*, Policy.PRIORITY_CATEGORY_ALARMS)
        assertEquals(listOf(1, 2, 3, 4, 32), listOf(DndRule.FILTER_ALL, DndRule.FILTER_PRIORITY, DndRule.FILTER_NONE, DndRule.FILTER_ALARMS, DndRule.CATEGORY_ALARMS))
    }

    @Test fun `a ringing alarm still rings while Do Not Disturb is on`() {
        // whatever the user's policy allowed before, turning it on lets alarms through and removes nothing
        for (before in listOf(0, 1, 2, 4, 8, 16, 64, 1 or 4 or 64, DndRule.CATEGORY_ALARMS)) {
            val after = DndRule.categoriesAfter(DndAction.ON, before)
            assertTrue(DndRule.alarmsRing(DndRule.filterFor(DndAction.ON)!!, after), "alarms ring under DND on (policy $before)")
            assertEquals(before, after and before, "nothing the user allowed is removed")
        }
        assertEquals(5, DndRule.categoriesAfter(DndAction.OFF, 5))
        assertTrue(DndRule.alarmsRing(DndRule.FILTER_ALL, 0))
        assertTrue(DndRule.alarmsRing(DndRule.FILTER_ALARMS, 0))
        assertFalse(DndRule.alarmsRing(DndRule.FILTER_PRIORITY, 0))
        assertFalse(DndRule.alarmsRing(DndRule.FILTER_NONE, DndRule.CATEGORY_ALARMS))
        // and the alarm itself fires as a ring, DND or not: the ring path never reads Do Not Disturb
        val d = ClockData(alarms = listOf(entry(1, DndAction.ON, minute = 22 * 60), Alarm(2, 22 * 60, days = ClockLogic.ALL_DAYS, label = "Pills")))
        val on = ClockLogic.fire(d, "alarm:1", at(2, 22, 0), madrid, ring)
        val f = ClockLogic.fire(on.data, "alarm:2", at(2, 22, 0), madrid, ring)
        assertEquals(Effect.RING, f.effect)
        assertEquals(listOf("alarm:2"), f.data.ringing.map { it.key })
    }

    // ── #2054 (5) titles ────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `an alarm's title is kept in the store and carried by its ring and its report`() {
        val a = Alarm(7, 6 * 60 + 30, days = ClockLogic.ALL_DAYS, label = "Gym · bag ready")
        val json = ClockCodec.encode(ClockData(alarms = listOf(a), seq = 7))
        assertEquals("Gym · bag ready", JSONObject(json).getJSONArray("alarms").getJSONObject(0).getString("label"))
        val back = ClockCodec.decode(json)
        assertEquals("Gym · bag ready", back.alarms.single().label)
        val f = ClockLogic.fire(back, "alarm:7", at(2, 6, 30), madrid, ring)
        assertEquals(Effect.RING, f.effect)
        assertEquals("Gym · bag ready", f.label)
        assertEquals("Gym · bag ready", f.data.ringing.single().label)
        val r = RingReport(at = 1, key = "alarm:7", label = f.data.ringing.single().label)
        assertEquals("Gym · bag ready", RingReport.fromJson(JSONObject(r.toJson().toString())).label)
    }
}
