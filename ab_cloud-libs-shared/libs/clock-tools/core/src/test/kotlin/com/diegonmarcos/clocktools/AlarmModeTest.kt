package com.diegonmarcos.clocktools

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2054 the alarm modes (Sound, Vibration, Hybrid), the sound's fade-in (3b) and the Clock's top subpage bar order, on a fake
 * clock: every moment is a number handed in, so each sequence is deterministic. Planted mutants (test-clock-1970.yml jvm job,
 * mode-* / ramp-* / bar-*) must each turn this suite red.
 */
class AlarmModeTest {
    private val t0 = 1_800_000_000_000L
    private val sec = 1_000L

    private fun alarm(mode: AlarmMode, vibrate: Boolean = true, sound: String = "", volume: Int = 100) =
        Alarm(id = 3, minuteOfDay = 7 * 60, vibrate = vibrate, sound = sound, mode = mode, volume = volume)

    // ── stored form ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `an alarm stored before the modes loads as Sound at the full level`() {
        val old = """{"alarms":[{"id":1,"minute":420,"days":0,"enabled":true,"label":"Old","vibrate":false,"sound":""}],"seq":1}"""
        val a = ClockCodec.decode(old).alarms.single()
        assertEquals(AlarmMode.SOUND, a.mode)
        assertEquals(100, a.volume)
        assertEquals(AlarmMode.SOUND, Alarm(1, 0).mode)
        assertEquals(AlarmMode.SOUND, AlarmMode.of(null))
        assertEquals(AlarmMode.SOUND, AlarmMode.of("loud"))
    }

    @Test fun `every mode and the maximum survive the store (backup and export carry the same JSON)`() {
        for (m in AlarmMode.entries) {
            val d = ClockData(alarms = listOf(alarm(m, volume = 40)), seq = 3)
            val json = ClockCodec.encode(d)
            assertEquals(m.id, JSONObject(json).getJSONArray("alarms").getJSONObject(0).getString("mode"))
            val back = ClockCodec.decode(json).alarms.single()
            assertEquals(m, back.mode)
            assertEquals(40, back.volume)
            assertEquals(m, AlarmMode.of(m.id))
        }
        assertEquals(listOf("sound", "vibration", "hybrid"), AlarmMode.entries.map { it.id })
    }

    @Test fun `a stored maximum is kept in range`() {
        assertEquals(RingPlan.VOLUME_MIN, RingPlan.volumeOf(0))
        assertEquals(100, RingPlan.volumeOf(250))
        assertEquals(55, RingPlan.volumeOf(55))
        assertEquals(10, ClockCodec.decode("""{"alarms":[{"id":1,"minute":0,"volume":-5}]}""").alarms.single().volume)
    }

    // ── each mode's ring sequence ───────────────────────────────────────────────────────────────────────────────────────

    @Test fun `Sound plays at once, vibrating only with the alarm's switch`() {
        val on = RingPlan.at(alarm(AlarmMode.SOUND, vibrate = true), t0, t0)
        assertTrue(on.sound); assertTrue(on.vibrate)
        val off = RingPlan.at(alarm(AlarmMode.SOUND, vibrate = false), t0, t0 + 5 * sec)
        assertTrue(off.sound); assertFalse(off.vibrate)
        assertEquals(t0, RingPlan.soundStartsAt(AlarmMode.SOUND, false, t0))
        // a silent ringtone has no sound phase in any mode
        assertNull(RingPlan.soundStartsAt(AlarmMode.SOUND, true, t0))
        assertFalse(RingPlan.at(alarm(AlarmMode.SOUND, sound = Alarm.SILENT), t0, t0 + 90 * sec).sound)
    }

    @Test fun `Vibration vibrates only, never a sound, even with the vibration switch off`() {
        val a = alarm(AlarmMode.VIBRATION, vibrate = false)
        for (s in listOf(0L, 1, 59, 60, 61, 300, 600)) {
            val o = RingPlan.at(a, t0, t0 + s * sec)
            assertTrue("vibrates at $s s", o.vibrate)
            assertFalse("no sound at $s s", o.sound)
            assertEquals(0f, o.level)
        }
        assertNull(RingPlan.soundStartsAt(AlarmMode.VIBRATION, false, t0))
        assertNull(RingPlan.nextChange(AlarmMode.VIBRATION, false, t0, t0))
    }

    @Test fun `Hybrid vibrates for exactly 60 s, then the sound joins and the vibration goes on`() {
        val a = alarm(AlarmMode.HYBRID, vibrate = false)
        val before = RingPlan.at(a, t0, t0 + 60 * sec - 1)
        assertTrue(before.vibrate); assertFalse(before.sound); assertEquals(0f, before.level)
        val at = RingPlan.at(a, t0, t0 + 60 * sec)
        assertTrue(at.vibrate); assertTrue(at.sound)
        val later = RingPlan.at(a, t0, t0 + 5 * 60 * sec)
        assertTrue(later.vibrate); assertTrue(later.sound)
        assertEquals(t0 + RingPlan.HYBRID_ESCALATE_MS, RingPlan.soundStartsAt(AlarmMode.HYBRID, false, t0))
        assertEquals(60_000L, RingPlan.HYBRID_ESCALATE_MS)
        // the service is told to come back at the escalation
        assertEquals(t0 + 60 * sec, RingPlan.nextChange(AlarmMode.HYBRID, false, t0, t0 + 10 * sec))
    }

    @Test fun `a Hybrid ring stopped or snoozed before 60 s never plays a sound`() {
        for (stopAt in listOf(1L, 30, 59)) {
            val run = RingRun(alarm(AlarmMode.HYBRID), t0)
            var t = t0
            while (t < t0 + stopAt * sec) { assertFalse(run.tick(t).sound); t += RingPlan.STEP_MS }
            run.stop(t)
            assertTrue(run.stopped)
            for (s in 0L..180L step 5) {
                val o = run.tick(t + s * sec)
                assertFalse("no sound ${s}s after a stop at ${stopAt}s", o.sound)
                assertFalse(o.vibrate)
            }
            assertEquals(0L, run.soundAt)
            assertNull(run.next(t0 + 120 * sec))
        }
    }

    @Test fun `a Hybrid ring that runs on records when its sound started`() {
        val run = RingRun(alarm(AlarmMode.HYBRID), t0)
        var t = t0
        while (t <= t0 + 70 * sec) { run.tick(t); t = run.next(t) ?: break }
        assertEquals(t0 + 60 * sec, run.soundAt)
        val sound = RingRun(alarm(AlarmMode.SOUND), t0)
        sound.tick(t0)
        assertEquals(t0, sound.soundAt)
        sound.tick(t0 + 5 * sec)
        assertEquals(t0, sound.soundAt)
    }

    // ── #2054 (3b) the fade-in ──────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the sound starts low, rises monotonically and ends exactly at the alarm's maximum`() {
        for (max in listOf(100, 70, 35, 10)) {
            val top = max / 100f
            val run = RingRun(alarm(AlarmMode.SOUND, volume = max), t0)
            val first = run.tick(t0)
            assertTrue("starts low ($max)", first.level > 0f && first.level <= top * 0.1f)
            var last = first.level
            var t = t0
            var steps = 0
            while (true) {
                t = run.next(t) ?: break
                val o = run.tick(t)
                assertTrue("never down ($max at ${t - t0})", o.level >= last)
                assertTrue("never above the maximum ($max)", o.level <= top)
                if (t - t0 < RingPlan.RAMP_MS) assertTrue("still below the maximum mid-ramp", o.level < top)
                last = o.level; steps++
            }
            assertTrue("rises in steps", steps >= (RingPlan.RAMP_MS / RingPlan.STEP_MS).toInt())
            assertEquals(top, last, 0f)
            assertEquals(top, RingPlan.ramp(max, RingPlan.RAMP_MS), 0f)
            assertEquals(top, RingPlan.ramp(max, 10 * RingPlan.RAMP_MS), 0f)
            assertTrue(RingPlan.ramp(max, RingPlan.RAMP_MS / 2) > RingPlan.ramp(max, RingPlan.RAMP_MS / 4))
        }
        assertEquals(0f, RingPlan.ramp(100, -1))
        assertEquals(RingPlan.RAMP_START, RingPlan.ramp(100, 0), 1e-6f)
    }

    @Test fun `Hybrid's sound phase fades in from its own start`() {
        val a = alarm(AlarmMode.HYBRID, volume = 80)
        val start = t0 + RingPlan.HYBRID_ESCALATE_MS
        assertEquals(RingPlan.ramp(80, 0), RingPlan.at(a, t0, start).level, 0f)
        assertEquals(RingPlan.ramp(80, 10 * sec), RingPlan.at(a, t0, start + 10 * sec).level, 0f)
        assertEquals(0.8f, RingPlan.at(a, t0, start + RingPlan.RAMP_MS).level, 0f)
        assertEquals(start + 10 * sec + RingPlan.STEP_MS, RingPlan.nextChange(AlarmMode.HYBRID, false, t0, start + 10 * sec))
        assertNull(RingPlan.nextChange(AlarmMode.HYBRID, false, t0, start + RingPlan.RAMP_MS))
    }

    @Test fun `Stop or Volume Down mid-ramp ends the sound at once`() {
        val run = RingRun(alarm(AlarmMode.SOUND), t0)
        run.tick(t0); val mid = run.tick(t0 + 10 * sec)
        assertTrue(mid.sound && mid.level > 0f && mid.level < 1f)
        run.stop(t0 + 10 * sec)
        assertEquals(t0 + 10 * sec, run.stoppedAt)
        assertEquals(RingRun.SILENT, run.tick(t0 + 10 * sec + 1))
        assertEquals(RingRun.SILENT, run.tick(t0 + RingPlan.RAMP_MS * 2))
        assertNull(run.next(t0 + 11 * sec))
        // the first stop wins
        run.stop(t0 + 20 * sec)
        assertEquals(t0 + 10 * sec, run.stoppedAt)
    }

    // ── the ring report ─────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the ring report carries the mode, when the sound started and the maximum`() {
        val r = RingReport(at = t0, key = "alarm:3", mode = AlarmMode.HYBRID.id, soundAt = t0 + 60 * sec, volumeMax = 70)
        val back = RingReport.fromJson(JSONObject(r.toJson().toString()))
        assertEquals("hybrid", back.mode)
        assertEquals(t0 + 60 * sec, back.soundAt)
        assertEquals(70, back.volumeMax)
        val old = RingReport.fromJson(JSONObject("""{"at":1,"key":"alarm:1"}"""))
        assertEquals("", old.mode); assertEquals(0L, old.soundAt)
    }

    // ── #2054 the top subpage bar ───────────────────────────────────────────────────────────────────────────────────────

    @Test fun `the bar shows World clock, Alarms, then the others in the island's order`() {
        assertEquals(listOf("world", "alarms", "stopwatch", "timers", "interval", "bedtime", "pomodoro"), ClockSubpages.BAR)
        assertEquals("world", ClockSubpages.FIRST)
    }

    @Test fun `every Clock page stays reachable from the bar (parity with the island)`() {
        assertEquals(ClockSubpages.IDS.sorted(), ClockSubpages.BAR.sorted())
        assertEquals(ClockSubpages.BAR.size, ClockSubpages.BAR.toSet().size)
        assertEquals(ClockLook.islandOrder(ClockSubpages.IDS).sorted(), ClockSubpages.BAR.sorted())
    }

    @Test fun `every old Clock id still resolves`() {
        assertEquals("world", ClockSubpages.resolve("clock"))
        assertEquals("world", ClockSubpages.resolve("worldclock"))
        ClockSubpages.IDS.forEachIndexed { i, id ->
            assertEquals(id, ClockSubpages.resolve(id))
            assertEquals(id, ClockSubpages.resolve(i.toString()))
        }
        assertNull(ClockSubpages.resolve(null))
        assertNull(ClockSubpages.resolve("calendar"))
        assertNull(ClockSubpages.resolve("9"))
    }
}
