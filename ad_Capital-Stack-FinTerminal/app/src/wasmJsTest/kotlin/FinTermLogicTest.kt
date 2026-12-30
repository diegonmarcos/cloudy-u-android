package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #2354 the moved logic answers on wasm as on the JVM. */
class FinTermLogicTest {
    @Test
    fun forwardOfAFlatCurveIsTheSpotRate() {
        assertTrue(abs(Forward.rate(listOf(1.0 to 5.0, 10.0 to 5.0), 2.0, 3.0) - 5.0) < 1e-9)
    }

    @Test
    fun requestAddressIsPercentEncoded() {
        assertEquals("https://h.example/p/b?q=x%20y", Requests.url("https://h.example/", "/p/{a}", listOf("q" to "x y"), mapOf("a" to "b")))
    }

    @Test
    fun containerStateIsReadFromTheStatusBody() {
        val decl = Control.parse(
            """{"container":{"vm":"v","name":"c"},"api":{"status_path":"/s/{vm}"},"states":{"running_prefix":"Up","unhealthy_marker":"unhealthy"},
               "actions":[{"id":"stop","enabled_when":["running"]}]}""",
        )!!
        val state = Control.state(decl, """[{"vm":"v","containers":[{"name":"c","status":"Up 2 hours"}]}]""")
        assertEquals(CState.RUNNING, state)
        assertTrue(Control.enabled(decl, "stop", state, onMesh = true))
        assertEquals("https://h.example/s/v", Control.statusUrl(decl, "https://h.example"))
    }

    @Test
    fun weightsPrintAsOnThePhone() {
        assertEquals("12", PmPortfolios.weight(12.0))
        assertEquals("12.5", PmPortfolios.weight(12.5))
    }

    /** #2490 the browser prints the same figures as the JDK does (FinNumParityTest pins the JVM side). */
    @Test
    fun numbersPrintAsOnThePhone() {
        assertEquals("+1.01%", finFmt("%+.2f%%", 1.005))
        assertEquals("1,234,567.89", finFmt("%,.2f", 1234567.891))
        assertEquals("1.235e-05", finFmt("%.3e", 0.000012345))
        assertEquals("-0.00", finFmt("%.2f", -0.001))
        assertEquals("1000000000000000000000", finFmt("%.0f", 1.0E21))
    }

    @Test
    fun exactFiguresPrintAsOnThePhone() {
        assertEquals("1.00", Markz.fixed(1.005, 2))
        // 6.50 x 0.85 is 5.52499... in binary, the literal 5.525 is just above the half
        assertEquals("5.52", Markz.fixed(6.50 * 0.85, 2))
        assertEquals("5.53", Markz.fixed(5.525, 2))
        assertEquals("593,000.5", Markz.upTo(593000.5, 2))
    }

    @Test
    fun jsonAndDatesReadAsOnThePhone() {
        val o = JSONObject("""{"a":"2.5","b":null,"c":[1,2.0],"d":1.50}""")
        assertEquals(2.5, o.optDouble("a"))
        assertEquals("null", o.optString("b"))
        assertEquals("[1,2.0]", o.getJSONArray("c").toString())
        assertEquals("1.5", o.optString("d"))
        assertEquals(91.0, JSONObject("""{"p":"91D"}""").optDouble("p", -7.0))
        assertEquals(320193, JSONObject("""{"cik":"0000320193"}""").optInt("cik", -7))
        assertEquals(-7, JSONObject("""{"p":"91M"}""").optInt("p", -7))
        assertEquals("2026-12-30 00:00 2026-12-30", utcMinute(1_798_588_800L) + " " + utcDate(1_798_675_199L))
    }
}
