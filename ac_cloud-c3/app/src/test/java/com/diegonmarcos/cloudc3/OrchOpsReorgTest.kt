package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1942 the Stores / Ops reorg (rule 16: a reorg keeps every page). [BEFORE] lists every page and sub-page of the old Ops and Observ
 * tabs with its new place; [parity] reports what the current nav no longer reaches, and the mutation test proves a dropped page turns it red.
 */
class OrchOpsReorgTest {

    private fun ui(): JsonObject {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    }

    private val nav: NavDecl by lazy {
        val u = ui()
        NavDecl.parse(u["sections"]!!.toString(), u["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, u["default_section"]!!.jsonPrimitive.content)
    }
    private val aliases: Declarations.Aliases by lazy { Declarations.parseAliases(ui()["aliases"]!!.toString()) }

    /** Old place "section/page" -> new place "section/page" (a section id alone for a whole tab or group that became a tab). */
    private val BEFORE: Map<String, String> = linkedMapOf(
        // #2012 the two merges the owner named (WireGuard + WG Mesh -> Mesh WG WS CF1, Auth + Security -> Security) and the two moves (DNS & Caddy and the #2011 VPN pillars -> the Network tab)
        // #2047 Ops > Network is Network > VPN > Topo (same ids)
        "ops/net" to "network/net", "ops/net_wg" to "network/net_wgmesh", "ops/net_mesh" to "network/net_wgmesh", "ops/net_auth" to "network/net_security", "ops/net_dns" to "network/net_dns",
        "ops/net_network" to "network/net_network", "ops/net_security" to "network/net_security", "ops/net_wgmesh" to "network/net_wgmesh",
        "ops/vpn" to "network/vpn", "ops/vpn_tiers" to "network/vpn_tiers", "ops/vpn_health" to "network/vpn_health", "ops/vpn_peers" to "network/vpn_peers",
        "ops/vpn_probes" to "network/vpn_probes", "ops/vpn_keys" to "network/vpn_keys",
        // #2047 Ops > Mail is Mail-Topo under Projects > Unix > Cloudy > Services > Mail (same ids)
        "ops/mail" to "projects/mail", "ops/mail_tables" to "projects/mail_tables", "ops/mail_topology_inbound" to "projects/mail_topology_inbound",
        "ops/mail_topology_outbound" to "projects/mail_topology_outbound", "ops/mail_map" to "projects/mail_tables",
        "ops/orch" to "stores", "ops/orch_flow" to "stores/stores_home",
        // #1954 what is deployed (the Service and Declared pages) is in the Containers Table; the Release page is the Graph of the one GH Releases page
        "ops/orch_service" to "containers/all_table",
        "ops/orch_infrastructure" to "containers/all_table", "ops/orch_orchestration" to "containers/all_table",
        "ops/orch_release" to "stores/stores_gh_releases", "ops/orch_agents" to "stores/stores_agents",
        "ops/ops_health" to "ops/ops_health", "ops/ops_health_uptime" to "ops/ops_health_uptime", "ops/ops_health_tests" to "ops/ops_health_tests",
        "ops/obs" to "ops/obs", "ops/obs_logs" to "ops/obs_logs", "ops/obs_metrics" to "ops/ops_health_metrics", "ops/obs_alerts" to "ops/alerts_alerts", "ops/obs_notify" to "ops/alerts_notify",
        "observ" to "ops", "observ/observability" to "ops/alerts_stack", "observ/health" to "ops/ops_health_health",
        "observ/dagu" to "stores/stores_dagu", "observ/mesh" to "network/net_wgmesh",
    )

    /** The places a nav declares, as "section", "section/page" for every top and nested page. */
    private fun places(n: NavDecl): Set<String> = n.sections.flatMap { s -> listOf(s.id) + s.allPages().map { "${s.id}/${it.id}" } }.toSet()

    /** Every BEFORE entry whose new place is not in [declared]. */
    private fun parity(declared: Set<String>): List<String> = BEFORE.filterValues { it !in declared }.keys.toList()

    @Test
    fun `every page and sub-page of the old Ops and Observ tabs is still declared at its new place`() {
        assertEquals(emptyList<String>(), parity(places(nav)))
    }

    @Test
    fun `mutation - dropping any single moved page turns the parity red`() {
        val all = places(nav)
        BEFORE.values.toSet().forEach { assertTrue("parity must go red without $it", parity(all - it).isNotEmpty()) }
    }

    @Test
    fun `every old page id still resolves through the aliases to its new place`() {
        val moved = mapOf(
            "observability" to Target("ops", "alerts_stack"), "health" to Target("ops", "ops_health_health"), "dagu" to Target("stores", "stores_dagu"),
            "mesh" to Target("network", "net_wgmesh"), "net_mesh" to Target("network", "net_wgmesh"), "net_wg" to Target("network", "net_wgmesh"), "net_auth" to Target("network", "net_security"),
            "net" to Target("network", "net"), "topo" to Target("network", "net"), "net_wgmesh" to Target("network", "net_wgmesh"), "net_network" to Target("network", "net_network"), "net_security" to Target("network", "net_security"),
            "net_dns" to Target("network", "net_dns"), "vpn" to Target("network", "vpn"), "vpn_keys" to Target("network", "vpn_keys"), "vpn_tiers" to Target("network", "vpn_tiers"), "service" to Target("containers", "all_table"), "infrastructure" to Target("containers", "all_table"), "orch_infrastructure" to Target("containers", "all_table"),
            "orchestration" to Target("containers", "all_table"), "release" to Target("stores", "stores_gh_releases"), "agents" to Target("stores", "stores_agents"),
            "orch_service" to Target("containers", "all_table"), "orch_orchestration" to Target("containers", "all_table"), "orch_release" to Target("stores", "stores_gh_releases"),
            "network" to Target("network"), "observ" to Target("ops"), "mail_map" to Target("projects", "mail_tables"), "mail" to Target("projects", "mail"), "mail_tables" to Target("projects", "mail_tables"), "services" to Target("projects"),
        )
        moved.forEach { (old, to) -> assertEquals(old, to, C3Nav.resolve(nav, aliases, old)) }
    }

    @Test
    fun `Stores is the second bottom tab with the orchestration pages, Dagu, the release table and the GHCR table`() {
        assertEquals(listOf("infra", "network", "projects", "home", "containers", "stores", "ops"), nav.bottomNav)
        assertNull("observ is off the bar and no longer a section", nav.section("observ"))
        assertEquals(
            listOf("stores_factory", "stores_registry", "stores_matrix", "stores_artifact", "stores_host", "stores_builds", "stores_installs", "stores_home", "stores_workflows", "stores_deploys", "stores_gh_releases", "stores_ghcr", "stores_dagu", "stores_agents"),
            nav.section("stores")!!.pages.map { it.id },
        )
    }

    @Test
    fun `#1972 Stores has no Infrastructure page and its old ids resolve to Containers, where the deployed state is`() {
        assertFalse("orch_infrastructure is back in Stores", nav.section("stores")!!.pages.any { it.id == "orch_infrastructure" })
        assertEquals(Target("containers", "all_table"), C3Nav.resolve(nav, aliases, "orch_infrastructure"))
        assertEquals(Target("containers", "all_table"), C3Nav.resolve(nav, aliases, "infrastructure"))
        assertEquals("Stores has the seven #1954 pages, the two #2137 progress pages and the #2149 factory pages (Floor, Registry, Matrix, By artifact, By host)", 14, nav.section("stores")!!.pages.size)
    }

    private fun orchSection() = ui()["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }
    private fun orchGroups() = orchSection()["groups"]!!.jsonArray.map { it.jsonObject }
    private fun groupPages(g: JsonObject) = g["pages"]!!.jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun `#1954 every Stores page appears exactly once, in Progress, Pipeline, Registries or CI-CD`() {
        val groups = orchGroups()
        assertEquals(listOf("Factory", "Progress", "Pipeline", "Registries", "CI/CD"), groups.map { it["label"]!!.jsonPrimitive.content })
        assertEquals(listOf("stores_factory", "stores_registry", "stores_matrix", "stores_artifact", "stores_host"), groupPages(groups[0]))
        assertEquals(listOf("stores_builds", "stores_installs"), groupPages(groups[1]))
        assertEquals(listOf("stores_home", "stores_workflows", "stores_deploys"), groupPages(groups[2]))
        assertEquals(listOf("stores_gh_releases", "stores_ghcr"), groupPages(groups[3]))
        assertEquals(listOf("stores_dagu", "stores_agents"), groupPages(groups[4]))
        val declared = nav.section("stores")!!.pages.map { it.id }
        val inGroups = groups.flatMap { groupPages(it) }
        assertEquals("a page is declared once", declared.size, declared.toSet().size)
        assertEquals("a page is in the groups once", inGroups.size, inGroups.toSet().size)
        assertEquals("every declared page is in a group and every group page is declared", declared.sorted(), inGroups.sorted())
        // a dataset (what a page shows) is on exactly one Stores page: no second page lists the same thing
        val sets = orchSection()["pages"]!!.jsonArray.map { it.jsonObject }.flatMap { pg -> (pg["datasets"]?.jsonArray.orEmpty()).map { it.jsonPrimitive.content to pg["id"]!!.jsonPrimitive.content } }
        assertTrue("every Stores page declares what it shows", orchSection()["pages"]!!.jsonArray.all { it.jsonObject["datasets"]?.jsonArray?.isNotEmpty() == true })
        assertEquals("a dataset is listed on two Stores pages: " + sets.groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }, sets.size, sets.map { it.first }.toSet().size)
    }

    @Test
    fun `#1954 Home is the first of the Pipeline group (#2137 Progress is the group before it), and its flow is declared`() {
        assertEquals("stores_factory", nav.section("stores")!!.pages.first().id)
        assertEquals("stores_home", groupPages(orchGroups()[2]).first())
        val flow = Declarations.orchFlow
        assertEquals(listOf("sources", "workflows", "builds", "registries", "deploys", "running"), flow.stages.map { it.id })
        assertTrue("Home is reachable by id", C3Nav.resolve(nav, aliases, "stores_home") == Target("stores", "stores_home"))
    }

    @Test
    fun `#1954 one GH Releases page - the Release page is merged in, its id is an alias, both bodies are modes of the one page`() {
        val pages = nav.section("stores")!!.pages
        assertEquals("exactly one releases page", listOf("stores_gh_releases"), pages.filter { it.id.contains("release") || it.label.contains("Release") }.map { it.id })
        assertNull("the second releases page is back", pages.firstOrNull { it.id == "orch_release" })
        assertEquals(Target("stores", "stores_gh_releases"), C3Nav.resolve(nav, aliases, "orch_release"))
        assertEquals(Target("stores", "stores_gh_releases"), C3Nav.resolve(nav, aliases, "release"))
        // the fields of both former pages: the per-repo release table (Table) and the release topology view (Graph)
        assertEquals(listOf("table", "graph"), com.diegonmarcos.cloudc3.pages.GhReleasesViewer.MODES)
        assertTrue("the Graph is the declared release topology view", Declarations.topology.view(com.diegonmarcos.cloudc3.pages.TopologyModel.RELEASE) != null)
        assertTrue("the Table has the declared repos", Declarations.containerProjects.repos.isNotEmpty())
    }

    @Test
    fun `#1954 the removed Service and Declared pages are not in Stores and their ids resolve into Containers`() {
        val ids = nav.section("stores")!!.pages.map { it.id }
        listOf("orch_service", "orch_orchestration", "orch_release", "orch_infrastructure").forEach { assertFalse("$it is back in Stores", it in ids) }
        listOf("orch_service", "orch_orchestration", "service", "orchestration", "infrastructure").forEach {
            assertEquals(it, Target("containers", "all_table"), C3Nav.resolve(nav, aliases, it))
        }
    }

    private fun infraGroups() = ui()["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "infra" }["groups"]!!.jsonArray.map { it.jsonObject }

    @Test
    fun `#1972 the Infra groups are Infra Cloud, Infra Bare, Services API, Services Domains and Projects in the declared order`() {
        assertEquals(listOf("Infra Cloud", "Infra Bare", "Services API", "Services Domains", "Projects"), infraGroups().map { it["label"]!!.jsonPrimitive.content })
        assertEquals(listOf("bare", "personal", "apis", "domains_row", "projects_row"), infraGroups().map { it["id"]!!.jsonPrimitive.content })
    }

    @Test
    fun `#1972 Infra Bare has no Control page, the old id resolves to Gadgets and every other page is still there`() {
        val bare = infraGroups().first { it["id"]!!.jsonPrimitive.content == "personal" }["pages"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("desktop", "mobile", "gadgets"), bare)
        assertNull("control is a page again", nav.section("infra")!!.pages.firstOrNull { it.id == "control" })
        assertEquals(Target("infra", "gadgets"), C3Nav.resolve(nav, aliases, "control"))
    }

    @Test
    fun `#1972 parity the merged C3 API page keeps every field of C3 Endpoints and C3 MCP, and both old ids resolve to it`() {
        val pages = nav.section("infra")!!.pages
        assertEquals("C3 API", pages.single { it.id == "api_endpoints" }.label)
        assertNull("api_mcp is its own page again", pages.firstOrNull { it.id == "api_mcp" })
        assertEquals(Target("infra", "api_endpoints"), C3Nav.resolve(nav, aliases, "api_mcp"))
        val apis = Declarations.apiProviders
        assertEquals("both former groups answer the merged page", listOf("api_endpoints", "api_endpoints"), listOf(Declarations.fleetEndpoints.group, Declarations.c3Mcp.group).map { g -> apis.groups.single { it.id == g }.page })
        // what the two old pages showed per row: a service row (C3 Endpoints), a server row and a tool row (C3 MCP); the merged page draws the same lines
        val fleet = Declarations.fleetEndpoints
        assertTrue(fleet.services.isNotEmpty())
        fleet.services.forEach { s -> listOf("Public:", "Mesh:", "Health:", "Auth:").forEach { f -> assertTrue("${s.id} lost $f", com.diegonmarcos.cloudc3.pages.FleetEndpoints.lines(s).any { it.startsWith(f) }) } }
        val mcp = Declarations.c3Mcp
        assertTrue(mcp.servers.isNotEmpty())
        mcp.servers.forEach { s ->
            listOf("Endpoint:", "Auth:", "API:", "Aliases:", "Tools:", "c3-api nodes:").forEach { f -> assertTrue("${s.name} lost $f", com.diegonmarcos.cloudc3.pages.C3Mcp.lines(s).any { it.startsWith(f) }) }
            s.tools.forEach { t -> listOf("API route", "tree", "node").forEach { f -> assertTrue("${t.tool} lost $f", com.diegonmarcos.cloudc3.pages.C3Mcp.lines(t).any { it.startsWith(f) }) } }
        }
    }

    @Test
    fun `Health sits beside Uptime and Tests, WG Mesh is under Topo, and the Observability group is labelled Logs`() {
        val ops = nav.section("ops")!!
        assertEquals("#2047 Ops is labelled Obsv", "Obsv", ops.label)
        assertEquals("#2119 Probes (was Health), the four probe modes, Checks and Metrics (moved from Logs)",
            listOf("ops_health_uptime", "ops_health_tests", "ops_health_health", "ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc", "ops_health_probe_api", "ops_health_checks", "ops_health_metrics"),
            ops.pages.first { it.id == "ops_health" }.pages.map { it.id })
        assertEquals("Probes", ops.pages.first { it.id == "ops_health" }.pages.first { it.id == "ops_health_health" }.label)
        val topo = nav.section("network")!!.pages.first { it.id == "vpn" }.pages.first { it.id == "net" }
        assertEquals("#2047 Ops > Network is renamed Topo", "Topo", topo.label)
        assertEquals("Mesh WG WS CF1", topo.pages.first { it.id == "net_wgmesh" }.label)
        assertEquals(listOf("net_wgmesh", "net_network", "net_security"), topo.pages.map { it.id })
        assertFalse("#2047 Network left Ops", ops.pages.any { it.id == "net" })
        val obs = ops.pages.first { it.id == "obs" }
        assertEquals("#2047 Obsv > Obsv is renamed Logs", "Logs", obs.label)
        assertEquals("#2119 Logs keeps only Logs; Metrics, Alerts, Notify and Observability moved", listOf("obs_logs"), obs.pages.map { it.id })
        assertEquals("Observability", ops.pages.first { it.id == "alerts" }.pages.first { it.id == "alerts_stack" }.label)
        assertFalse("no Ops entry duplicates the name Observability beside its page", ops.pages.any { it.label == "Observability" })
    }
}
