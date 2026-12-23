package com.diegonmarcos.cloudcalc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2240 Configs ▸ Calc result rounding: round up = toward +∞, round down = toward −∞, truncate = toward zero. */
class RoundingTest {
    private val up = { d: Int -> Rounding.Setting(Rounding.Mode.ROUND_UP, d) }
    private val down = { d: Int -> Rounding.Setting(Rounding.Mode.ROUND_DOWN, d) }
    private val cut = { d: Int -> Rounding.Setting(Rounding.Mode.TRUNCATE, d) }
    private fun all(text: String, d: Int) = listOf(up(d), down(d), cut(d)).map { Rounding.apply(text, it) }

    @Test fun `the declaration - three choices in order, truncate at 7 by default, 0 to 15 decimals, the Calc page`() {
        val s = Rounding.spec
        assertEquals(listOf("round_up", "round_down", "truncate"), s.options.map { it.value })
        assertEquals(Rounding.Setting(Rounding.Mode.TRUNCATE, 7), s.default)
        assertEquals(0, s.minDecimals)
        assertEquals(15, s.maxDecimals)
        assertEquals(listOf("calc"), s.pages)
        // The spec read by the app is the one in build.json, not a Kotlin copy.
        val decl = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("modes").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.first { it.optString("kind") == Rounding.KIND }
        }
        assertEquals(Rounding.parse(decl.getJSONObject("spec").toString()), s)
        assertEquals("configs", decl.getString("tab"))
    }

    @Test fun `the modes on a positive number`() {
        assertEquals(listOf("0.1428572", "0.1428571", "0.1428571"), all("0.1428571429", 7))
        assertEquals(listOf("0.13", "0.12", "0.12"), all("0.125", 2))
    }

    @Test fun `negatives - up goes toward +infinity, down toward -infinity, truncate toward zero`() {
        assertEquals(listOf("-1.2345678", "-1.2345679", "-1.2345678"), all("-1.23456789", 7))
        assertEquals(listOf("-0.6666666", "-0.6666667", "-0.6666666"), all("-0.6666666667", 7))
        assertEquals(listOf("-0.12", "-0.13", "-0.12"), all("-0.125", 2))
        // A negative that rounds to zero loses its sign, except toward -infinity.
        assertEquals(listOf("0", "-0.0000001", "0"), all("-0.00000001", 7))
        // The Unicode minus the engine can print is kept as it was.
        assertEquals(listOf("−1.2345678", "−1.2345679", "−1.2345678"), all("−1.23456789", 7))
    }

    @Test fun `a subtraction rounds its term as the negative it is and keeps the minus where it was`() {
        assertEquals(listOf("x - 1.2345678", "x - 1.2345679", "x - 1.2345678"), all("x - 1.23456789", 7))
        assertEquals(listOf("5-1.2345678", "5-1.2345679", "5-1.2345678"), all("5-1.23456789", 7))
        assertEquals(listOf("x = -1.2345678 m", "x = -1.2345679 m", "x = -1.2345678 m"), all("x = -1.23456789 m", 7))
    }

    @Test fun `exactly representable numbers with no more decimals than max are left as the engine wrote them`() {
        assertEquals(listOf("2.5", "2.5", "2.5"), all("2.5", 7))
        assertEquals(listOf("0.125", "0.125", "0.125"), all("0.125", 3))
        assertEquals(listOf("0.50", "0.50", "0.50"), all("0.50", 7))
        assertEquals(listOf("123456789", "123456789", "123456789"), all("123456789", 0))
        assertEquals(listOf("1/7", "1/7", "1/7"), all("1/7", 7))   // CAS's exact fraction has no decimals
        assertEquals(listOf("Error", "Error", "Error"), all("Error", 7))
    }

    @Test fun `0 decimals rounds to a whole number in each direction`() {
        assertEquals(listOf("3", "2", "2"), all("2.5", 0))
        assertEquals(listOf("-2", "-3", "-2"), all("-2.5", 0))
        assertEquals(listOf("1", "0", "0"), all("0.99999999", 0))
        assertEquals(listOf("1", "0", "0"), all("0.1", 0))
        assertEquals(listOf("0", "-1", "0"), all("-0.1", 0))
    }

    @Test fun `a carry drops the trailing zeros and an exponent keeps its digits`() {
        assertEquals(listOf("2", "1.9999999", "1.9999999"), all("1.99999999", 7))
        assertEquals(listOf("1.2345679E-5", "1.2345678E-5", "1.2345678E-5"), all("1.23456789E-5", 7))
    }

    @Test fun `the max-decimals field takes only digits inside the declared limits`() {
        assertEquals(0, Rounding.decimals("0"))
        assertEquals(7, Rounding.decimals("7"))
        assertEquals(15, Rounding.decimals("15"))
        assertNull(Rounding.decimals("16"))
        assertNull(Rounding.decimals("-1"))
        assertNull(Rounding.decimals(""))
        assertNull(Rounding.decimals("abc"))
        assertNull(Rounding.decimals("1.5"))
        // What is stored is read back inside the limits, an unknown mode as the default's.
        assertEquals(Rounding.Setting(Rounding.Mode.TRUNCATE, 15), Rounding.restore("nope", 99))
        assertEquals(Rounding.Setting(Rounding.Mode.ROUND_UP, 0), Rounding.restore("round_up", -3))
        assertEquals(Rounding.spec.default, Rounding.restore(null, null))
        assertEquals(Rounding.Mode.ROUND_DOWN, Rounding.mode("round_down"))
    }

    @Test fun `shown rounds a base-10 answer then groups it, and leaves another base alone`() {
        assertEquals("1,234,567.1234567", Logic.shown("1234567.123456789", rounding = cut(7)))
        assertEquals("1,234,567.123456789", Logic.shown("1234567.123456789"))
        assertEquals("FF.123456789", Logic.shown("FF.123456789", 16, cut(2)))
    }

    @Test fun `it applies to the Calc page's modes and not to the others`() {
        listOf("standard", "scientific", "programmer", "cas", "physics").forEach { assertTrue(it, Rounding.appliesTo(it)) }
        assertFalse(Rounding.appliesTo("history"))
        assertFalse(Rounding.appliesTo("no-such-mode"))
        Declarations.modes.filter { it.tab != "calc" }.forEach { assertFalse(it.id, Rounding.appliesTo(it.id)) }
    }
}
