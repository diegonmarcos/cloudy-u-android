package com.diegonmarcos.capitalfinterm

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
}
