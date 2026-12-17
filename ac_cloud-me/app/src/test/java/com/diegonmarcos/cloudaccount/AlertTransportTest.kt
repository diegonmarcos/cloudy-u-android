package com.diegonmarcos.cloudaccount

import com.diegonmarcos.cloudaccount.alerts.AlertDecl
import com.diegonmarcos.cloudaccount.alerts.AlertFileStore
import com.diegonmarcos.cloudaccount.alerts.AlertOutbox
import com.diegonmarcos.cloudaccount.alerts.AlertOutbox.Outcome
import com.diegonmarcos.cloudaccount.alerts.AlertTransport
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Application

/** #2091 P9 the transport of the alert outbox: status codes onto outcomes, the declared service's URL, the file store, and a whole drain over a fake wire. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AlertTransportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val decl = AlertDecl.declared
    private val services = FleetEndpointsContract.parseDecl("""{"services":[{"id":"c3-public-api","kind":"api","mesh_dns":"c3-public-api.mesh.diegonmarcos.com","mesh_port":8087,"mesh_scheme":"http","public_domain":"c3-public-api.diegonmarcos.com","public_scheme":"https","policy":"mesh_first","health":"/health","route_paths":["/health","/fleet"]}]}""")

    @Test fun `202 and a deduped 200 are sent, 429 waits the server's retry_after, 400 is refused, the rest tries again`() {
        assertEquals(Outcome.Sent, AlertTransport.outcome(202, """{"ok":true}"""))
        assertEquals(Outcome.Sent, AlertTransport.outcome(200, """{"ok":true,"deduped":true}"""))
        assertEquals(Outcome.RateLimited(90), AlertTransport.outcome(429, """{"error":"rate_limited","retry_after":90}"""))
        assertEquals(Outcome.RateLimited(AlertTransport.DEFAULT_RETRY_S), AlertTransport.outcome(429, "not json"))
        assertEquals(Outcome.RateLimited(AlertTransport.DEFAULT_RETRY_S), AlertTransport.outcome(429, """{"retry_after":-5}"""))
        assertEquals(Outcome.Refused, AlertTransport.outcome(400, ""))
        for (c in listOf(401, 403, 404, 500, 502, 503, 0)) assertEquals("code $c", Outcome.Failed, AlertTransport.outcome(c, ""))
    }

    @Test fun `the target is the declared service's public url and path, and none without the service`() {
        assertEquals("https://c3-public-api.diegonmarcos.com/fleet/alert", AlertTransport.target(services, decl))
        assertNull(AlertTransport.target(emptyList(), decl))
        assertNull(AlertTransport.target(services, decl.copy(service = "other")))
    }

    @Test fun `no declared target sends nothing`() { assertEquals(Outcome.Failed, AlertTransport.send(null, """{"code":"sync_failed"}""")) }

    @Test fun `the declared codes, route and service are the ones the server holds`() {
        assertEquals("c3-public-api", decl.service); assertEquals("/fleet/alert", decl.path)
        assertTrue(decl.backoffS.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun `the queue file survives a new outbox and a drain over a fake wire sends once, backs off on a 503 and keeps the code set closed`() {
        val f = AlertFileStore(tmp.newFile("outbox.json"))
        val box = AlertOutbox(decl, f)
        assertTrue(box.enqueue("sync_failed", "galaxy-s21", 0)); assertTrue(!box.enqueue("rm_rf", "", 0))
        val url = AlertTransport.target(services, decl)
        val seen = ArrayList<String>()
        // the wire is down once (503), then answers 202
        var answers = listOf(503, 202)
        fun wire(path: String, body: String): Outcome { seen += body; return AlertTransport.outcome(answers.first().also { answers = answers.drop(1) }, "") }
        assertEquals(0, AlertOutbox(decl, f).drain(0) { p, b -> wire(p, b) })
        assertEquals(1, AlertOutbox(decl, f).pending().size)
        assertEquals(0, AlertOutbox(decl, f).drain(1_000) { p, b -> wire(p, b) })           // not due yet (30 s ladder)
        assertEquals(1, AlertOutbox(decl, f).drain(31_000) { p, b -> wire(p, b) })
        assertTrue(AlertOutbox(decl, f).pending().isEmpty())
        assertTrue(seen.all { it.contains("sync_failed") && it.contains("galaxy-s21") }); assertEquals(2, seen.size)
        assertTrue(url!!.startsWith("https://"))
    }
}
