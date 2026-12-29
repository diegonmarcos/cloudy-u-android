package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnDns
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnStatus
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2468 Network > VPN: Status first, VPN Tunnels (Summary, T0-T4), Peers, Keys, Magic DNS last; the pure models over the declarations. */
class Vpn2468Test {
    private val dir = FleetFixtures.moduleDir()
    private fun read(p: String) = Json.parseToJsonElement(File(dir, p).readText()).jsonObject
    private val d = VpnFramework.parse(read("data/vpn_framework.json"))
    private val mesh = read("data/mesh.json")
    private val now = 1_800_000_000_000L
    private val link = VpnFramework.Link(true, true, listOf("10.0.0.9"), listOf("10.0.0.0/24"), 1380, now)

    @Test
    fun `the VPN row is in order and the tier pages moved under VPN Tunnels keep their ids and labels`() {
        val net = Declarations.nav.section("network")!!
        assertEquals(listOf("vpn_status", "vpn_tunnels", "vpn_peers", "vpn_keys", "vpn_magicdns"), net.groups.first { it.id == "vpn" }.pages.map { it.id })
        val kids = net.pages.first { it.id == "vpn_tunnels" }.pages
        assertEquals(listOf("vpn_summary", "vpn_t0", "vpn_t1", "vpn_t2", "vpn_t3", "vpn_t4"), kids.map { it.id })
        assertEquals(listOf("T0 Underlay", "T1 Direct UDP", "T2 wstunnel", "T3 CF Zero Trust"), kids.subList(1, 5).map { it.label })
        kids.drop(1).forEach { assertEquals(it.id.removePrefix("vpn_").uppercase(), d.page(it.id.removePrefix("vpn_"))!!.tier) }
    }

    @Test
    fun `the summary table and T4 are the declaration's`() {
        assertEquals(d.tiers.map { it.id }, d.tierSummary.map { it.tier })
        assertTrue(d.tierSummary.all { it.name.isNotBlank() && it.transport.isNotBlank() && it.carries.isNotBlank() })
        assertEquals(listOf("T1", "T2", "T3", "T4"), d.fallbackOrder)
        assertEquals(2, d.summaryNotes.size)
        assertTrue(!d.tier("T4")!!.provisioned)
        val cells = VpnFramework.evaluate(d, VpnFramework.Readings()).filter { it.tier == "T4" }
        assertEquals(2, cells.size)
        assertTrue(cells.all { it.state == VpnFramework.St.NOT_PROVISIONED })
    }

    @Test
    fun `the status diagram never draws an unread thing green or red`() {
        val r = VpnFramework.Readings()
        val nodes = VpnStatus.diagram(d, r, VpnFramework.evaluate(d, r), VpnFramework.peers(d, mesh, r), VpnFramework.BOTH)
        assertEquals(listOf("device", "underlay", "tier") + d.meshes.map { "hub_${it.id}" } + d.meshes.map { "mesh_${it.id}" }, nodes.map { it.id })
        assertTrue(nodes.toString(), nodes.none { it.ink == "up" || it.ink == "bad" })
        val up = r.copy(link = link, nowMs = now)
        assertEquals("up", VpnStatus.diagram(d, up, VpnFramework.evaluate(d, up), emptyList(), VpnFramework.BOTH).first().ink)
        val down = r.copy(link = link.copy(vpn = false))
        assertEquals("bad", VpnStatus.diagram(d, down, VpnFramework.evaluate(d, down), emptyList(), VpnFramework.BOTH).first().ink)
    }

    @Test
    fun `the active tier is what the hub sees of this phone, and only its changes are events`() {
        val r = VpnFramework.Readings(listOf(NetLive.WgVm("oci-analytics", listOf(NetLive.WgPeer("203.0.113.7:4", listOf("10.0.0.9/32"), "5 seconds ago", "1 KiB")))), "", now, link = link, nowMs = now)
        assertEquals("T1", VpnStatus.activeTier(d, r, VpnFramework.peers(d, mesh, r)))
        var log = VpnStatus.record("", "T1", 1)
        assertTrue(VpnStatus.events(log).isEmpty())
        assertEquals(log, VpnStatus.record(log, "", 2))
        assertEquals(log, VpnStatus.record(log, "T1", 3))
        log = VpnStatus.record(log, "T2", 4)
        assertEquals(listOf(VpnStatus.Event(4, "T1", "T2")), VpnStatus.events(log))
        repeat(80) { log = VpnStatus.record(log, if (it % 2 == 0) "T1" else "T2", 10L + it) }
        assertEquals(50, VpnStatus.events(log).size)
    }

    @Test
    fun `magic DNS reads the declared profiles - exit nodes per family, subnet routes, no invented search domain`() {
        val split = d.profiles.first { it.id == "v4-split" }
        assertTrue(split.peers.flatMap { it.routes }.isNotEmpty())
        assertTrue(VpnDns.exitNodes(split, v6 = false).isEmpty())
        assertTrue(VpnDns.exitNodes(split, v6 = true).isNotEmpty())
        assertTrue(VpnDns.subnetRoutes(d, split).any { it.second.endsWith("/96") })
        val full = d.profiles.first { it.id == "v4-full" }
        assertTrue(VpnDns.exitNodes(full, v6 = false).isNotEmpty())
        d.profiles.forEach { assertTrue(VpnDns.searchDomains(it).isEmpty()) }
        assertEquals(listOf("lan.example"), VpnDns.searchDomains(split.copy(dns = listOf("10.0.0.1", "lan.example"))))
    }
}
