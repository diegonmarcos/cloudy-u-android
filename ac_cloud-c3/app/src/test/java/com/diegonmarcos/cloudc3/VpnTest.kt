package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnModel
import com.diegonmarcos.cloudc3.pages.VpnProbes
import com.diegonmarcos.cloudc3.pages.VpnTags
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2011 Ops > VPN: the nav declaration (VPN group just before Network, one page per pillar, no Ops page removed) and the pure pillar
 * models over REAL-shaped readings (wg show answer, mesh.json, probe results). A source that did not answer is UNKNOWN, never green.
 */
class VpnTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(p: String) = Json.parseToJsonElement(File(appDir(), p).readText()).jsonObject
    private fun section(sid: String): List<JsonObject> =
        read("build.json")["ui"]!!.jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == sid }["pages"]!!.jsonArray.map { it.jsonObject }
    private val ops: List<JsonObject> by lazy { section("ops") }
    private val network: List<JsonObject> by lazy { section("network") }
    private fun id(o: JsonObject) = o["id"]!!.jsonPrimitive.content
    private val mesh by lazy { read("data/mesh.json") }
    private val cfg by lazy { VpnModel.cfg(read("data/ops_maps.json")) }

    @Test
    fun `#2012 the VPN group moved from Ops to the Network tab, first, with a page per pillar`() {
        assertFalse("vpn left Ops", ops.map(::id).contains("vpn"))
        // #2218 Home (ReadMe | Topo | Health) then the VPN row Status | VPN Tunnels | Peers | Keys | Magic DNS (#2468), pages of the Network tab (Probes is a section of Health, the id vpn_probes an alias; VPN Tiers sits in Topo, VPN Health in Health)
        assertEquals(listOf("net_readme", "net", "net_health", "vpn_status", "vpn_tunnels", "vpn_peers", "vpn_keys", "vpn_magicdns"), network.map(::id).take(8))
        assertEquals(listOf("health", "tiers", "peers", "keys", "probes"), VpnTags.VIEWS.take(5).sortedBy { listOf("health", "tiers", "peers", "keys", "probes").indexOf(it) })
    }

    @Test
    fun `no existing Ops page was removed (rule 16 parity)`() {
        fun tree(o: JsonObject): List<String> = listOf(id(o)) + o["pages"]?.jsonArray.orEmpty().flatMap { tree(it.jsonObject) }
        // #2047 Ops > Network is Network > VPN > Topo now: the Ops pages are looked up in Ops and Network together
        // #2047 Ops > Mail is Mail-Topo under Projects > Unix > Cloudy > Services > Mail: looked up in Projects too
        val all = (ops + network + section("projects")).flatMap { tree(it) }.toSet()
        // #2012 the two owner-named merges (net_wg + net_mesh, net_auth + net_security) and the move of net_dns: their ids resolve through ui.aliases (OrchOpsReorgTest)
        listOf("net", "net_wgmesh", "net_network", "net_security", "mail", "mail_tables", "mail_topology_inbound", "mail_topology_outbound",
            "ops_health", "ops_health_summary", "ops_health_infra", "ops_health_network", "ops_health_stores", "ops_health_webs", "ops_health_apps", "ops_health_containers", "ops_health_sec", "ops_health_engines", "obs", "obs_logs", "alerts_infra").forEach { assertTrue("$it missing", it in all) }
    }

    private fun wg(handshake: String, endpoint: String = "35.226.147.64:51820", ips: String = "10.0.0.3/32") =
        listOf(NetLive.WgVm("gcp-proxy", listOf(NetLive.WgPeer(endpoint, listOf(ips), handshake, "1 KiB"))))

    @Test
    fun `direct tier is up only on a fresh handshake and unknown when the API did not answer`() {
        assertEquals(VpnModel.State.UNKNOWN, VpnModel.tiers(mesh, null, "HTTP 401", emptyList(), cfg)[0].state)
        assertEquals(VpnModel.State.UP, VpnModel.tiers(mesh, wg("12 seconds ago"), "", emptyList(), cfg)[0].state)
        assertEquals(VpnModel.State.DOWN, VpnModel.tiers(mesh, wg("3 hours ago"), "", emptyList(), cfg)[0].state)
        assertEquals(VpnModel.State.DOWN, VpnModel.tiers(mesh, wg("never"), "", emptyList(), cfg)[0].state)
    }

    @Test
    fun `a loopback endpoint is carried by the relay tier and names resolve from mesh json`() {
        val t = VpnModel.tiers(mesh, wg("5 seconds ago", "127.0.0.1:51830"), "", emptyList(), cfg)
        assertTrue(t[1].active); assertEquals(VpnModel.State.UP, t[1].state); assertFalse(t[0].active)
        assertEquals("oci-mail", VpnModel.peers(mesh, wg("5 seconds ago"), cfg).first().name)
    }

    @Test
    fun `cloudflare is planned until probed and up only with the gateway on`() {
        assertEquals(VpnModel.State.PLANNED, VpnModel.tiers(mesh, null, "x", emptyList(), cfg)[2].state)
        val io = fakeIo("gateway=off\nwarp=on")
        val off = VpnProbes.run("cloudflare", mesh, null, cfg, io)
        assertEquals(false, off.ok); assertTrue(off.detail.contains("not enrolled"))
        assertEquals(true, VpnProbes.run("cloudflare", mesh, null, cfg, fakeIo("gateway=on\nwarp=off")).ok)
    }

    @Test
    fun `probes time themselves report failures and the suite names every fallback`() {
        assertEquals(listOf("udp", "dns", "pinned", "doh", "relay", "cloudflare"), cfg.probes)
        val bad = object : VpnProbes.Io by fakeIo("") { override fun tcp(host: String, port: Int, timeoutMs: Int) { throw java.io.IOException("refused") } }
        val r = VpnProbes.run("pinned", mesh, null, cfg, bad)
        assertEquals(false, r.ok); assertTrue(r.detail.contains("refused"))
        assertEquals(null, VpnProbes.run("doh", mesh, null, cfg, bad).ok)
        assertEquals("#2166 the wstunnel hub is oci-analytics", "129.151.228.66", VpnProbes.hubIp(mesh))
        assertNotNull(VpnProbes.run("udp", mesh, null, cfg, bad)); assertEquals(null, VpnProbes.run("udp", mesh, null, cfg, bad).ok)
    }

    @Test
    fun `keys show fingerprints and states and never a secret`() {
        val keys = VpnModel.keys(mesh, emptyList())
        assertTrue(keys.any { it.name == "wg key: oci-mail" && it.fingerprint.contains("…") })
        assertTrue(keys.any { it.name == "TLS-443 relay key" } && keys.any { it.name == "Cloudflare One enrollment" })
        keys.forEach { assertTrue(it.name, it.fingerprint.length <= 16) }
    }

    private fun fakeIo(body: String) = object : VpnProbes.Io {
        override fun resolve(name: String) = listOf("10.0.0.1")
        override fun tcp(host: String, port: Int, timeoutMs: Int) {}
        override fun tls(host: String, port: Int, timeoutMs: Int) = "trusted, expires X"
        override fun https(url: String, accept: String, timeoutMs: Int) = body
    }
}
