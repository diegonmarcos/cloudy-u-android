package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.ui.AdbLive
import com.diegonmarcos.cloudwebserver.ui.HomeModel
import com.diegonmarcos.cloudwebserver.ui.Lights
import com.diegonmarcos.superapp.core.BackgroundCards
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2124 the Webserver card carries one line per service (Server, Pages, Api, Sshd, Adb-shell) with the status the Home Summary reads. */
class ServiceStatusTest {
    private val none = AdbLive(false, null, null)

    @Test fun `every service has its line and a service that was not read says unknown`() {
        val f = ServiceStatus.fields(HomeModel.summaryRows(null, null, null, null, null, none))
        assertEquals(BackgroundCards.Webserver.SERVICES.toSet(), f.keys)
        assertTrue(f.toString(), f.values.all { it.startsWith("unknown") })
    }

    @Test fun `the Server line follows the real state, up only when the listeners are bound`() {
        fun pw(ports: List<String>) = JSONObject().put("server", true).put("running", true).put("keep_alive", true).put("pid", 7)
            .put("ports", JSONArray(ports.map { JSONObject().put("name", it) }))
        val up = ServiceStatus.fields(HomeModel.summaryRows(pw(listOf("admin", "diagnostics")), null, null, null, null, none))
        assertTrue(up.getValue("Server"), up.getValue("Server").startsWith("up"))
        val half = ServiceStatus.fields(HomeModel.summaryRows(pw(listOf("admin")), null, null, null, null, none))
        assertTrue("a missing listener is not up: ${half.getValue("Server")}", half.getValue("Server").startsWith("on, probe not healthy"))
        val off = ServiceStatus.fields(HomeModel.summaryRows(JSONObject().put("server", false).put("keep_alive", true), null, null, null, null, none))
        assertTrue("Server OFF while Keep alive wants it up is down: ${off.getValue("Server")}", off.getValue("Server").startsWith("down"))
    }

    @Test fun `the word is the light state, never a proxy`() {
        assertEquals("disabled", ServiceStatus.word(Lights(null, null, null, disabled = true)))
        assertEquals("unknown", ServiceStatus.word(Lights(null, null, null)))
        assertEquals("up", ServiceStatus.word(Lights(true, true, true)))
        assertEquals("on, probe not healthy", ServiceStatus.word(Lights(true, true, false)))
        assertEquals("down", ServiceStatus.word(Lights(false, true, false)))
    }

    @Test fun `merge replaces the service lines in place and keeps every other field`() {
        val base = listOf("State" to "serving", "Server" to "old", "Uptime" to "1m")
        val m = ServiceStatus.merge(base, mapOf("Server" to "up", "Pages" to "up"))
        assertEquals(listOf("State" to "serving", "Server" to "up", "Uptime" to "1m", "Pages" to "up"), m)
        assertEquals("nothing read keeps the card as it is", base, ServiceStatus.merge(base, emptyMap()))
    }
}
