package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.NestedPages
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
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
 * #2047 field parity against main BEFORE the reorg (test/fixtures/nav-2047-before.json, captured from main and never regenerated):
 * the Obsv / Topo / Logs renames and moves (and the Projects, Mail-Topo and Analytics ships after them) are rename/move only (rule 16).
 * Every page of the baseline is still declared under its own id, or resolves through ui.aliases to a declared place; a label differs
 * only by a rename listed in [RENAMED]; every nav_views declaration (the containers each old Services page listed) is unchanged.
 * Each property is proven red by a mutation of the live declaration.
 */
class NavParity2047Test {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(p: String) = Json.parseToJsonElement(File(appDir(), p).readText())
    private val ui by lazy { read("build.json").jsonObject["ui"]!!.jsonObject }
    private val before by lazy { read("test/fixtures/nav-2047-before.json").jsonObject }
    private fun navOf(sections: String) =
        NavDecl.parse(sections, ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val nav by lazy { navOf(ui["sections"]!!.toString()) }
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }

    /** The owner-named renames of #2047 (id -> new label). Nothing else may change a label. */
    private val RENAMED = mapOf("storage" to "Object Buckets",   // #2469 one Storage page per kind
        "ops" to "Obsv", "net" to "Topo", "obs" to "Logs", "services" to "Projects", "mail" to "Mail-Topo",
        // #2218 the owner-named renames of Network: Tiers is VPN Tiers (Home > Topo), Health is VPN (Home > Health), Mesh WG WS CF1 is Mesh
        "vpn_tiers" to "VPN Tiers", "vpn_health" to "VPN", "net_wgmesh" to "Mesh")

    private data class Old(val section: String, val id: String, val label: String)
    private val old by lazy {
        before["pages"]!!.jsonArray.map { it.jsonObject }.map { Old(it["section"]!!.jsonPrimitive.content, it["id"]!!.jsonPrimitive.content, it["label"]!!.jsonPrimitive.content) }
    }

    /** Every baseline page or section that is neither declared under its id nor resolvable to a declared place, or whose label changed unnamed. */
    private fun lost(n: NavDecl): List<String> {
        val pages = n.sections.flatMap { s -> s.allPages().map { it.id to it.label } }.toMap()
        val secs = n.sections.associate { it.id to it.label }
        return old.mapNotNull { o ->
            val isSection = o.id == o.section
            val label = if (isSection) secs[o.id] else pages[o.id]
            when {
                label != null && (label == o.label || RENAMED[o.id] == label || Unix2276.label(o.id, o.label) == label) -> null
                label != null -> "${o.id}: label '${o.label}' became '$label' (not a named rename)"
                else -> {
                    val t = C3Nav.resolve(n, aliases, o.id)
                    if (t != null && n.section(t.section) != null && (t.page == null || n.section(t.section)!!.allPages().any { it.id == t.page })) null
                    else "${o.section}/${o.id} (${o.label}) is gone and resolves nowhere"
                }
            }
        }
    }

    @Test
    fun `every page of main before #2047 is still declared or aliased, with only the named renames`() {
        assertTrue("the baseline holds the whole nav", old.size > 150)
        assertEquals(emptyList<String>(), lost(nav))
    }

    @Test
    fun `mutation - dropping a moved page or renaming one unnamed turns the parity red`() {
        // drop Topo's Routes page (net_network) from the live declaration
        val dropped = ui["sections"]!!.toString().replace(Regex("""\{\s*"id"\s*:\s*"net_network"[^}]*\},?"""), "")
        assertTrue("the mutation applied", !dropped.contains("\"net_network\""))
        assertTrue("dropping Routes must go red", lost(navOf(dropped)).any { it.contains("net_network") })
        val relabelled = ui["sections"]!!.toString().replace(Regex(""""label"\s*:\s*"Topology-Inbound""""), "\"label\":\"Inbound\"")
        assertTrue("an unnamed label change must go red", lost(navOf(relabelled)).isNotEmpty())
    }

    @Test
    fun `the containers every old Services page listed are declared unchanged`() {
        val now = read("data/ops_maps.json").jsonObject["nav_views"]!!.jsonObject
        val was = before["nav_views"]!!.jsonObject
        was.forEach { (k, v) -> assertEquals("nav_views.$k changed", v, now[k]) }
    }

    @Test
    fun `#2047 Ops is Obsv with Health and Logs, Topo is the first VPN page before Tiers, ids unchanged`() {
        val ops = nav.section("ops")!!
        assertEquals("Obsv", ops.label)
        assertFalse("Network left Obsv", ops.pages.any { it.id == "net" })
        assertEquals("Logs", ops.pages.first { it.id == "obs" }.label)
        assertEquals("Health", ops.pages.first { it.id == "ops_health" }.label)
        // #2167 the VPN row of the two-row Network tab: Health | Topo | Tiers | Peers | Keys (flat pages); Topo nests Hub, then the three #2047 pages
        // #2218 Topo moved to the Home row: ReadMe | Topo | Health; Topo nests Repos, Containers, Hub, VPN Tiers, then the three #2047 pages
        val home = nav.section("network")!!.groups.first { it.id == "home" }
        assertEquals(listOf("net_readme", "net", "net_health"), home.pages.map { it.id })
        assertEquals("Topo", home.pages[1].label)
        assertEquals(listOf("net_repos", "net_containers", "net_hub", "vpn_tiers", "net_wgmesh", "net_network", "net_security"), home.pages[1].pages.map { it.id })
        // deep links to the moved pages land on the Network tab
        listOf("net", "topo", "net_wgmesh", "net_network", "net_security", "net_wg", "net_mesh", "net_auth", "mesh").forEach {
            assertEquals(it, "network", C3Nav.resolve(nav, aliases, it)?.section)
        }
    }

    @Test
    fun `#2047 Obsv gains Analytics after Health and Logs - #2105 Matomo and Umami are its data sources, not sub-pages`() {
        val ops = nav.section("ops")!!
        assertEquals(listOf("alerts", "ops_health", "self_healing", "analytics", "obs"), ops.pages.map { it.id })  // #2206 Alerts | Health | Analytics | Logs (AlertsRenderTest: Obsv parity)
        val an = ops.pages.first { it.id == "analytics" }
        assertEquals("Analytics", an.label)
        // #2105 one console: no sub-page strip; Matomo, Umami and Both are the declared source selector
        assertEquals(emptyList<String>(), an.pages.map { it.id })
        val console = com.diegonmarcos.cloudc3.pages.AnalyticsConsole.parse(com.diegonmarcos.cloudc3.pages.AnalyticsConsole.page(ui["sections"]))
        assertEquals(listOf("matomo", "umami", "both"), console.sources.map { it.id })
        assertEquals(listOf("Matomo", "Umami"), console.sources.take(2).map { it.label })
        // the former sub-page ids still land on Obsv > Analytics (deep links, saved tabs)
        listOf("analytics_matomo", "analytics_umami").forEach {
            val t = C3Nav.resolve(nav, aliases, it)
            assertEquals(it, "ops", t?.section); assertEquals(it, "analytics", t?.page)
        }
    }

    @Test
    fun `the nested strip helpers find a page any depth down`() {
        val tree = listOf(NavPage("vpn", "VPN", "ic_wg", pages = listOf(NavPage("net", "Topo", "ic_wg", pages = listOf(NavPage("net_network", "Routes", "ic_wg"))), NavPage("vpn_tiers", "Tiers", "ic_wg"))))
        assertTrue(NestedPages.holds(tree, "net_network"))
        assertFalse(NestedPages.holds(tree, "nope"))
        assertFalse(NestedPages.holds(tree, null))
        assertEquals("net", NestedPages.childToward(tree.first().pages, "net_network")?.id)
        assertEquals("vpn_tiers", NestedPages.childToward(tree.first().pages, "vpn_tiers")?.id)
        assertNotNull(nav.section("network")!!.path("net_security").firstOrNull { it.id == "net" })
    }
}
