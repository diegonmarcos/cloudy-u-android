package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.NavViews
import com.diegonmarcos.cloudc3.pages.VpnTags
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2012 the nav-parity test: the full nav reorg (new bar Infra | Network | Services | Home | Containers | Stores | Ops, the new Network and
 * Services tabs, the Ops Network merges) lost NOTHING but the two merges the owner named, and every page the in-page sections and the
 * Services pages declare resolves to a real body. Runs against this repository's own build.json and its data files.
 */
class NavParityTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(p: String) = Json.parseToJsonElement(File(appDir(), p).readText())
    private val ui by lazy { read("build.json").jsonObject["ui"]!!.jsonObject }
    private val opsMaps by lazy { read("data/ops_maps.json").jsonObject }
    private val nav by lazy {
        NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    }
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }
    private val pub by lazy { read("data/services_public.json").jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content to it.jsonObject["auth"]!!.jsonPrimitive.content } }
    private val all by lazy { read("data/containers_declared.json").jsonObject["containers"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content } }
    private fun names(id: String) = NavViews.names(opsMaps, id, pub, all)

    /** Every page id the app showed before #2012 (Ops Network + the #2011 VPN group), each with where it must be reachable now. */
    private val before = mapOf(
        "net_wg" to "net_wgmesh", "net_mesh" to "net_wgmesh", "net_auth" to "net_security", "net_security" to "net_security", "net_network" to "net_network",
        "net_dns" to "rt_dns", "vpn_tiers" to "vpn_tiers", "vpn_health" to "vpn_health", "vpn_peers" to "vpn_peers", "vpn_probes" to "vpn_health", "vpn_keys" to "vpn_keys",   // #2167 DNS & Caddy is Routing > DNS, Probes a section of Health
    )

    @Test
    fun `every pre-reorg Network page is still reachable, as a page or as an in-page section of its merged page`() {
        val declared = nav.sections.flatMap { s -> s.allPages().map { it.id } }.toSet()
        before.forEach { (old, home) ->
            assertTrue("$old (was an Ops page) is lost: it should be $home or a section of it", home in declared && (old in declared || old in NavViews.tabs(opsMaps, home).map { it.id } || aliases.pages[old]?.endsWith("/$home") == true))
        }
        assertEquals(listOf("net_wg", "net_mesh", "ws", "cf1"), NavViews.tabs(opsMaps, "net_wgmesh").map { it.id })
        assertEquals(listOf("Wg", "Mesh", "Ws fallback", "Zero Trust CF One"), NavViews.tabs(opsMaps, "net_wgmesh").map { it.label })
        assertEquals(listOf("net_auth", "net_security"), NavViews.tabs(opsMaps, "net_security").map { it.id })
    }

    @Test
    fun `every old Network id resolves through the aliases or the declaration to a declared place`() {
        before.keys.forEach { old ->
            val t = C3Nav.resolve(nav, aliases, old)
            assertTrue("$old resolves to nothing", t != null)
            val page = t!!.page
            assertTrue("$old resolves to ${t.section}/$page which is not declared", page == null || nav.section(t.section)!!.allPages().any { it.id == page })
        }
        assertEquals(Target("network", "vpn_keys"), C3Nav.resolve(nav, aliases, "vpn_keys"))
        assertEquals(Target("network", "rt_dns"), C3Nav.resolve(nav, aliases, "net_dns"))
    }

    @Test
    fun `in-page sections are real pages and the tier sections are views the VPN page draws`() {
        listOf("net_wgmesh", "net_security").flatMap { NavViews.tabs(opsMaps, it) }.forEach { t ->
            when (t.kind) {
                "net" -> assertTrue("${t.id} has no viewers.pages entry", opsMaps["viewers"]!!.jsonObject["pages"]!!.jsonObject.containsKey(t.id))
                "vpn" -> assertTrue("${t.id} is no VPN tier view", t.id in VpnTags.TIER_VIEWS)
                else -> error("unknown section kind ${t.kind}")
            }
        }
    }

    @Test
    fun `Public Auth and Public Open together are every public service, once`() {
        val a = names("net_public_auth"); val o = names("net_public_open")
        assertEquals("a public service has an auth tier neither page names", pub.map { it.first }.toSet(), a + o)
        assertTrue("a service is on both pages", a.intersect(o).isEmpty())
        assertTrue(a.isNotEmpty() && o.isNotEmpty())
    }

    @Test
    fun `every Services page shows rows, Others takes the unclaimed public services, and Network is a link to a declared page`() {
        // #2047 the Services tab is Projects > Unix > Cloudy > Services, same ids
        val svc = nav.section("projects")!!.allPages().first { it.id == "prj-unix-cloudy_docs_services" }
        svc.pages.filter { it.id != "svc_network_docs" && it.id != "svc_agi_docs" }.forEach { assertTrue("${it.id} names no container that exists", names(it.id).any { n -> n in all || pub.any { p -> p.first == n } }) }
        val claimed = listOf("svc_drive", "svc_mail", "svc_chat", "svc_analytics", "svc_dns", "svc_c3").flatMap { names(it) }.toSet()
        assertEquals(pub.map { it.first }.filter { it !in claimed }.toSet(), names("svc_others").intersect(pub.map { it.first }.toSet()))
        val link = NavViews.link(opsMaps, "svc_network")
        assertEquals("page:network/vpn", link)
        val place = C3Nav.resolve(nav, aliases, link.substringAfter("page:").substringAfter('/'))
        assertEquals("#2167 the old VPN id is an alias of Health", Target("network", "vpn_health"), place)
    }

    @Test
    fun `the bar holds the six sections (#2250 Topology is under Infra, Diagrams) and the old five are all still sections`() {
        assertEquals(listOf("infra", "network", "projects", "home", "agi", "stores", "ops"), nav.bottomNav)
        listOf("infra", "stores", "home", "topology", "ops", "configs", "projects").forEach { assertTrue("$it was dropped", nav.section(it) != null) }
        assertEquals(emptyList<String>(), nav.problems())
        assertEquals(emptyList<String>(), nav.iconProblems())
    }
}
