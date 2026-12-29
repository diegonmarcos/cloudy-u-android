package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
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
 * #2167 Network is two rows on the fleet's shared navbar: VPN = Health | Topo | Tiers | Peers | Keys, Routing = Public | Private | DNS | Caddy; no custom row,
 * and every page of the former Network (test/fixtures/network-2167-before.json) is declared or an alias of a declared page.
 */
class NetworkRows2167Test {
    private val app = FleetFixtures.moduleDir()
    private fun read(p: String) = Json.parseToJsonElement(File(app, p).readText())
    private val ui by lazy { read("build.json").jsonObject["ui"]!!.jsonObject }
    private val before by lazy { read("test/fixtures/network-2167-before.json").jsonObject }
    private fun navOf(sections: String) = NavDecl.parse(sections, ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val nav by lazy { navOf(ui["sections"]!!.toString()) }
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }

    @Test
    fun `the nav shape is the shared two rows with the exact pages in order`() {
        val net = nav.section("network")!!
        assertEquals(SecondRowMode.ManyRows, net.rows)
        assertEquals(listOf("home", "vpn", "routing", "dns", "sso"), net.groups.map { it.id })
        assertEquals(listOf("Home", "VPN", "Reverse Proxy", "DNS", "SSO"), net.groups.map { it.label })
        assertEquals(listOf("ReadMe", "Topo", "Health"), net.groups[0].pages.map { it.label })
        assertEquals(listOf("net_readme", "net", "net_health"), net.groups[0].pages.map { it.id })
        assertEquals(listOf("Status", "VPN Tunnels", "Peers", "Keys", "Magic DNS"), net.groups[1].pages.map { it.label })
        assertEquals(listOf("vpn_status", "vpn_tunnels", "vpn_peers", "vpn_keys", "vpn_magicdns"), net.groups[1].pages.map { it.id })
        assertEquals(listOf("Public Routes", "Private Routes", "HTTPS/TLS", "Caddy"), net.groups[2].pages.map { it.label })
        assertEquals(listOf("rt_public", "rt_private", "rt_tls", "rt_caddy"), net.groups[2].pages.map { it.id })
        assertEquals(listOf("Public Layers", "Private Layers", "Hickory"), net.groups[3].pages.map { it.label })
        assertEquals(listOf("Protocols", "Factors", "Tools", "Products", "Redis"), net.groups[4].pages.map { it.label })
        assertEquals("every page is in a row", net.pages.map { it.id }, net.rowGroups().flatMap { g -> g.pages.map { it.id } })
        assertEquals("one row per group", 5, net.rowGroups().size)
        assertEquals("#2468 the tunnels nest the summary and one page per tier", listOf("vpn_summary", "vpn_t0", "vpn_t1", "vpn_t2", "vpn_t3", "vpn_t4"), net.pages.first { it.id == "vpn_tunnels" }.pages.map { it.id })
        net.pages.filter { it.id != "net" && it.id != "net_health" && it.id != "vpn_tunnels" }.forEach { assertEquals("${it.id} nests no row of its own", emptyList<String>(), it.pages.map { p -> p.id }) }
        assertEquals(listOf("net_repos", "net_containers", "net_hub", "vpn_tiers", "net_wgmesh", "net_network", "net_security"), net.pages.first { it.id == "net" }.pages.map { it.id })
        assertEquals(listOf("vpn_health", "net_health_containers", "net_health_public", "net_health_private"), net.pages.first { it.id == "net_health" }.pages.map { it.id })
        listOf("vpn_probes", "net_c3", "net_dns", "net_public_auth", "net_public_open", "vpn").forEach { assertFalse("$it is gone", net.allPages().any { p -> p.id == it }) }
    }

    @Test
    fun `the page body is drawn by the shared navbar and declares no strip of its own`() {
        val src = File(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt").src().readText()
        val network = src.substring(src.indexOf("class NetworkFragment"), src.indexOf("class FleetConfigsPageFragment").takeIf { it > 0 } ?: src.length).substringBefore("/* #2047 the Services tab")
        assertTrue(network.contains("override fun section() = Declarations.nav.section(\"network\")"))
        assertFalse(network.contains("NavBarTopSecondRow"))
        val routing = listOf("RoutingPages.kt", "RoutingKit.kt", "RoutingTopo.kt").joinToString("\n") { File(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/$it").src().readText() }
        listOf("NavBarTopSecondRow", "PageTabs", "TabRow").forEach { assertFalse("a Routing page draws $it", routing.contains(it)) }
    }

    @Test
    fun `every page of the former Network is declared or an alias of a declared page`() {
        fun walk(a: kotlinx.serialization.json.JsonArray): List<String> = a.flatMap { listOf(it.jsonObject["id"]!!.jsonPrimitive.content) + walk(it.jsonObject["pages"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())) }
        val old = walk(before["nav"]!!.jsonArray)
        assertTrue(old.containsAll(listOf("vpn", "net_public_auth", "net_public_open", "net_c3", "net_dns", "vpn_probes")))
        val net = nav.section("network")!!
        old.forEach { id ->
            val t = C3Nav.resolve(nav, aliases, id)
            assertNotNull("$id resolves nowhere", t)
            assertEquals(id, "network", t!!.section)
            assertTrue("$id resolves to a page the Network tab does not declare (${t.page})", t.page == null || net.allPages().any { it.id == t.page })
        }
        val want = mapOf("vpn" to "vpn_health", "vpn_probes" to "vpn_health", "net_public_auth" to "rt_public", "net_public_open" to "rt_public", "net_c3" to "rt_private", "net_dns" to "rt_dns")
        want.forEach { (id, page) -> assertEquals(id, C3Nav.Target("network", page), C3Nav.resolve(nav, aliases, id)) }
    }

    @Test
    fun `mutation - dropping an alias or a page turns the parity red`() {
        fun lost(sections: String, al: Declarations.Aliases): List<String> {
            val n = navOf(sections)
            return listOf("vpn", "vpn_probes", "net_public_auth", "net_public_open", "net_c3", "net_dns").filter { C3Nav.resolve(n, al, it)?.page.let { p -> p == null || n.section("network")!!.allPages().none { x -> x.id == p } } }
        }
        assertEquals(emptyList<String>(), lost(ui["sections"]!!.toString(), aliases))
        val noAlias = Declarations.parseAliases(ui["aliases"]!!.toString().replace("\"net_c3\":\"network/rt_private\"", "\"net_c3\":\"network/gone\"").replace("\"net_c3\": \"network/rt_private\"", "\"net_c3\": \"network/gone\""))
        assertTrue(lost(ui["sections"]!!.toString(), noAlias).contains("net_c3"))
        val noPage = ui["sections"]!!.toString().replace(Regex("""\{\s*"id"\s*:\s*"rt_dns"[^}]*\},?"""), "")
        assertTrue(lost(noPage, aliases).contains("net_dns"))
    }

    @Test
    fun `the c3 endpoints and the public services of the former pages are all still data of Public and Private`() {
        val pub = before["public_rows"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        val now = read("data/services_public.json").jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }.toSet()
        val mv = before["moves_2178"]!!.jsonObject  // #2178: renamed or retired rows are declared in the fixture, each successor must be a row
        val gone = mv["renamed"]!!.jsonObject.keys + mv["retired"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(now.containsAll(pub - gone))
        assertTrue("moved rows are no longer rows", gone.none { it in now })
        assertTrue("every successor is a row", mv["renamed"]!!.jsonObject.values.all { it.jsonPrimitive.content in now })
        val vpnPages = read("data/vpn_framework.json").jsonObject["pages"]!!.jsonObject
        assertEquals(listOf("vpn_probes"), vpnPages["vpn_health"]!!.jsonObject["include"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertTrue("Probes keeps its own binding", vpnPages.containsKey("vpn_probes"))
    }
}
