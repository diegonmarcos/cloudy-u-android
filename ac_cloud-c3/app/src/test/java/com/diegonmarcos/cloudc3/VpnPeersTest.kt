package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnPeers
import com.diegonmarcos.cloudc3.pages.VpnPeers.Group
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2167 Network > VPN > Peers: Hub | VMs | Devices | Undeclared | Retired from the mesh SoT mirror, and the reconciler's "Not read" is never a zero. */
class VpnPeersTest {
    private val app = FleetFixtures.moduleDir()
    private val decl = VpnPeers.parse(File(app, "data/mesh_peers.json").readText())
    private val fw = VpnFramework.parse(Json.parseToJsonElement(File(app, "data/vpn_framework.json").readText()).jsonObject)
    private val mesh = Json.parseToJsonElement(File(app, "data/mesh.json").readText()).jsonObject

    private fun row(name: String, declared: Boolean = true, role: String = "client") = VpnFramework.PeerRow("wg0", name, "10.0.0.9", role, declared, true, "", 10, "", null, emptyList(), "", "", "", VpnFramework.St.PASS, "ok", false)

    @Test
    fun `the declaration is read, with its schema and the SoT sha`() {
        assertTrue(decl.declared)
        assertEquals(64, decl.sotSha.length)
        assertTrue(decl.schema.startsWith("wg-mesh-peers"))
        assertTrue(decl.peers.any { it.cls == "hub" } && decl.peers.any { it.cls == "vm" } && decl.peers.any { it.cls == "device" } && decl.peers.any { it.status == "retired" })
    }

    @Test
    fun `a row is grouped by the SoT class, an alias finds its peer, an undeclared one is Undeclared, a retired one is Retired`() {
        assertEquals(Group.HUB, VpnPeers.groupOf(row("oci-analytics", role = "hub"), decl))
        assertEquals(Group.VM, VpnPeers.groupOf(row("oci-apps", role = "spoke"), decl))
        assertEquals(Group.DEVICE, VpnPeers.groupOf(row("surface"), decl))          // alias of surface-pro8
        assertEquals(Group.DEVICE, VpnPeers.groupOf(row("termux-galaxy"), decl))   // alias of termux
        assertEquals(Group.UNDECLARED, VpnPeers.groupOf(row("undeclared 10.0.0.99", declared = false, role = ""), decl))
        assertEquals(Group.RETIRED, VpnPeers.groupOf(row("termux-share"), decl))
        assertEquals("CI identity, retiring (step 6)", VpnPeers.badge(row("gha-runner"), decl))
    }

    @Test
    fun `every declared peer of the SoT is reachable in some group of the page, none lost`() {
        val rows = VpnFramework.peers(fw, mesh, VpnFramework.Readings())
        decl.peers.filter { it.status != "standby" }.forEach { p ->   // a standby member (gcp-proxy) is not a peer: the page names it, never lists it
            val live = rows.any { VpnPeers.declPeer(it, decl)?.id == p.id }
            val only = Group.values().any { g -> VpnPeers.declaredOnly(rows, decl, g).any { it.id == p.id } }
            assertTrue("${p.id} is on no group", live || only)
        }
        assertTrue(VpnPeers.declaredOnly(rows, decl, Group.RETIRED).any { it.id == "termux-share" } || rows.any { VpnPeers.declPeer(it, decl)?.id == "termux-share" })
    }

    @Test
    fun `a host with no report is Not read with its error, never zero`() {
        val r = VpnPeers.parseReconcile("""{"undeclared_total":1,"all_read":false,"standby":["gcp-proxy"],"hosts":[
            {"vm":"oci-mail","ok":false,"error":"no report yet"},
            {"vm":"oci-apps","ok":true,"report":{"generated_at":"2026-12-17T10:00:00Z","mode":"report","interfaces":{"wg0":{"undeclared":["AAAAAbbbbbCCCCCdddddEEEEEfffffGGGGGhhhhh="]},"wg-public":{"undeclared":[]}}}}]}""")!!
        val lines = VpnPeers.reconLines(r)
        assertTrue(lines[0], lines[0].contains("Not read: no report yet"))
        assertTrue(lines[1], lines[1].contains("undeclared: 1") && lines[1].contains("as of 2026-12-17T10:00:00Z"))
        assertEquals(null, VpnPeers.parseReconcile("not json"))
    }
}
