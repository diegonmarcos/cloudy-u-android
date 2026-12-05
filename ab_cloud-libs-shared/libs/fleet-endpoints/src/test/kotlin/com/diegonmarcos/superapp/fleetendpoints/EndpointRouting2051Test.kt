package com.diegonmarcos.superapp.fleetendpoints

import com.diegonmarcos.superapp.fleetendpoints.errors.ErrorLog
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException

/**
 * #2051 No silent fallback: when a fleet request leaves the mesh, the reason is logged and the error report says how
 * the host was routed (mesh up, mesh down and why, or not a registered fleet endpoint at all).
 */
class EndpointRouting2051Test {
    private val logged = mutableListOf<String>()
    private var why: String? = "TCP stalwart.mesh.diegonmarcos.com:2080: ConnectException: ENETUNREACH"
    private val probe = object : MeshProbe {
        override fun reachable(host: String, port: Int, timeoutMs: Int) = why == null
        override fun why(host: String, port: Int, timeoutMs: Int) = why
    }
    private fun router() = EndpointRouter(probe = probe, clock = { 5_000L }, log = { logged += it }).also {
        assertTrue(it.set("https://jmap.diegonmarcos.com", "http://stalwart.mesh.diegonmarcos.com:2080", EndpointPolicy.MESH_FIRST))
    }
    private val api = "https://jmap.diegonmarcos.com/jmap/".toHttpUrl()

    @Test fun aDownMeshIsLoggedWithTheProbeReasonWhenThePublicRouteIsTaken() {
        val r = router()
        assertEquals(listOf(EndpointRoute.PUBLIC), r.plan(api)!!.second)
        assertEquals(1, logged.size)
        assertTrue(logged[0], logged[0].contains("public route") && logged[0].contains("stalwart.mesh.diegonmarcos.com:2080") && logged[0].contains("ENETUNREACH"))
        assertTrue(r.meshNote(api).startsWith("mesh stalwart.mesh.diegonmarcos.com:2080 DOWN: TCP"))
        assertEquals(why, r.status.value["jmap.diegonmarcos.com"]!!.meshWhy)
    }

    @Test fun anUpMeshLogsNothingAndSaysUp() {
        why = null
        val r = router()
        assertEquals(listOf(EndpointRoute.MESH, EndpointRoute.PUBLIC), r.plan(api)!!.second)
        assertTrue(logged.isEmpty())
        assertEquals("mesh stalwart.mesh.diegonmarcos.com:2080 up (policy mesh_first)", r.meshNote(api))
        assertNull(r.status.value["jmap.diegonmarcos.com"]!!.meshWhy)
    }

    @Test fun anUnregisteredHostIsNamedAsSuch() {
        val r = EndpointRouter(probe = probe, log = { logged += it })
        assertTrue(r.meshNote(api).startsWith("not a fleet endpoint: no mesh pair is registered for jmap.diegonmarcos.com"))
    }

    @Test fun aMeshRequestThatFailsIsLoggedBeforeThePublicRetry() {
        why = null
        val r = router()
        val (h, _) = r.plan(api)!!
        r.failed(h, EndpointRoute.MESH, false, ConnectException("Connection refused"))
        assertTrue(logged.single(), logged.single().contains("failed (ConnectException: Connection refused); trying the public route"))
        assertTrue(r.meshNote(api).contains("DOWN: ConnectException: Connection refused"))
    }

    @Test fun theErrorReportCarriesTheMeshRouteLine() {
        val log = ErrorLog(clock = { 1L }, vpnState = { "VPN up" }, accountOf = { "" }, profiler = { _, _, _, _ -> null })
        log.meshRouteOf = { "mesh stalwart.mesh.diegonmarcos.com:2080 DOWN: why" }
        val rep = log.capture("sync", "a", "https://jmap.diegonmarcos.com/jmap/", "POST", null, ConnectException("x"))
        assertTrue(log.reportText(rep).lines().any { it.startsWith("mesh route") && it.endsWith("DOWN: why") })
    }

    @Test fun theDefaultProbeReasonNamesTheEndpoint() {
        val p = MeshProbe { _, _, _ -> false }
        assertEquals("no TCP connection to h:1 within 9 ms", p.why("h", 1, 9))
    }
}
