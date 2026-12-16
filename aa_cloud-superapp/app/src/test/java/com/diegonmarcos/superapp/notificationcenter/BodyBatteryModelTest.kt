package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.notificationcenter.BodyBatteryModel.Input
import com.diegonmarcos.superapp.notificationcenter.BodyBatteryModel.Params
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * #2142 Body Battery, the owner's point model: the example (+5), each sleep anchor, each steps anchor, naps, the prorated baseline,
 * the level (carry-over + charged, then the drain), an unknown sleep (used side only, never invented), the constants declared in build.json.
 */
class BodyBatteryModelTest {
    private val p = Params()
    private val wake = 1_700_000_000_000L
    private val h = 3_600_000L
    private fun input(sleepMin: Long? = 420, nap: Long = 0, steps: Long? = 8_000, carry: Double = 0.0, why: String = "", swhy: String = "") =
        Input(sleepMin, nap, steps, wake, true, carry, why, swhy)

    @Test fun `the owner example - 7 h sleep, 8000 steps and the baseline is +5`() {
        val r = BodyBatteryModel.compute(input(), wake + 16 * h, p)      // the end of the 16 waking hours: the whole baseline is gone
        assertEquals(65, r.charged); assertEquals(45, r.stepPts); assertEquals(15, r.baselinePts); assertEquals(60, r.used); assertEquals(5, r.net)
    }

    @Test fun `each sleep anchor - 8 h plus 80, 7 h 65, 6 h 50, 5 h or less 35, linear between`() {
        assertEquals(80.0, BodyBatteryModel.sleepCharge(8.0), 0.0); assertEquals(80.0, BodyBatteryModel.sleepCharge(10.0), 0.0)
        assertEquals(65.0, BodyBatteryModel.sleepCharge(7.0), 0.0); assertEquals(50.0, BodyBatteryModel.sleepCharge(6.0), 0.0)
        assertEquals(35.0, BodyBatteryModel.sleepCharge(5.0), 0.0); assertEquals(35.0, BodyBatteryModel.sleepCharge(3.0), 0.0)
        assertEquals(72.5, BodyBatteryModel.sleepCharge(7.5), 0.0); assertEquals(57.5, BodyBatteryModel.sleepCharge(6.5), 0.0); assertEquals(42.5, BodyBatteryModel.sleepCharge(5.5), 0.0)
        for ((min, pts) in listOf(480L to 80, 420L to 65, 360L to 50, 300L to 35, 240L to 35)) assertEquals("$min min", pts, BodyBatteryModel.charged(min, 0, p))
    }

    @Test fun `naps add 5 per 30 min and the charge is capped at 100`() {
        assertEquals(5, BodyBatteryModel.napPoints(30)); assertEquals(10, BodyBatteryModel.napPoints(60)); assertEquals(3, BodyBatteryModel.napPoints(20))
        assertEquals(70, BodyBatteryModel.charged(420, 30, p))
        assertEquals(100, BodyBatteryModel.charged(480, 300, p))
    }

    @Test fun `steps - one point per 175, near the owner's anchors, 15000 and more is 80 or more`() {
        assertEquals(1, BodyBatteryModel.stepPoints(175)); assertEquals(45, BodyBatteryModel.stepPoints(8_000))
        for ((steps, anchor) in listOf(3_000L to 17, 7_500L to 45, 10_000L to 60)) assertTrue("$steps steps", Math.abs(BodyBatteryModel.stepPoints(steps) - anchor) <= 3)
        assertEquals(17, BodyBatteryModel.stepPoints(3_000))
        assertTrue(BodyBatteryModel.stepPoints(15_000) >= 80 && BodyBatteryModel.stepPoints(20_000) > BodyBatteryModel.stepPoints(15_000))
        assertEquals(53, BodyBatteryModel.stepPoints(8_000, p.copy(stepsPerPoint = 150.0))); assertEquals(40, BodyBatteryModel.stepPoints(8_000, p.copy(stepsPerPoint = 200.0)))
    }

    @Test fun `the baseline is prorated over the waking hours so far and capped at the day`() {
        assertEquals(0, BodyBatteryModel.baselinePoints(BodyBatteryModel.wakingFrac(wake, wake - h)))
        assertEquals(8, BodyBatteryModel.baselinePoints(BodyBatteryModel.wakingFrac(wake, wake + 8 * h)))
        assertEquals(15, BodyBatteryModel.baselinePoints(BodyBatteryModel.wakingFrac(wake, wake + 40 * h)))
        assertEquals(20, BodyBatteryModel.baselinePoints(1.0, p.copy(baseline = 20.0)))
    }

    @Test fun `the level starts at min(100, carry-over + charged) and drains with steps and the baseline`() {
        val r = BodyBatteryModel.compute(input(steps = 4_000, carry = 20.0), wake + 8 * h, p)
        assertEquals(85, r.start); assertEquals(55, r.now); assertEquals(35, r.net)                // 85 - 22 - 8
        assertEquals(100, BodyBatteryModel.compute(input(sleepMin = 480, carry = 60.0, steps = 0), wake, p).start)
        assertEquals(0, BodyBatteryModel.compute(input(sleepMin = 300, steps = 20_000), wake + 16 * h, p).now)   // never below 0
    }

    @Test fun `carry-over chains the previous days, each ending at its drained level`() {
        assertEquals(5.0, BodyBatteryModel.carryInto(listOf(Triple(420L, 0L, 8_000L))), 0.0)       // 65 - 45 - 15
        assertEquals(0.0, BodyBatteryModel.carryInto(listOf(Triple(null, 0L, 8_000L))), 0.0)       // unknown sleep charges nothing
        assertEquals(0.0, BodyBatteryModel.carryInto(emptyList()), 0.0)
        // day 1 ends at 5; day 2: min(100, 5 + 80) - 3000 steps (17) - 15 = 53
        assertEquals(53.0, BodyBatteryModel.carryInto(listOf(Triple(420L, 0L, 8_000L), Triple(480L, 0L, 3_000L))), 0.0)
    }

    @Test fun `sleep sessions split into the night and the naps by the day they end`() {
        val utc = ZoneId.of("UTC"); val day = LocalDate.of(2026, 12, 16)
        fun ms(d: Int, hh: Int, mm: Int) = java.time.LocalDateTime.of(2026, 12, d, hh, mm).atZone(utc).toInstant().toEpochMilli()
        val night = BodyBatteryModel.Span(ms(15, 23, 0), ms(16, 6, 30), 420); val nap = BodyBatteryModel.Span(ms(16, 13, 0), ms(16, 13, 40), 40)
        val yesterdayNap = BodyBatteryModel.Span(ms(15, 14, 0), ms(15, 14, 30), 30)
        val s = BodyBatteryModel.split(listOf(yesterdayNap, nap, night), day, utc)
        assertEquals(420L, s.nightMin); assertEquals(40L, s.napMin); assertEquals(ms(16, 6, 30), s.wakeMs)
        assertEquals(BodyBatteryModel.Slept(null, 0, null), BodyBatteryModel.split(emptyList(), day, utc))
    }

    @Test fun `an unknown sleep is said so and only the used side is computed - never invented`() {
        val r = BodyBatteryModel.compute(input(sleepMin = null, why = "Health Connect sleep access not granted"), wake + 16 * h, p)
        assertNull(r.charged); assertNull(r.net); assertNull(r.now); assertNull(r.start); assertEquals(60, r.used)
        val g = BodyBatteryModel.graphic(r)
        assertTrue(g.segments.isEmpty()); assertTrue(g.left, g.left.startsWith("Body Battery: sleep unknown") && g.left.contains("not granted"))
        assertTrue(g.right, g.right.startsWith("used -60"))
        val lines = BodyBatteryModel.lines(r)
        assertTrue(lines.any { it.startsWith("Charged unknown") && it.contains("never guessed") }); assertTrue(lines.any { it.startsWith("Used -60") })
        assertTrue(lines.none { it.startsWith("Net") || it.startsWith("Body Battery ") })
        val noSteps = BodyBatteryModel.compute(input(steps = null, swhy = "no steps recorded today"), wake + 8 * h, p)
        assertNull(noSteps.used); assertNull(noSteps.now); assertEquals(65, noSteps.charged)
        assertTrue(BodyBatteryModel.graphic(noSteps).left.contains("steps unknown"))
    }

    @Test fun `the known graphic is a battery level with the net and the inputs, and the expanded text states the limitation`() {
        val r = BodyBatteryModel.compute(input(), wake + 16 * h, p)
        val g = BodyBatteryModel.graphic(r)
        assertEquals("Body Battery 5 now", g.left); assertEquals("net +5 \u00B7 7.0 h sleep \u00B7 8,000 steps", g.right)
        assertEquals(0.05f, g.segments.single().frac, 0.0001f); assertEquals(CardGraphic.RED, g.segments.single().color)
        assertEquals(CardGraphic.GREEN, BodyBatteryModel.color(80)); assertEquals(CardGraphic.AMBER, BodyBatteryModel.color(45))
        val lines = BodyBatteryModel.lines(r)
        assertTrue(lines.any { it.contains("Charged +65") }); assertTrue(lines.any { it.contains("Used -60") && it.contains("8,000 steps -45") && it.contains("baseline -15") })
        assertTrue(lines.any { it == "Net +5 so far" })
        assertEquals(1, lines.count { it.lowercase().contains("estimate from sleep + steps only; misses mental stress, illness, alcohol") })
        assertEquals(g, CardGraphic.decode(CardGraphic.encode(g)))
    }

    @Test fun `the input survives the face cache`() {
        val i = input(nap = 40, carry = 12.0, swhy = "x")
        assertEquals(i, BodyBatteryModel.inputFromJson(JSONObject(i.toJson().toString())))
        val unknown = input(sleepMin = null, steps = null, why = "no sleep session recorded today")
        assertEquals(unknown, BodyBatteryModel.inputFromJson(JSONObject(unknown.toJson().toString())))
        assertNull(BodyBatteryModel.inputFromJson(null))
    }

    @Test fun `every constant is declared in build json with the model's default`() {
        val ui = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("notification_center")
        val prod = ui.getJSONArray("producers").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "myhealth" } }
        val opts = prod.getJSONArray("customization").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.getString("key") } }
        for (k in BodyBatteryModel.KEYS.keys) assertNotNull("$k is not declared", opts[k])
        assertEquals(Params(), BodyBatteryModel.params { k -> opts[k]?.getString("default") })
        for ((k, o) in opts) if (k.startsWith("bb_")) { val ops = o.getJSONArray("options"); assertTrue("$k default is one of its options", (0 until ops.length()).any { ops.getString(it) == o.getString("default") }) }
        // the owner's ranges are choices: 8 h +75..85, 5 h +30..40, 150..200 steps per point, baseline 15..20
        fun range(k: String) = opts.getValue(k).getJSONArray("options").let { a -> (0 until a.length()).map { a.getString(it).toInt() } }
        assertEquals(75, range("bb_charge_8h").min()); assertEquals(85, range("bb_charge_8h").max()); assertEquals(30, range("bb_charge_5h").min()); assertEquals(40, range("bb_charge_5h").max())
        assertEquals(150, range("bb_steps_per_point").min()); assertEquals(200, range("bb_steps_per_point").max()); assertEquals(15, range("bb_baseline").min()); assertEquals(20, range("bb_baseline").max())
        assertEquals(Params(), BodyBatteryModel.params { null }); assertEquals(Params(), BodyBatteryModel.params { "garbage" }); assertEquals(Params(), BodyBatteryModel.params { "-4" })
        assertEquals(150.0, BodyBatteryModel.params { if (it == "bb_steps_per_point") "150" else null }.stepsPerPoint, 0.0)
    }
}
