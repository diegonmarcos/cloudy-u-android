package com.diegonmarcos.clocktools

import com.diegonmarcos.clocktools.ClockLogic.Effect
import com.diegonmarcos.clocktools.ClockLogic.MINUTE_MS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * #2056 on a fake clock: a Do Not Disturb entry is a time range (on at its start, off at its end, over midnight, a one-off
 * range still ends, the end kept in the store and planned as its own wakeup, wall-clock across a DST change), #2054 single-time
 * entries migrate to ranges, the next-alarm card shows a running range's end, every alarm has a title ("Alarm 07:30" by
 * default, required, following the time wheels while it is the default), the mode switch rows keep exactly one on, and the ring
 * report's first look (the card missing, posted again, the ring screen started directly). Planted mutants (test-clock-1970.yml
 * jvm job, range-* / migrate-* / next-range-* / title-* / toggle-* / look-*) must each turn this suite red.
 */
class Clock2056Test {
    private val madrid = TimeZone.of("Europe/Madrid")
    private fun at(d: Int, h: Int, mi: Int) = LocalDateTime(2026, 10, d, h, mi).toInstant(madrid).toEpochMilliseconds()
    private val ring = 10 * MINUTE_MS

    private fun range(id: Long, start: Int = 22 * 60, end: Int = 7 * 60, days: Int = ClockLogic.ALL_DAYS, label: String = "Night") =
        Alarm(id, start, days = days, label = label, vibrate = false, dnd = DndAction.ON, dndEnd = end)

    // ── the range ───────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `a range's length runs over midnight and an end equal to its start is a whole day`() {
        assertEquals(9 * 60, DndRange.minutes(22 * 60, 7 * 60))
        assertEquals(8 * 60, DndRange.minutes(9 * 60, 17 * 60))
        assertEquals(24 * 60, DndRange.minutes(7 * 60, 7 * 60))
        assertTrue(DndRange.isRange(range(1)))
        assertFalse(DndRange.isRange(Alarm(1, 0, dnd = DndAction.ON)))
        assertFalse(DndRange.isRange(Alarm(1, 0, dnd = DndAction.OFF, dndEnd = 60)))
        assertFalse(DndRange.isRange(Alarm(1, 0)))
    }

    @Test fun `the start turns Do Not Disturb on and keeps its end, which is planned and turns it off once`() {
        val d = ClockData(alarms = listOf(range(1)), seq = 1)
        val on = ClockLogic.fire(d, "alarm:1", at(2, 22, 0), madrid, ring)
        assertEquals(Effect.DND_ON, on.effect)
        assertTrue(on.data.ringing.isEmpty(), "a range never rings")
        val kept = on.data.alarms.single()
        assertEquals(at(3, 7, 0), kept.dndOffAt, "the end is the next morning")
        assertTrue(kept.enabled, "a repeating range stays on")
        val plan = ClockLogic.plan(on.data, at(2, 22, 0), madrid, ring)
        val end = plan.single { it.key == DndRange.key(1) }
        assertEquals(at(3, 7, 0), end.at)
        assertFalse(end.clock, "the end is an exact wakeup, not an alarm clock")
        assertEquals(Effect.NONE, ClockLogic.fire(on.data, DndRange.key(1), at(3, 6, 0), madrid, ring).effect)
        val off = ClockLogic.fire(on.data, DndRange.key(1), at(3, 7, 0), madrid, ring)
        assertEquals(Effect.DND_OFF, off.effect)
        assertEquals("Night", off.label)
        assertEquals(0L, off.data.alarms.single().dndOffAt)
        assertTrue(ClockLogic.plan(off.data, at(3, 7, 0), madrid, ring).none { it.key == DndRange.key(1) })
        assertEquals(Effect.NONE, ClockLogic.fire(off.data, DndRange.key(1), at(3, 7, 1), madrid, ring).effect, "a second delivery changes nothing")
    }

    @Test fun `a one-off range switches off at its start and still ends`() {
        val d = ClockData(alarms = listOf(range(2, start = 13 * 60, end = 15 * 60, days = 0)), seq = 2)
        val on = ClockLogic.fire(d, "alarm:2", at(2, 13, 0), madrid, ring)
        assertEquals(Effect.DND_ON, on.effect)
        assertFalse(on.data.alarms.single().enabled)
        assertEquals(at(2, 15, 0), ClockLogic.plan(on.data, at(2, 13, 0), madrid, ring).single { it.key == DndRange.key(2) }.at)
        assertEquals(Effect.DND_OFF, ClockLogic.fire(on.data, DndRange.key(2), at(2, 15, 0), madrid, ring).effect)
    }

    @Test fun `the end is wall-clock time across a DST change`() {
        // 25 Oct 2026: Madrid goes back an hour at 03:00; 22:00 to 07:00 is ten real hours that night
        val on = ClockLogic.fire(ClockData(alarms = listOf(range(3)), seq = 3), "alarm:3", at(24, 22, 0), madrid, ring)
        assertEquals(at(25, 7, 0), on.data.alarms.single().dndOffAt)
        assertEquals(10 * 60 * MINUTE_MS, at(25, 7, 0) - at(24, 22, 0))
    }

    @Test fun `a range and its pending end survive the store`() {
        val a = range(4).copy(dndOffAt = at(3, 7, 0))
        val json = ClockCodec.encode(ClockData(alarms = listOf(a), seq = 4))
        val o = JSONObject(json).getJSONArray("alarms").getJSONObject(0)
        assertEquals(7 * 60, o.getInt("dnd_end"))
        assertEquals(at(3, 7, 0), o.getLong("dnd_off_at"))
        assertEquals(a, ClockCodec.decode(json).alarms.single())
        val plain = Alarm(5, 7 * 60, label = "Wake")
        assertEquals(plain, ClockCodec.decode(ClockCodec.encode(ClockData(alarms = listOf(plain), seq = 5))).alarms.single(), "an ordinary alarm has no range")
    }

    // ── #2054 entries migrate ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `an ON entry takes the matching OFF entry as its end and the OFF entry is folded in`() {
        val on = Alarm(1, 22 * 60, days = ClockLogic.ALL_DAYS, dnd = DndAction.ON)
        val off = Alarm(2, 6 * 60 + 30, days = ClockLogic.ALL_DAYS, label = "Morning", dnd = DndAction.OFF)
        val out = DndRange.migrate(listOf(on, off, Alarm(3, 7 * 60, label = "Wake")))
        assertEquals(listOf(1L, 3L), out.map { it.id })
        assertEquals(6 * 60 + 30, out[0].dndEnd)
        assertEquals("Morning", out[0].label, "a blank title takes the OFF entry's")
        assertEquals(-1, out[1].dndEnd)
    }

    @Test fun `the OFF entry on the same days is preferred, an ON entry with none left gets the default end, a lone OFF stays`() {
        val weekdays = ClockLogic.ALL_DAYS and 0b0011111
        val a = Alarm(1, 22 * 60, days = ClockLogic.ALL_DAYS, label = "Every night", dnd = DndAction.ON)
        val b = Alarm(2, 23 * 60, days = weekdays, label = "Weeknights", dnd = DndAction.ON)
        val offWeek = Alarm(3, 6 * 60, days = weekdays, dnd = DndAction.OFF)
        val out = DndRange.migrate(listOf(a, b, offWeek))
        assertEquals(listOf(1L, 2L), out.map { it.id })
        assertEquals(DndRange.DEFAULT_END, out[0].dndEnd, "no OFF entry left for it: the default")
        assertEquals(7 * 60, DndRange.DEFAULT_END)
        assertEquals(6 * 60, out[1].dndEnd, "the same days' OFF entry")
        val lone = Alarm(9, 8 * 60, dnd = DndAction.OFF)
        assertEquals(listOf(lone), DndRange.migrate(listOf(lone)))
    }

    @Test fun `a store written before #2056 is migrated when read`() {
        val old = """{"alarms":[{"id":1,"minute":1320,"days":127,"dnd":"on","label":"Night"},{"id":2,"minute":420,"days":127,"dnd":"off"}],"seq":2}"""
        val d = ClockCodec.decode(old)
        assertEquals(1, d.alarms.size)
        assertEquals(7 * 60, d.alarms.single().dndEnd)
        assertTrue(DndRange.isRange(d.alarms.single()))
    }

    // ── the next-alarm card ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `while a range runs the card shows its end, also for a one-off range that switched off`() {
        val running = range(1, days = 0).copy(enabled = false, dndOffAt = at(3, 7, 0))
        val d = ClockData(alarms = listOf(running), seq = 1)
        assertTrue(NextCard.shown(d))
        val n = NextCard.of(d, at(2, 23, 0), madrid)!!
        assertEquals(at(3, 7, 0), n.at)
        assertEquals(NextCard.KIND_DND_OFF, n.kind)
        assertEquals(7 * 60, n.minuteOfDay)
        val repeating = range(2).copy(dndOffAt = at(3, 7, 0))
        val r = NextCard.of(ClockData(alarms = listOf(repeating), seq = 2), at(2, 23, 0), madrid)!!
        assertEquals(NextCard.KIND_DND_OFF, r.kind, "the end comes before the next start")
        val idle = NextCard.of(ClockData(alarms = listOf(range(2)), seq = 2), at(2, 12, 0), madrid)!!
        assertEquals(NextCard.KIND_DND_ON, idle.kind)
        assertEquals(at(2, 22, 0), idle.at)
    }

    // ── titles ──────────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `every alarm has a title, the default is the word and its time, and a blank one cannot be saved`() {
        assertEquals("Alarm 07:30", AlarmTitle.default("Alarm", 7 * 60 + 30))
        assertEquals("Alarma 06:05", AlarmTitle.default("Alarma", 6 * 60 + 5))
        assertEquals("Alarm 07:30", AlarmTitle.of(Alarm(1, 7 * 60 + 30), "Alarm"))
        assertEquals("Gym", AlarmTitle.of(Alarm(1, 7 * 60 + 30, label = " Gym "), "Alarm"))
        assertFalse(AlarmTitle.valid(""))
        assertFalse(AlarmTitle.valid("   "))
        assertTrue(AlarmTitle.valid("Gym"))
    }

    @Test fun `the default title follows the wheels and a typed one is kept`() {
        assertEquals("Alarm 08:00", AlarmTitle.follow("Alarm 07:30", "Alarm", 7 * 60 + 30, 8 * 60))
        assertEquals("Alarm 08:00", AlarmTitle.follow("", "Alarm", 7 * 60 + 30, 8 * 60))
        assertEquals("Gym", AlarmTitle.follow("Gym", "Alarm", 7 * 60 + 30, 8 * 60))
        assertEquals("Alarm 06:00", AlarmTitle.follow("Alarm 06:00", "Alarm", 7 * 60 + 30, 8 * 60))
    }

    // ── the mode switch rows ────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the mode rows keep exactly one on`() {
        for (current in AlarmMode.entries) for (row in AlarmMode.entries) {
            assertEquals(row, AlarmMode.toggled(current, row, true), "switching $row on")
            assertEquals(current, AlarmMode.toggled(current, row, false), "switching $row off leaves $current")
        }
    }

    // ── the ring report's first look ────────────────────────────────────────────────────────────────────────────────────

    private val phone = RingReport(at = 1, key = "alarm:1", notificationsEnabled = true, channelImportance = 4, canFullScreen = true,
        fullScreenAttached = true, screenOn = false, locked = true, checked = true)

    @Test fun `the phone's ring is NOT_POSTED, a ring saved by posting the card again says so, a clean ring is OK`() {
        assertEquals(RingReport.Step.NOT_POSTED, phone.copy(posted = false, firstPosted = false).step())
        assertEquals(RingReport.Step.NOT_POSTED, phone.copy(posted = false, reposted = true).step())
        assertEquals(RingReport.Step.CARD_REPOSTED, phone.copy(posted = true, firstPosted = false, reposted = true, activityLaunched = true).step())
        assertEquals(RingReport.Step.RING_SCREEN_NOT_OPENED, phone.copy(posted = true, reposted = true).step())
        assertEquals(RingReport.Step.OK, phone.copy(posted = true, activityLaunched = true).step())
    }

    @Test fun `the card is posted again only when the look missed it and the app may post`() {
        assertTrue(RingReport.repostNeeded(firstLook = false, notificationsEnabled = true, channelImportance = 4))
        assertTrue(RingReport.repostNeeded(firstLook = false, notificationsEnabled = true, channelImportance = 2))
        assertFalse(RingReport.repostNeeded(firstLook = true, notificationsEnabled = true, channelImportance = 4))
        assertFalse(RingReport.repostNeeded(firstLook = false, notificationsEnabled = false, channelImportance = 4))
        assertFalse(RingReport.repostNeeded(firstLook = false, notificationsEnabled = true, channelImportance = 0))
        assertTrue(RingReport.startAfterLook(firstLook = false, fullScreenAttached = true, launched = false))
        assertFalse(RingReport.startAfterLook(firstLook = true, fullScreenAttached = true, launched = false))
        assertFalse(RingReport.startAfterLook(firstLook = false, fullScreenAttached = false, launched = false))
        assertFalse(RingReport.startAfterLook(firstLook = false, fullScreenAttached = true, launched = true))
        assertTrue(RingReport.CHECK_FIRST_MS in 1..2_999)
    }

    @Test fun `the look's fields survive the log line, and a report from before #2056 reads as nothing was missing`() {
        val r = phone.copy(posted = true, firstPosted = false, reposted = true, listed = "768/-/clock_running/fgs+ongoing; 768/clock_ring_card/clock_alarm_v2/fsi+ring",
            zen = 2, foreground = false, turnScreenOn = false, screenWoke = true)
        val back = RingReport.fromJson(JSONObject(r.toJson().toString()))
        assertEquals(r, back)
        val old = RingReport.fromJson(JSONObject("""{"at":1,"key":"alarm:1","posted":false,"checked":true}"""))
        assertTrue(old.firstPosted); assertFalse(old.reposted); assertTrue(old.turnScreenOn); assertTrue(old.foreground)
        assertEquals("", old.listed); assertEquals(0, old.zen)
        assertNull(RingReport.decode("not json").firstOrNull())
    }
}
