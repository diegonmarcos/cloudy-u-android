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
        "ops/net" to "network/net", "ops/net_wg" to "network/net_wgmesh", "ops/net_mesh" to "network/net_wgmesh", "ops/net_auth" to "network/net_security", "ops/net_dns" to "network/rt_dns",
        "ops/net_network" to "network/net_network", "ops/net_security" to "network/net_security", "ops/net_wgmesh" to "network/net_wgmesh",
        "ops/vpn" to "network/vpn_health", "ops/vpn_tiers" to "network/vpn_tiers", "ops/vpn_health" to "network/vpn_health", "ops/vpn_peers" to "network/vpn_peers",
        "ops/vpn_probes" to "network/vpn_health", "ops/vpn_keys" to "network/vpn_keys",
        // #2047 Ops > Mail is Mail-Topo under Projects > Unix > Cloudy > Services > Mail (same ids)
        "ops/mail" to "projects/mail", "ops/mail_tables" to "projects/mail_tables", "ops/mail_topology_inbound" to "projects/mail_topology_inbound",
        "ops/mail_topology_outbound" to "projects/mail_topology_outbound", "ops/mail_map" to "projects/mail_tables",
        "ops/orch" to "stores", "ops/orch_flow" to "stores/stores_builds",
        // #1954 what is deployed (the Service and Declared pages) is in the Containers Table; the Release page is the Graph of the one GH Releases page
        "ops/orch_service" to "containers/all_table",
        "ops/orch_infrastructure" to "containers/all_table", "ops/orch_orchestration" to "containers/all_table",
        "ops/orch_release" to "topology/topo_infra_release", "ops/orch_agents" to "stores/stores_builds",
        "ops/ops_health" to "ops/ops_health", "ops/ops_health_uptime" to "ops/ops_health_infra", "ops/ops_health_tests" to "ops/ops_health_engines",  // #2155 Health is Summary | Infra | Network | Stores | Webs | Apps | Containers | Sec | Engines
        "ops/obs" to "ops/obs", "ops/obs_logs" to "ops/obs_logs", "ops/obs_metrics" to "ops/ops_health_infra", "ops/obs_alerts" to "ops/alerts_infra", "ops/obs_notify" to "ops/alerts_infra",
        "observ" to "ops", "observ/observability" to "ops/alerts_infra", "observ/health" to "ops/ops_health_summary",
        "observ/dagu" to "stores/stores_workflows", "observ/mesh" to "network/net_wgmesh",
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
            "observability" to Target("ops", "alerts_infra"), "health" to Target("ops", "ops_health_summary"), "dagu" to Target("stores", "stores_workflows"),
            "mesh" to Target("network", "net_wgmesh"), "net_mesh" to Target("network", "net_wgmesh"), "net_wg" to Target("network", "net_wgmesh"), "net_auth" to Target("network", "net_security"),
            "net" to Target("network", "net"), "topo" to Target("network", "net"), "net_wgmesh" to Target("network", "net_wgmesh"), "net_network" to Target("network", "net_network"), "net_security" to Target("network", "net_security"),
            "net_dns" to Target("network", "rt_dns"), "vpn" to Target("network", "vpn_health"), "vpn_probes" to Target("network", "vpn_health"), "net_public_auth" to Target("network", "rt_public"), "net_public_open" to Target("network", "rt_public"), "net_c3" to Target("network", "rt_private"), "vpn_keys" to Target("network", "vpn_keys"), "vpn_tiers" to Target("network", "vpn_tiers"), "service" to Target("containers", "all_table"), "infrastructure" to Target("containers", "all_table"), "orch_infrastructure" to Target("containers", "all_table"),
            "orchestration" to Target("containers", "all_table"), "release" to Target("topology", "topo_infra_release"), "agents" to Target("stores", "stores_builds"),
            "orch_service" to Target("containers", "all_table"), "orch_orchestration" to Target("containers", "all_table"), "orch_release" to Target("topology", "topo_infra_release"),
            "network" to Target("network"), "observ" to Target("ops"), "mail_map" to Target("projects", "mail_tables"), "mail" to Target("projects", "mail"), "mail_tables" to Target("projects", "mail_tables"), "services" to Target("projects"),
        )
        moved.forEach { (old, to) -> assertEquals(old, to, C3Nav.resolve(nav, aliases, old)) }
    }

    @Test
    fun `Stores is the second bottom tab with the orchestration pages, Dagu, the release table and the GHCR table`() {
        assertEquals(listOf("infra", "network", "projects", "agi", "stores", "ops"), nav.bottomNav)
        assertNull("observ is off the bar and no longer a section", nav.section("observ"))
        assertEquals(listOf("stores_tickets_summary", "stores_tickets_hold", "stores_tickets_backlog", "stores_tickets_history", "stores_roadmap_items", "stores_roadmap_project", "stores_roadmap_repo", "stores_roadmap_category", "stores_roadmap_family", "stores_roadmap_scope", "stores_roadmap_priority", "stores_roadmap_timeline", "stores_agents_active", "stores_agents_idle", "stores_agents_history", "stores_commits", "stores_workflows", "stores_queues", "stores_builds", "stores_releases", "stores_images", "stores_bin", "stores_deploy_actions", "stores_deployments", "stores_js", "stores_wasm", "stores_bin_apk", "stores_bin_deb"), nav.section("stores")!!.pages.map { it.id })
    }

    @Test
    fun `#1972 Stores has no Infrastructure page and its old ids resolve to Containers, where the deployed state is`() {
        assertFalse("orch_infrastructure is back in Stores", nav.section("stores")!!.pages.any { it.id == "orch_infrastructure" })
        assertEquals(Target("containers", "all_table"), C3Nav.resolve(nav, aliases, "orch_infrastructure"))
        assertEquals(Target("containers", "all_table"), C3Nav.resolve(nav, aliases, "infrastructure"))
        assertEquals("Stores has the nine #2208 pages plus the five of Tickets and Agents (#2219) and three more Tickets pages (#2274), plus the Deploys tabs Actions, Containers, Webapps-Js, Webapps-Wasm, Bin-Apk and Bin-Deb (#2481); #2509 made the five Tickets pages four and added the eight of RoadMaps", 28, nav.section("stores")!!.pages.size)
    }

    private fun orchSection() = ui()["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }
    private fun leafIds(pages: List<com.diegonmarcos.superapp.bottomnav.NavPage>): List<String> = pages.flatMap { if (it.pages.isEmpty()) listOf(it.id) else leafIds(it.pages) }

    @Test
    fun `#2168 every Stores page appears exactly once, in three groups Pipeline, Releases and Deployments`() {
        val st = nav.section("stores")!!
        assertEquals(listOf("RoadMaps", "Tickets", "Agents", "Pipeline", "Releases", "Deploys"), st.groups.map { it.label })
        assertEquals(listOf("stores_roadmap_items", "stores_roadmap_project", "stores_roadmap_repo", "stores_roadmap_category", "stores_roadmap_family", "stores_roadmap_scope", "stores_roadmap_priority", "stores_roadmap_timeline"), st.groups[0].pages.map { it.id })
        assertEquals(listOf("stores_tickets_summary", "stores_tickets_hold", "stores_tickets_backlog", "stores_tickets_history"), st.groups[1].pages.map { it.id })
        assertEquals(listOf("stores_agents_active", "stores_agents_idle", "stores_agents_history"), st.groups[2].pages.map { it.id })
        assertEquals(listOf("stores_commits", "stores_workflows", "stores_queues", "stores_builds"), st.groups[3].pages.map { it.id })
        assertEquals(listOf("stores_releases", "stores_images", "stores_bin"), st.groups[4].pages.map { it.id })
        assertEquals(listOf("stores_deploy_actions", "stores_deployments", "stores_js", "stores_wasm", "stores_bin_apk", "stores_bin_deb"), st.groups[5].pages.map { it.id })
        assertEquals("every page is in exactly one group", st.pages.map { it.id }.sorted(), st.groups.flatMap { g -> g.pages.map { it.id } }.sorted())
        // a dataset (what a page shows) is on exactly one Stores page: no second page lists the same thing
        val leafObjs = orchSection()["pages"]!!.jsonArray.map { it.jsonObject }
        assertTrue("every Stores page declares what it shows", leafObjs.all { it["datasets"]?.jsonArray?.isNotEmpty() == true })
        val sets = leafObjs.flatMap { pg -> pg["datasets"]!!.jsonArray.map { it.jsonPrimitive.content to pg["id"]!!.jsonPrimitive.content } }
        assertEquals("a dataset is listed on two Stores pages: " + sets.groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }, sets.size, sets.map { it.first }.toSet().size)
    }

    @Test
    fun `#2168 Workflows is the first page (the pipeline lanes and the flow map moved onto it from the deleted Home), and its flow is declared`() {
        assertEquals("#2208 Pipeline starts at Commits, Actions is the second page", listOf("stores_commits", "stores_workflows"), nav.section("stores")!!.pages.drop(15).take(2).map { it.id })
        val flow = Declarations.orchFlow
        assertEquals(listOf("sources", "workflows", "builds", "registries", "deploys", "running"), flow.stages.map { it.id })
        assertEquals("Home is gone, its id resolves to Builds (the pipeline lanes and flow map moved there, #2208)", Target("stores", "stores_builds"), C3Nav.resolve(nav, aliases, "stores_home"))
    }

    @Test
    fun `#2168 the GH Releases page became Releases, its Graph is the Topology page, both ids are aliases`() {
        val pages = nav.section("stores")!!.allPages()
        assertTrue("no GH Releases page is declared", pages.none { it.id.contains("gh_release") || it.label.contains("GH Release") })
        assertEquals("#2208 the release graph left Releases and lives at Topology > Infra > Release", Target("topology", "topo_infra_release"), C3Nav.resolve(nav, aliases, "orch_release"))
        assertEquals(Target("topology", "topo_infra_release"), C3Nav.resolve(nav, aliases, "release"))
        assertEquals(Target("topology", "topo_infra_release"), C3Nav.resolve(nav, aliases, "stores_release_topology"))
        assertEquals(Target("stores", "stores_releases"), C3Nav.resolve(nav, aliases, "stores_gh_releases"))
        assertTrue("the Graph is the declared release topology view", Declarations.topology.view(com.diegonmarcos.cloudc3.pages.TopologyModel.RELEASE) != null)
        assertTrue("the table has the declared repos", Declarations.containerProjects.repos.isNotEmpty())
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
    fun `#1972 the Infra groups are Infra Cloud, Infra Bare, Services API and Services Domains in the declared order`() {
        assertEquals(listOf("Services Providers", "Services Domains", "Self-hosted", "Users Hosts", "Kernel Hosts", "Container Hosts", "Shared / Network", "Host Storage"), infraGroups().map { it["label"]!!.jsonPrimitive.content })
        assertEquals(listOf("prov_services", "prov_domains", "prov_self", "hosts_users", "hosts_kernel", "hosts_container", "st_shared", "st_host"), infraGroups().map { it["id"]!!.jsonPrimitive.content })
        // #2469 the old row ids still open
        listOf("bare", "personal", "apis", "domains_row").forEach { assertEquals(it, "infra", C3Nav.resolve(nav, aliases, it)?.section) }
    }

    @Test
    fun `#1972 Infra Bare has no Control page, the old id resolves to Gadgets and every other page is still there`() {
        val bare = infraGroups().first { it["id"]!!.jsonPrimitive.content == "hosts_users" }["pages"]!!.jsonArray.map { it.jsonPrimitive.content }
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
        assertEquals("#2155 Health is Summary | Infra | Network | Stores | Webs | Apps | Containers | Sec | Engines",
            listOf("ops_health_summary", "ops_health_infra", "ops_health_network", "ops_health_stores", "ops_health_webs", "ops_health_apps", "ops_health_containers", "ops_health_sec", "ops_health_engines", "ops_health_apps_proj", "ops_health_apps_host"),   // #2219 + Apps by Proj | Apps by Host
            ops.pages.first { it.id == "ops_health" }.pages.map { it.id })
        assertEquals("Summary", ops.pages.first { it.id == "ops_health" }.pages.first().label)
        val topo = nav.section("network")!!.pages.first { it.id == "net" }
        assertEquals("#2047 Ops > Network is renamed Topo", "Topo", topo.label)
        assertEquals("Mesh", topo.pages.first { it.id == "net_wgmesh" }.label)
        assertEquals(listOf("net_repos", "net_containers", "net_hub", "vpn_tiers", "net_wgmesh", "net_network", "net_security"), topo.pages.map { it.id })
        assertFalse("#2047 Network left Ops", ops.pages.any { it.id == "net" })
        val obs = ops.pages.first { it.id == "obs" }
        assertEquals("#2047 Obsv > Obsv is renamed Logs", "Logs", obs.label)
        assertEquals("#2119 Logs keeps Logs and Logcat Fleet (#2209); Metrics, Alerts, Notify and Observability moved", listOf("obs_logs", "obs_logcat"), obs.pages.map { it.id })
        assertEquals("#2206 Alerts keeps only the six channel pages", listOf("alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv"), ops.pages.first { it.id == "alerts" }.pages.map { it.id })
        assertFalse("no Ops entry duplicates the name Observability beside its page", ops.pages.any { it.label == "Observability" })
    }

    /**
     * #2209 the SuperApp's Setup C3 quickmarks open `extapp:cloud-c3#page:<section>/<page>`; MainActivity resolves the id after the slash with
     * [C3Nav.resolve] (same seam as every shortcut). These targets are the contract: a renamed id must stay a declared alias.
     */
    @Test
    fun `#2209 #2273 the Setup C3 deep links resolve to their section and page`() {
        mapOf(
            "page:infra/providers" to Target("infra", "providers"), "page:network/vpn_health" to Target("network", "vpn_health"),
            "page:projects/prj-home" to Target("projects", "prj-home"), "page:agi/agi_ml_router" to Target("agi", "agi_ml_router"),
            "page:home" to Target("home"), "page:topology/topo_net_all" to Target("topology", "topo_net_all"),   // #2273 the old Topology link keeps resolving
            "page:stores/stores_commits" to Target("stores", "stores_commits"), "page:ops/alerts" to Target("ops", "alerts"),
        ).forEach { (uri, want) ->
            assertEquals(uri, want, C3Nav.resolve(nav, aliases, uri.removePrefix("page:").substringBefore('#').substringAfter('/')))
        }
    }
}
