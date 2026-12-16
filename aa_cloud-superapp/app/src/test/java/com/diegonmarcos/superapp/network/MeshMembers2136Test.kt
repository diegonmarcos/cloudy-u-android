package com.diegonmarcos.superapp.network

import com.diegonmarcos.superapp.network.MeshMembers.DIRECT
import com.diegonmarcos.superapp.network.MeshMembers.HUB_UNREAD
import com.diegonmarcos.superapp.network.MeshMembers.VIA_HUB
import com.diegonmarcos.superapp.network.NetworkBadgeModel.PeerRow
import com.diegonmarcos.superapp.network.NetworkBadgeModel.Snapshot
import com.diegonmarcos.superapp.notificationcenter.CardGraphic
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2136 the Mesh card lists every declared mesh member, not only the phone's own tunnel peers.
 *   M1 the declared roster is in the owner's order: oci-apps, oci-analytics, oci-mail, gcp-vm, surface-pro-8, samsung-s21+, then the rest
 *   M2 the hub's wg show (GET /security/wireguard) parses into peers with handshake age and transfer
 *   M3 the merge: the phone's own peers read direct, the other members via the hub, an unread hub says so, extra own peers are kept
 *   M4 a member declared relaunching is grey with that word, never red and never "(retired)"
 *   M5 the card's graphic carries the path of every row; the collapsed card keeps the first three (oci-apps, oci-analytics, oci-mail)
 */
class MeshMembers2136Test {
    private val now = 10_000_000L
    private val decl: JSONObject = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("mesh_page").getJSONObject("fleet_peers")
    private val roster = MeshMembers.parseMembers(decl.toString())

    @Test fun `M1 the declared roster is in the declared order`() {
        assertEquals(listOf("oci-apps", "oci-analytics", "oci-mail", "gcp-vm", "surface-pro-8", "samsung-s21+"), roster.take(6).map { it.name })
        assertTrue("every other declared member follows", roster.size > 6)
        assertEquals(roster.map { it.order }, roster.map { it.order }.sorted())
        assertEquals(listOf("oci-analytics"), MeshMembers.hubVms(decl.toString()))
        assertEquals("relaunching", roster.first { it.name == "gcp-vm" }.state)
        assertTrue("every member has an address the hub's wg show can be matched on", roster.all { it.ips.isNotEmpty() })
    }

    private val wg = """[
      {"vm":"oci-analytics","ok":true,"error":null,"interface":"wg0","interfaces":["wg0","wg-public"],"peers":[
        {"interface":"wg0","endpoint":"1.2.3.4:5","allowedIps":"10.0.0.6/32","latestHandshake":"20 seconds ago","transfer":"1.00 KiB received, 3.00 KiB sent","handshake_age_s":20,"public_key_fp":""},
        {"interface":"wg-public","endpoint":"1.2.3.4:6","allowedIps":"10.1.0.4/32, fd0c:1d01::4/128","latestHandshake":"5 minutes ago","transfer":"1 MiB received, 1 MiB sent","handshake_age_s":300,"public_key_fp":""},
        {"interface":"wg0","endpoint":"","allowedIps":"10.0.0.5/32","latestHandshake":"","transfer":"","handshake_age_s":null,"public_key_fp":""}]},
      {"vm":"oci-mail","ok":false,"error":"ssh failed","interface":null,"interfaces":[],"peers":[],"interface_keys":[]}]"""

    @Test fun `M2 the hub's wg show parses`() {
        val h = MeshMembers.parseHub(wg, listOf("oci-analytics"), now)!!
        assertEquals(now, h.atMs); assertEquals(3, h.peers.size)
        assertEquals(listOf("10.0.0.6"), h.peers[0].allowedIps); assertEquals(listOf("10.1.0.4", "fd0c:1d01::4"), h.peers[1].allowedIps)
        assertEquals(20L, h.peers[0].handshakeAgeS); assertNull(h.peers[2].handshakeAgeS)
        assertEquals(4096L, h.peers[0].bytes); assertEquals(2L * 1024 * 1024, h.peers[1].bytes); assertEquals(0L, h.peers[2].bytes)
        assertNull("a hub that did not answer is no read", MeshMembers.parseHub(wg, listOf("oci-mail"), now))
        assertNull(MeshMembers.parseHub("not json", listOf("oci-analytics"), now))
    }

    private fun direct(name: String, mesh: String, hs: Long, rx: Long = 0, tx: Long = 0) =
        PeerRow("peer-x", "e", "a", hs, rx, tx, fleetName = name, mesh = mesh)

    @Test fun `M3 own peers are read direct, the others via the hub`() {
        val hub = MeshMembers.parseHub(wg, listOf("oci-analytics"), now)
        val rows = MeshMembers.merge(roster, listOf(direct("oci-analytics", "wg0", now - 7_000, 10, 20), direct("oci-analytics", "wg-public", now - 3_000, 1, 1)), hub, true, now)
        assertEquals(roster.map { it.name } , rows.take(roster.size).map { it.name })
        val apps = rows[0]; val ana = rows[1]; val mail = rows[2]; val surface = rows[4]
        assertEquals(VIA_HUB, apps.path); assertEquals(now - 20_000, apps.handshakeMs)
        assertEquals("the newest of its two addresses, traffic summed", 4096L + 2L * 1024 * 1024, apps.bytes)
        assertEquals(DIRECT, ana.path); assertEquals(now - 3_000, ana.handshakeMs); assertEquals(32L, ana.bytes); assertEquals("wg0+wg-public", ana.mesh)
        assertEquals("a member the hub lists no peer for", 0L, mail.handshakeMs); assertNull(mail.bytes); assertEquals(VIA_HUB, mail.path)
        assertEquals("a peer with no handshake yet", 0L, surface.handshakeMs); assertEquals(VIA_HUB, surface.path)
    }

    @Test fun `M3 an unread hub is named, and an own peer no member explains is kept`() {
        val rows = MeshMembers.merge(roster, listOf(direct("oci-analytics", "wg0", now - 1_000), direct("", "wg0", now - 1_000)), null, true, now)
        assertEquals(HUB_UNREAD, rows[0].path); assertEquals(DIRECT, rows[1].path)
        assertEquals("peer-x", rows.last().name); assertEquals(roster.size + 1, rows.size)
        assertEquals("unread", MeshMembers.ageText(0, now, unread = true)); assertEquals("never", MeshMembers.ageText(0, now, false)); assertEquals("7 s", MeshMembers.ageText(now - 7_000, now, false))
    }

    private fun snap(connected: Boolean, rows: List<MeshMembers.Row>) = Snapshot(true, connected, "wg-mesh", nowMs = now, members = rows)

    @Test fun `M4 a relaunching member is grey with its word, never red or retired`() {
        val r = MeshMembers.Row("gcp-vm", 40, "relaunching", MeshMembers.VIA_HUB, now - 5_000_000, 5L)
        val g = NetworkBadgeModel.graphic(snap(true, listOf(r))) as CardGraphic.PeerRows
        assertEquals(CardGraphic.GREY, g.peers.single().color); assertEquals("(relaunching)", g.peers.single().note)
        assertTrue(!g.peers.single().note.contains("retired"))
        val active = r.copy(state = "active")
        assertEquals("once the VM is a normal member the age decides", CardGraphic.RED, (NetworkBadgeModel.graphic(snap(true, listOf(active))) as CardGraphic.PeerRows).peers.single().color)
    }

    @Test fun `M5 the graphic is one row per member with its path, the collapsed card keeps three`() {
        val hub = MeshMembers.parseHub(wg, listOf("oci-analytics"), now)
        val rows = MeshMembers.merge(roster, listOf(direct("oci-analytics", "wg0", now - 7_000)), hub, true, now).map { it.copy(rates = listOf(1.0, 2.0)) }
        val g = NetworkBadgeModel.graphic(snap(true, rows)) as CardGraphic.PeerRows
        assertEquals(roster.size, g.peers.size)
        assertEquals(listOf("oci-apps", "oci-analytics", "oci-mail"), g.shown(CardGraphic.COLLAPSED_MAX).map { it.name })
        assertEquals(roster.size - 3, g.hidden(CardGraphic.COLLAPSED_MAX))
        assertEquals(listOf(VIA_HUB, DIRECT, VIA_HUB), g.peers.take(3).map { it.path })
        assertEquals(CardGraphic.GREEN, g.peers[0].color)   // 20 s old at the hub: fresh
        assertEquals(CardGraphic.GREEN, g.peers[1].color); assertEquals(listOf(0.5f, 1f), g.peers[0].spark)
        val back = CardGraphic.decode(CardGraphic.encode(g)) as CardGraphic.PeerRows
        assertEquals(g, back); assertNotNull(back.peers[0].path)
        assertEquals(CardGraphic.GREY, (NetworkBadgeModel.graphic(snap(false, rows)) as CardGraphic.PeerRows).peers[0].color)
    }
}
