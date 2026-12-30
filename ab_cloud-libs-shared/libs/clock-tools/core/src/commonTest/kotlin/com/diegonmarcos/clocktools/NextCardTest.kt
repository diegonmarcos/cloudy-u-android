package com.diegonmarcos.clocktools

import com.diegonmarcos.clocktools.ClockLogic.Effect
import com.diegonmarcos.clocktools.ClockLogic.MINUTE_MS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * #2055 the persistent next-alarm card on a fake clock: shown while any alarm or Do Not Disturb entry is on and hidden when
 * none is, the soonest entry's title / time / day / mode, and Skip next (a repeating entry moves to the one after, a one-off
 * switches off, a pending snooze is dropped, the skip survives the store and a stale wakeup does not ring). Planted mutants
 * (test-clock-1970.yml jvm job, next-* / skip-*) must each turn this suite red.
 */
class NextCardTest {
    private val madrid = TimeZone.of("Europe/Madrid")
    /** 2026-10-02 is a Friday. */
    private fun at(d: Int, h: Int, mi: Int) = LocalDateTime(2026, 10, d, h, mi).toInstant(madrid).toEpochMilliseconds()
    private val now = at(2, 20, 0)
    private val ring = 10 * MINUTE_MS

    private fun alarm(id: Long, minute: Int, days: Int = ClockLogic.ALL_DAYS, label: String = "", enabled: Boolean = true,
                      mode: AlarmMode = AlarmMode.SOUND, dnd: DndAction = DndAction.NONE, quiet: Boolean = false) =
        Alarm(id, minute, days = days, label = label, enabled = enabled, mode = mode, dnd = dnd, quiet = quiet)

    // ── shown / hidden ──────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the card shows while an alarm is on and hides when every alarm is switched off`() {
        assertFalse(NextCard.shown(ClockData()), "no alarm at all")
        val on = ClockData(alarms = listOf(alarm(1, 7 * 60, label = "Gym")))
        assertTrue(NextCard.shown(on))
        val off = on.copy(alarms = on.alarms.map { it.copy(enabled = false) })
        assertFalse(NextCard.shown(off), "switched off")
        assertNull(NextCard.of(off, now, madrid))
        // switched back on: shown again
        assertTrue(NextCard.shown(off.copy(alarms = off.alarms.map { it.copy(enabled = true) })))
    }

    @Test fun `a Do Not Disturb entry alone keeps the card, the bedtime reminder alone does not`() {
        val dnd = ClockData(alarms = listOf(alarm(2, 22 * 60, label = "Night", dnd = DndAction.ON)))
        assertTrue(NextCard.shown(dnd))
        val n = NextCard.of(dnd, now, madrid)!!
        assertEquals(NextCard.KIND_DND_ON, n.kind)
        assertEquals("Night", n.title)
        val bed = ClockData(alarms = listOf(alarm(3, 23 * 60, quiet = true)))
        assertFalse(NextCard.shown(bed))
        assertNull(NextCard.of(bed, now, madrid))
        // a disabled entry next to an enabled one is not counted
        val mix = ClockData(alarms = listOf(alarm(4, 21 * 60, enabled = false), alarm(5, 6 * 60, dnd = DndAction.OFF)))
        assertEquals(5L, NextCard.of(mix, now, madrid)!!.id)
        assertEquals(NextCard.KIND_DND_OFF, NextCard.of(mix, now, madrid)!!.kind)
    }

    // ── the text ────────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the card shows the soonest entry with its title, time, day, mode and time left`() {
        val d = ClockData(alarms = listOf(
            alarm(1, 7 * 60, label = "Gym", mode = AlarmMode.HYBRID),
            alarm(2, 22 * 60, label = "Night", dnd = DndAction.ON),
            alarm(3, 21 * 60, label = "Off", enabled = false),
            alarm(4, 20 * 60 + 30, label = "Pills", quiet = true),
        ))
        val n = NextCard.of(d, now, madrid)!!
        // 22:00 today is sooner than 07:00 tomorrow; the disabled 21:00 and the bedtime 20:30 are not counted
        assertEquals(2L, n.id)
        assertEquals(22 * 60, n.minuteOfDay)
        assertEquals(at(2, 22, 0), n.at)
        assertEquals(2 * 60 * MINUTE_MS, n.leftMs)
        assertEquals(0L, NextCard.dayOffset(n, now, madrid))
        // after 22:00 the next one is tomorrow's Gym (Hybrid)
        val later = at(2, 22, 30)
        val m = NextCard.of(d, later, madrid)!!
        assertEquals("Gym", m.title)
        assertEquals(AlarmMode.HYBRID.id, m.kind)
        assertEquals(7 * 60, m.minuteOfDay)
        assertEquals(LocalDate(2026, 10, 3).toEpochDays(), m.epochDay)
        assertEquals(1L, NextCard.dayOffset(m, later, madrid))
        assertEquals(at(3, 7, 0) - later, m.leftMs)
    }

    @Test fun `two entries at the same moment show the lower id, every mode keeps its own id`() {
        val d = ClockData(alarms = listOf(alarm(9, 7 * 60, label = "B", mode = AlarmMode.VIBRATION), alarm(4, 7 * 60, label = "A")))
        assertEquals(4L, NextCard.of(d, now, madrid)!!.id)
        for (mo in AlarmMode.entries) assertEquals(mo.id, NextCard.kind(alarm(1, 0, mode = mo)))
        assertEquals(NextCard.KIND_DND_ON, NextCard.kind(alarm(1, 0, dnd = DndAction.ON)))
        assertEquals(NextCard.KIND_DND_OFF, NextCard.kind(alarm(1, 0, dnd = DndAction.OFF)))
    }

    @Test fun `the card has its own quiet channel, never the ringing one`() {
        assertEquals("clock_next", NextCard.CHANNEL)
        assertNotEquals(AlarmAlert.CHANNEL, NextCard.CHANNEL)
        assertNotEquals(AlarmAlert.CHANNEL_SNOOZED, NextCard.CHANNEL)
        assertFalse(NextCard.CHANNEL in AlarmAlert.OLD_CHANNELS)
    }

    // ── Skip next ───────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `Skip next on a repeating alarm moves it to the one after, and again to the next`() {
        val d = ClockData(alarms = listOf(alarm(1, 7 * 60, label = "Gym")))
        val s1 = NextCard.skip(d, 1, now, madrid)
        assertTrue(s1.alarms.single().enabled)
        assertEquals(at(3, 7, 0), s1.alarms.single().skipUntil)
        assertEquals(at(4, 7, 0), NextCard.of(s1, now, madrid)!!.at)
        assertEquals(at(4, 7, 0), ClockLogic.nextAlarm(s1, now, madrid)!!.second)
        // the wakeup is planned for the one after
        assertEquals(at(4, 7, 0), ClockLogic.plan(s1, now, madrid, ring).single { it.key == "alarm:1" }.at)
        val s2 = NextCard.skip(s1, 1, now, madrid)
        assertEquals(at(5, 7, 0), NextCard.of(s2, now, madrid)!!.at)
        // other alarms are untouched
        val two = ClockData(alarms = listOf(alarm(1, 7 * 60), alarm(2, 8 * 60)))
        assertEquals(0L, NextCard.skip(two, 1, now, madrid).alarms.single { it.id == 2L }.skipUntil)
    }

    @Test fun `a skipped ring does not ring from a stale wakeup, the one after does`() {
        val s = NextCard.skip(ClockData(alarms = listOf(alarm(1, 7 * 60))), 1, now, madrid)
        assertEquals(Effect.NONE, ClockLogic.fire(s, "alarm:1", at(3, 7, 0), madrid, ring).effect)
        assertEquals(Effect.RING, ClockLogic.fire(s, "alarm:1", at(4, 7, 0), madrid, ring).effect)
    }

    @Test fun `Skip next on a one-off alarm switches it off and the card goes`() {
        val d = ClockData(alarms = listOf(alarm(1, 7 * 60, days = 0, label = "Once")))
        val s = NextCard.skip(d, 1, now, madrid)
        assertFalse(s.alarms.single().enabled)
        assertFalse(NextCard.shown(s))
    }

    @Test fun `Skip next on a snoozed alarm drops the snooze, the next day stays`() {
        val snoozed = alarm(1, 7 * 60).copy(snoozedUntil = now + 5 * MINUTE_MS, snoozeCount = 1)
        val s = NextCard.skip(ClockData(alarms = listOf(snoozed)), 1, now, madrid)
        val a = s.alarms.single()
        assertEquals(0L, a.snoozedUntil)
        assertEquals(0, a.snoozeCount)
        assertEquals(0L, a.skipUntil)
        assertEquals(at(3, 7, 0), NextCard.of(s, now, madrid)!!.at)
    }

    @Test fun `the skip survives the store, an old store skips nothing`() {
        val s = NextCard.skip(ClockData(alarms = listOf(alarm(1, 7 * 60))), 1, now, madrid)
        val json = ClockCodec.encode(s)
        assertEquals(at(3, 7, 0), JSONObject(json).getJSONArray("alarms").getJSONObject(0).getLong("skip_until"))
        assertEquals(at(3, 7, 0), ClockCodec.decode(json).alarms.single().skipUntil)
        val old = """{"alarms":[{"id":1,"minute":420,"days":127,"enabled":true}],"seq":1}"""
        assertEquals(0L, ClockCodec.decode(old).alarms.single().skipUntil)
        // a skip in the past changes nothing
        val past = alarm(1, 7 * 60).copy(skipUntil = at(1, 7, 0))
        assertEquals(at(3, 7, 0), ClockLogic.alarmAt(past, now, madrid))
    }
}
