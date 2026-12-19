package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.cloudc3.cloud.OpsClient.Leg
import com.diegonmarcos.cloudc3.cloud.OpsClient.Raw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.diegonmarcos.cloudc3.cloud.OpsKind as Kind
import com.diegonmarcos.cloudc3.cloud.OpsOutcome as Outcome

/**
 * #2137 the ops client's legs: mesh name, 10.1.0.4 (wg-public), 10.0.0.6 with NO Authorization header, only then the public route with the
 * bearer; each leg's real error is shown when none works. The transport is injected, so this is the exact chain the phone runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpsClientLegsTest {
    private val csv = "http://c3-infra-api.mesh.diegonmarcos.com:8081,http://10.1.0.4:8081,http://10.0.0.6:8081"
    private val pub = "https://c3-pvt.diegonmarcos.com/c3-infra-api"
    private val legs = OpsClient.legs(pub, csv)

    private class Rec { val calls = mutableListOf<Triple<String, String, String?>>() }

    private fun run(method: String = "GET", bearer: String = "tok", rec: Rec = Rec(), t: (Leg) -> Raw): Outcome =
        OpsClient.chain(legs, method, "/ship/progress", bearer, "x", null) { leg, url, _, tok, _ ->
            rec.calls += Triple(leg.name, url, tok); t(leg)
        }

    @Test fun `legs are the mesh name, 10_1_0_4, 10_0_0_6, then the public route with the bearer`() {
        assertEquals(listOf("mesh c3-infra-api.mesh.diegonmarcos.com:8081", "mesh 10.1.0.4:8081", "mesh 10.0.0.6:8081", "public"), legs.map { it.name })
        assertEquals(listOf(false, false, false, true), legs.map { it.bearer })
        assertEquals("https://c3-pvt.diegonmarcos.com/c3-infra-api", legs.last().base)
    }

    @Test fun `a phone on the old profile with no token - the mesh name and 10_0_0_6 are dead, 10_1_0_4 answers, no Authorization anywhere`() {
        val rec = Rec()
        val o = run(bearer = "", rec = rec) { l -> if (l.base.contains("10.1.0.4")) Raw(200, "{\"ok\":1}") else throw java.net.SocketTimeoutException() }
        assertTrue(o is Outcome.Ok)
        assertEquals(listOf("mesh c3-infra-api.mesh.diegonmarcos.com:8081", "mesh 10.1.0.4:8081"), rec.calls.map { it.first })
        assertTrue("a mesh leg carries no token", rec.calls.all { it.third == null })
        assertEquals("http://10.1.0.4:8081/ship/progress", rec.calls.last().second)
    }

    @Test fun `the first working mesh leg ends the chain, the public route is never touched`() {
        val rec = Rec()
        assertTrue(run(rec = rec) { Raw(200, "{}") } is Outcome.Ok)
        assertEquals(1, rec.calls.size)
    }

    @Test fun `the public route is the last resort and only it takes the bearer`() {
        val rec = Rec()
        val o = run(rec = rec) { l -> if (l.bearer) Raw(200, "{}") else throw java.net.ConnectException() }
        assertTrue(o is Outcome.Ok)
        assertEquals(listOf(null, null, null, "tok"), rec.calls.map { it.third })
    }

    @Test fun `no leg works and no token - every leg's real error is in the first line, not only NO_TOKEN`() {
        val o = run(bearer = "") { throw java.net.UnknownHostException() } as Outcome.Failed
        assertEquals("#2152 the mesh's real error is the kind, a missing token is only the public leg's note", Kind.NETWORK, o.kind)
        val first = o.message.lineSequence().first()
        for (h in listOf("c3-infra-api.mesh.diegonmarcos.com", "10.1.0.4", "10.0.0.6", "public: NO_TOKEN")) assertTrue("$h in: $first", first.contains(h))
        assertTrue(first.contains("UnknownHostException"))
    }

    @Test fun `a mesh 5xx is shown with its own status`() {
        val o = run(bearer = "") { l -> if (l.base.contains("10.1.0.4")) Raw(501, "no token") else throw java.net.SocketTimeoutException() } as Outcome.Failed
        assertTrue(o.message.lineSequence().first().contains("SERVER HTTP 501"))
    }

    @Test fun `a POST that got an answer from the mesh is never repeated on the public route`() {
        val rec = Rec()
        val o = run(method = "POST", rec = rec) { Raw(500, "boom") }
        assertTrue(o is Outcome.Failed)
        assertEquals(1, rec.calls.size)
    }

    @Test fun `a POST whose mesh legs could not connect still falls back to the public route`() {
        val rec = Rec()
        val o = run(method = "POST", rec = rec) { l -> if (l.bearer) Raw(200, "{}") else throw java.net.ConnectException() }
        assertTrue(o is Outcome.Ok); assertEquals(4, rec.calls.size)
    }

    @Test fun `the bearer is redacted from a public answer and no mesh leg is built without a base`() {
        val f = OpsClient.classify(Raw(401, "bad tok here"), "tok", "x") as Outcome.Failed
        assertFalse(f.message.contains("tok here")); assertNull(null)
        assertEquals(listOf("public"), OpsClient.legs(pub, "").map { it.name })
        assertTrue(OpsClient.legs("", "").isEmpty())
    }
}
