package com.diegonmarcos.superapp.network.mesh

import android.app.Application
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * #2052 peers/peer-1 was PROBE-ERROR on every run: its endpoint TCP :443 probe bound the socket to the non-VPN network, which
 * Android refuses (EPERM) to an app that does not own the VPN (the engine is a separate app). The probe now goes by the OS
 * route on that refusal, and says which path it took.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MeshPeerEndpoint2052Test {

    private val eperm = "SocketException: Binding socket to network 101 failed: EPERM (Operation not permitted)"

    /** [direct] / [default]: null = connects (returning [local]), else the error message it throws. */
    private class Io(val direct: String?, val default: String?, val local: String) : C3MeshProbe.Io {
        val calls = CopyOnWriteArrayList<String>()
        override fun query(server: String, name: String, timeoutMs: Int, padTo: Int) = ""
        override fun systemResolve(name: String): List<String> = emptyList()
        override fun tcp(host: String, port: Int, timeoutMs: Int) { tcpFrom(host, port, timeoutMs, C3MeshProbe.VIA_TUNNEL) }
        override fun tcpFrom(host: String, port: Int, timeoutMs: Int, via: String): String {
            calls += "$host:$port $via"
            val e = when (via) { C3MeshProbe.VIA_DIRECT -> direct; C3MeshProbe.VIA_DEFAULT -> default; else -> "unexpected path $via" }
            if (e != null) throw java.net.SocketException(e.substringAfter("SocketException: "))
            return local
        }
        override fun https(url: String, timeoutMs: Int) = 0
        override fun httpsVia(url: String, timeoutMs: Int, via: String) = 0
    }

    private val key = "vV/phXUwnCjxACQ5Df11Uw47BzJaK4r85jPYMu2HmDc="
    private fun ctx(health: Health) = MeshProber.Ctx(
        up = true, addresses = listOf("10.0.0.10/24", "10.1.0.12/24", "fd0c:1d00::10/64", "fd0c:1d01::12/64"),
        peers = listOf(PeerLive(PeerCfg("peer-1", key, "", "35.226.147.64:443", "10.0.0.0/24, fd0c:1d00::/64", "25"), 0, 0, 0.0, 0.0, 20, health, null)),
    )
    private val spec = MeshProber.Spec("peers", "peer-1", "peer-1", "peer", host = "35.226.147.64", port = 443, via = C3MeshProbe.VIA_DIRECT, peerKey = key)
    private var t = 0L
    private fun probe(io: Io, health: Health = Health.FRESH) =
        MeshProber.probeOne(spec, MeshProber.Route("", "", "", "", ""), ctx(health), io, 1000) { t += 5; t }

    @Test fun `a refused bind goes by the OS route and a reach from outside the tunnel is a PASS, never a PROBE-ERROR`() {
        val io = Io(direct = eperm, default = null, local = "192.168.1.23")
        val r = probe(io)
        assertEquals(listOf("35.226.147.64:443 direct", "35.226.147.64:443 default"), io.calls)
        assertEquals("PASS", r.status)
        assertEquals("OS route (from 192.168.1.23)", r.path)
        assertTrue(r.detail, "endpoint tcp :443 open by the OS route, outside the tunnel" in r.detail)
        assertTrue(r.detail, MeshProber.BIND_REFUSED in r.detail)
        assertFalse("no EPERM text left in a measured row: ${r.detail}", ProbeV2.proberFailed(r.detail))
    }

    @Test fun `a reach that only crossed the tunnel proves nothing - the handshake stays the verdict`() {
        val fresh = probe(Io(direct = eperm, default = null, local = "10.0.0.10"))
        assertEquals("PASS", fresh.status)
        assertTrue(fresh.path, fresh.path.startsWith("tunnel (from 10.0.0.10)"))
        assertTrue(fresh.detail, "says nothing about its direct reach" in fresh.detail)
        val ep = MeshProber.endpointTcp443("35.226.147.64", ctx(Health.FRESH), Io(direct = eperm, default = null, local = "10.0.0.10"), 1000) { 0 }
        assertNull(ep.ok)
        assertEquals("FAIL", probe(Io(direct = eperm, default = null, local = "10.0.0.10"), Health.STALE).status)
    }

    @Test fun `the endpoint's own failure by the OS route is a FAIL and a stale handshake is a FAIL, not a prober error`() {
        val down = probe(Io(direct = eperm, default = "failed to connect to /35.226.147.64 (port 443): ETIMEDOUT", local = ""))
        assertEquals("FAIL", down.status)
        assertFalse(down.detail, ProbeV2.proberFailed(down.detail))
        val stale = probe(Io(direct = eperm, default = null, local = "192.168.1.23"), Health.STALE)
        assertEquals("FAIL", stale.status)
        assertFalse(stale.detail, ProbeV2.proberFailed(stale.detail))
    }

    @Test fun `a second refusal keeps its EPERM text so v2 still shows the prober failed`() {
        val r = probe(Io(direct = eperm, default = eperm, local = ""))
        assertEquals("FAIL", r.status)
        assertTrue(r.detail, ProbeV2.proberFailed(r.detail))
    }

    @Test fun `a bind that works stays the direct probe and the OS route is never asked`() {
        val io = Io(direct = null, default = "must not be asked", local = "192.168.1.23")
        val r = probe(io)
        assertEquals(listOf("35.226.147.64:443 direct"), io.calls)
        assertEquals("PASS", r.status)
        assertEquals("direct", r.path)
        val err = Io(direct = "failed to connect to /35.226.147.64 (port 443): ECONNREFUSED", default = null, local = "192.168.1.23")
        assertEquals("FAIL", probe(err).status)
        assertEquals("a target's own error is not retried by another path", 1, err.calls.size)
    }
}
