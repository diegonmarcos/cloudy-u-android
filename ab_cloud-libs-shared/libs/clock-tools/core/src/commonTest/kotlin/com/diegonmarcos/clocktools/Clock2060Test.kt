package com.diegonmarcos.clocktools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * #2060 the next-alarm card stays in the notification centre: a swipe (Android 14+ lets one remove an ongoing card) and a new
 * process that finds it gone put it back while an alarm or DND entry is on ([NextCard.restores]), never when none is; each
 * put-back is counted by reason and survives the store ([NextCard.Guard]). Planted mutants (test-clock-1970.yml jvm job,
 * guard-* / restore-*) must each turn this suite red.
 */
class Clock2060Test {
    private val madrid = TimeZone.of("Europe/Madrid")
    private val now = LocalDateTime(2026, 12, 9, 20, 0).toInstant(madrid).toEpochMilliseconds()

    private fun on(id: Long, minute: Int) = Alarm(id, minute, days = ClockLogic.ALL_DAYS, label = "Gym")

    @Test fun `a put-back shows the card while an alarm is on and never when none is`() {
        assertTrue(NextCard.restores(ClockData(alarms = listOf(on(1, 7 * 60))), now, madrid), "an alarm on")
        assertTrue(NextCard.restores(ClockData(alarms = listOf(on(2, 22 * 60).copy(dnd = DndAction.ON))), now, madrid), "a DND entry on")
        assertFalse(NextCard.restores(ClockData(), now, madrid), "nothing at all")
        assertFalse(NextCard.restores(ClockData(alarms = listOf(on(1, 7 * 60).copy(enabled = false))), now, madrid), "switched off")
        assertFalse(NextCard.restores(ClockData(alarms = listOf(on(3, 23 * 60).copy(quiet = true))), now, madrid), "the bedtime reminder alone")
    }

    @Test fun `a swipe and a restart are counted apart with the last time and reason`() {
        val g0 = NextCard.Guard()
        assertEquals(0, g0.dismissed); assertEquals(0, g0.restarts); assertEquals(0L, g0.lastAt); assertEquals("", g0.lastReason)
        val g1 = g0.after(NextCard.Restore.DISMISSED, now)
        assertEquals(1, g1.dismissed); assertEquals(0, g1.restarts)
        assertEquals(now, g1.lastAt); assertEquals("dismissed", g1.lastReason)
        val g2 = g1.after(NextCard.Restore.DISMISSED, now + 1).after(NextCard.Restore.PROCESS_START, now + 2)
        assertEquals(2, g2.dismissed); assertEquals(1, g2.restarts)
        assertEquals(now + 2, g2.lastAt); assertEquals("process_start", g2.lastReason)
    }

    @Test fun `the record survives the store and a broken one starts at zero`() {
        val g = NextCard.Guard(3, 2, now, "dismissed")
        assertEquals(g, NextCard.Guard.decode(g.encode()))
        assertEquals(NextCard.Guard(), NextCard.Guard.decode(null))
        assertEquals(NextCard.Guard(), NextCard.Guard.decode("{not json"))
    }

    @Test fun `the reasons and the repost button keep their ids`() {
        assertEquals("next_repost", NextCard.OP_REPOST)
        assertEquals(NextCard.Restore.DISMISSED, NextCard.Restore.of("dismissed"))
        assertEquals(NextCard.Restore.PROCESS_START, NextCard.Restore.of("process_start"))
        assertNull(NextCard.Restore.of("other"))
        assertFalse(NextCard.OP_REPOST == NextCard.OP_SKIP, "the repost is never the Skip next button")
    }
}
