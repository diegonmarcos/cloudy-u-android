package com.diegonmarcos.cloudc3

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.json.JSONArray
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import com.diegonmarcos.superapp.bottomnav.NavDecl

/**
 * #648 the declaration parser, run on the JVM against THIS repository's own build.json.
 *
 * The parse functions take JSON TEXT rather than BuildConfig precisely so this suite can
 * exercise the exact code the phone runs (#868: the navigation is libs:bottomnav's NavDecl,
 * parsed here from the same ui.sections / ui.bottom_nav the gradle bake reads; org.json needs
 * Robolectric). A shell tester can compare two files; only this
 * can prove the parser turns the declaration into the models the screens receive — so a
 * declaration that parses to something subtly different (a dropped tab, a blank label)
 * fails here rather than on a device.
 */
@RunWith(RobolectricTestRunner::class)
class DeclarationsTest {

    /** The repository's real build.json, found by walking up to the app directory. */
    private fun buildJson(): JsonObject {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        val f = File(dir, "build.json")
        assertTrue("could not locate ac_cloud-c3/build.json from ${File("").absolutePath}", f.isFile)
        return Json.parseToJsonElement(f.readText()).jsonObject
    }

    private fun ui(): JsonObject = buildJson()["ui"]!!.jsonObject

    private fun uiText(key: String): String = ui()[key]!!.toString()

    /** The nav exactly as the phone builds it: ui.sections + ui.bottom_nav + ui.default_section. */
    private fun nav(): NavDecl = NavDecl.parse(
        JSONArray(uiText("sections")),
        ui()["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content },
        ui()["default_section"]!!.jsonPrimitive.content,
    )

    private fun pageIds(section: String): List<String> =
        nav().section(section)!!.pages.map { it.id }

    @Test
    fun `the declared tabs parse in declared order, Home is in the first row only`() {
        val tabs = nav().bottomSections()
        assertEquals("every declared tab must parse; a dropped one is an invisible missing tab",
            6, tabs.size)
        assertEquals("owner order, #2012: Infra | Network | Services | Home | Containers | Stores | Ops; Configs is off the bar",
            listOf("Infra", "Network", "Projects", "AGI", "Stores", "Obsv"), tabs.map { it.label })
        assertTrue("#2499 Home is in the first row, not on the bar", tabs.none { it.id == "home" })
        assertTrue("no tab may parse with a blank label or icon",
            tabs.all { it.label.isNotBlank() && it.icon.isNotBlank() })
    }

    @Test
    fun `the app opens on Home, a declared section`() {
        val default = nav().default()!!.id
        assertEquals("home", default)
        assertNotNull("ui.default_section '$default' is not a section, so the app would open blank", nav().section(default))
        assertEquals(emptyList<String>(), nav().problems())
    }

    @Test
    fun `the four Apps tiles parse with the sibling packages they declare`() {
        val apps = Declarations.parseExternalApps(uiText("external_apps"))
        assertEquals("every declared Apps tile must parse", 4, apps.size)
        assertEquals(listOf("c3-watchdog", "c3-morpheus", "c3-watchtower", "cloud-c3-webserver"), apps.map { it.id })
        assertEquals(
            listOf(
                "com.diegonmarcos.watchdog",
                "com.diegonmarcos.morpheus",
                "com.diegonmarcos.watchtower",
                "com.diegonmarcos.cloudwebserver",
            ),
            apps.map { it.packageName },
        )
    }

    @Test
    fun `the tile's printed name is DERIVED from the fleet name, not declared`() {
        // The owner asked for Watchdog / Morpheus / Watchtower; the fleet spells these
        // c3-watchdog / c3-morpheus / c3-watchtower. Both are satisfied by deriving the
        // printed name, which is why no `label` is stored: #351's one name, #224's revert.
        val apps = Declarations.parseExternalApps(uiText("external_apps"))
        assertEquals(listOf("Watchdog", "Morpheus", "Watchtower", "Webserver"), apps.map { it.display })
    }

    @Test
    fun `no Apps tile declares a label, because the name would then be stated twice`() {
        val raw = ui()["external_apps"]!!.jsonArray
        assertTrue("a label beside a fleet package is a second statement of the app's one name",
            raw.none { "label" in it.jsonObject })
    }

    @Test
    fun `an id with no family prefix still prints something`() {
        val one = Declarations.parseExternalApps(
            """[{"id":"morpheus","icon":"robot","package":"p"}]""",
        ).single()
        assertEquals("Morpheus", one.display)
    }

    @Test
    fun `an Apps tile with no package is dropped rather than rendered unopenable`() {
        val text = """[{"id":"a","label":"A","icon":"robot"}]"""
        assertTrue("a tile that cannot name the app it opens must not be rendered",
            Declarations.parseExternalApps(text).isEmpty())
    }

    @Test
    fun `each content tab's declared sub-pages parse`() {
        // DECLARED means IMPLEMENTED (#648): these are exactly the pages that have a
        // fragment today. The `topology`/`observability` pages ARE the SuperApp's two
        // stacks (feed cards, ntfy centre, container dashboards — C3StackFragment over
        // ui.carried_c3.stack_*), carried whole per the owner's escalation; dagu and the
        // WG mesh arrived with them. The SuperApp's sample-stub page ids stay undeclared,
        // which is what keeps "no placeholder in a shipped tab" assertable.
        assertEquals("Infra = Providers | Hosts | Storage pages (#2469); no Stack, Dbs or API page",
            listOf("providers", "api_ai", "api_scraper", "domains", "domains_public", "providers_self", "api_endpoints", "desktop", "mobile", "gadgets", "machines", "serverless", "node_python", "storage", "st_nas", "st_drives", "st_kernel", "st_volumes", "st_endpoints"), pageIds("infra"))
        assertEquals("#1941 All, then one page per Cloud Me Proj project (Lib is Wiki, #1968), in the declared order", listOf("all") + Declarations.containerProjects.projects.map { it.id } + Declarations.containersPages.map { it.id }.filter { it.startsWith(Declarations.containerProjects.vm.prefix) }, Declarations.containersPages.map { it.id })
        Declarations.containerProjects.vm.prefix.let { vp -> Declarations.containersPages.map { it.id }.filter { it.startsWith(vp) }.let { vm -> assertEquals("#1971 the VM pages run from All to the unknown host", listOf("${vp}all", "${vp}unknown"), listOf(vm.first(), vm.last())) } }
        assertEquals("#1454 every project page keeps the Topology | Table switch",
            Declarations.containersPages.map { it.id }.map { listOf("${it}_topology", "${it}_table") },
            Declarations.containersPages.map { p -> p.pages.map { it.id } })
        assertEquals("#2219 Stores = Tickets | Agents | Pipeline | Releases | Deploys as rows (groups), twenty-one pages (#2481)",
            listOf("stores_tickets_open", "stores_tickets_all", "stores_tickets_owner", "stores_tickets_phone", "stores_tickets_done", "stores_agents_active", "stores_agents_idle", "stores_agents_history", "stores_commits", "stores_workflows", "stores_queues", "stores_builds", "stores_releases", "stores_images", "stores_bin", "stores_deploy_actions", "stores_deployments", "stores_js", "stores_wasm", "stores_bin_apk", "stores_bin_deb"), pageIds("stores"))
        assertEquals("#1852/#2472 Configs is the app's own Build card, Source and Plugins, then General | Perms | About", listOf("build", "source", "plugins", "general", "perms", "about"), pageIds("configs"))
    }

    @Test
    fun `every declared icon is a drawable name (ic_) or a libs ui-icons catalog name`() {
        // The shell resolves an ic_ name with getIdentifier, so it must be a real resource name ("health" or "robot",
        // the old Compose keys, resolve to 0 and draw a blank square). The shared second row (Configs General | Perms |
        // About, #1443) draws any other name from the libs:ui-icons catalog, so it must be one the catalog holds.
        val names = nav().sections.flatMap { s -> listOf(s.icon) + s.allPages().map { it.icon } }
        assertTrue("no declared icon may be blank", names.none { it.isBlank() })
        assertTrue("every declared icon must be an ic_ drawable name or a catalog name: $names",
            names.all { it.startsWith("ic_") || com.diegonmarcos.superapp.uiicons.UiIcons.has(it) })
    }

    @Test
    fun `a malformed or empty declaration parses to empty rather than throwing`() {
        // A crash here would be a blank app; an empty declaration is a stated empty state.
        assertEquals(emptyList<String>(), NavDecl.fromBuildConfig("!!!not base64!!!").bottomNav)
        assertEquals(emptyList<String>(), NavDecl.fromBuildConfig("").sections.map { it.id })
        assertEquals("", Declarations.decode("!!!not base64!!!"))
    }

    @Test
    fun `reordering ui_bottom_nav reorders the bar and nothing else`() {
        // The property the bottom nav rests on: order is carried, never sorted.
        val s = JSONArray("""[{"id":"one","label":"One","icon":"home"},{"id":"two","label":"Two","icon":"stack"}]""")
        assertEquals(listOf("one", "two"), NavDecl.parse(s, "one,two").bottomSections().map { it.id })
        assertEquals(listOf("two", "one"), NavDecl.parse(s, "two,one").bottomSections().map { it.id })
    }

    @Test
    fun `every icon name the declaration uses is a non-blank short name`() {
        val ui = ui()
        val names = mutableListOf<String>()
        ui["sections"]!!.jsonArray.forEach { names += it.jsonObject["icon"]!!.jsonPrimitive.content }
        ui["external_apps"]!!.jsonArray.forEach { names += it.jsonObject["icon"]!!.jsonPrimitive.content }
        names += ui["icon_default"]!!.jsonPrimitive.content
        assertTrue("an icon name is a bare drawable name, never a path or an @reference",
            names.all { it.isNotBlank() && !it.contains('/') && !it.startsWith("@") })
    }

    @Test
    fun `every declared service view renders rows from the derived slice`() {
        val decl = AppsCatalog.parse(ui()["apps_page"]!!.toString())
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "data/infra_slice.json").isFile) dir = dir.parentFile
        val slice = Json.parseToJsonElement(File(dir, "data/infra_slice.json").readText()).jsonObject
        assertEquals(listOf("security_network", "dns_routing", "mail"), decl.services.map { it.id })
        for (s in decl.services) for (v in s.views) {
            val blocks = AppsCatalog.view(slice, v)
            assertTrue("view $v of ${s.id} rendered nothing", blocks.isNotEmpty() && blocks.any { it.rows.isNotEmpty() })
        }
        for (t in decl.tools) assertTrue("tool ${t.id} has no detail", AppsCatalog.toolBlocks(slice, t.id).isNotEmpty())
        assertTrue("caddy is used by more than one service", decl.usedBy("caddy").size >= 2)
        assertTrue("no secret value may be carried", !slice.toString().contains("wg_public_key"))
    }

    @Test
    fun `the Ops tab reads Network Mail, Health Obsv with a divider before Health, and Agents moved to Stores`() {
        assertEquals("#2047 Network is Network > VPN > Topo now; #2206 Alerts first, Logs last", listOf("alerts", "ops_health", "self_healing", "analytics", "obs"), pageIds("ops"))
        assertEquals("#2218 Network rows: Home, VPN, Reverse Proxy, DNS", listOf("home", "vpn", "routing", "dns", "sso"), nav().section("network")!!.groups.map { it.id })
        assertEquals("#2218 the Home row", listOf("net_readme", "net", "net_health"), nav().section("network")!!.groups[0].pages.map { it.id })
        assertEquals("#2218 the VPN row", listOf("vpn_status", "vpn_tunnels", "vpn_peers", "vpn_keys", "vpn_magicdns"), nav().section("network")!!.groups[1].pages.map { it.id })
        assertEquals("#2218 the Reverse Proxy row", listOf("rt_public", "rt_private", "rt_tls", "rt_caddy"), nav().section("network")!!.groups[2].pages.map { it.id })
        assertEquals("#2218 the DNS row", listOf("dns_public", "dns_private", "rt_dns"), nav().section("network")!!.groups[3].pages.map { it.id })
        assertEquals("#2218 the SSO row", listOf("sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis"), nav().section("network")!!.groups[4].pages.map { it.id })
        assertEquals("#2218 the flat page list", listOf("net_readme", "net", "net_health", "vpn_status", "vpn_tunnels", "vpn_peers", "vpn_keys", "vpn_magicdns", "rt_public", "rt_private", "rt_tls", "rt_caddy", "dns_public", "dns_private", "rt_dns", "sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis"), pageIds("network"))
        // #2047 the Services tab is Projects > Unix > Cloudy > Services (same ids, the User | Infra boundary is the separator before DNS & Caddy)
        val cloudy = nav().section("projects")!!.allPages().first { it.id == "prj-unix-cloudy_docs_services" }.pages
        assertEquals(listOf("svc_drive", "svc_mail", "svc_chat", "svc_analytics", "svc_others", "svc_dns", "svc_c3", "svc_network_docs", "svc_agi_docs"), cloudy.map { it.id })
        assertEquals(listOf("svc_dns"), cloudy.filter { it.separatorBefore }.map { it.id })
        assertEquals(listOf("ops_health"), nav().section("ops")!!.pages.filter { it.separatorBefore }.map { it.id })
        assertTrue("Agents moved onto the Stores Workflows page (#2168)", "stores_workflows" in nav().section("stores")!!.allPages().map { it.id })
        assertTrue("Services and Tools are gone from Ops", pageIds("ops").none { it == "services" || it == "tools" })
        assertTrue("Agents left Containers", "agents" !in nav().section("projects")!!.allPages().map { it.id })
    }

    @Test
    fun `every topology view has an Ops page, and every Ops page has an icon from the shared catalog`() {
        val topo = com.diegonmarcos.cloudc3.pages.TopologyModel.parseDecl(ui()["topology"]!!.toString())
        val leaves = nav().section("ops")!!.pages.flatMap { it.pages }.map { it.id } + nav().section("stores")!!.allPages().map { it.id } +
            nav().section("network")!!.allPages().filter { p -> nav().section("network")!!.path(p.id).any { it.id == "net" } && p.id != "net" }.map { it.id }   // #2047 Topo (was Ops > Network)
        topo.views.forEach {
            assertTrue("${it.id} lacks grouping/metric/question/missing", it.grouping.isNotBlank() && it.metric.isNotBlank() && it.question.isNotBlank() && it.missing.isNotEmpty())
            // #1972 the owner removed the Stores Infrastructure page; #1954 Service and Declared (orchestration) are Containers columns and Release is the Graph of GH Releases: the views stay declared, their ids are aliases
            assertEquals("${it.id} is shown by exactly one Ops or Stores page", if (it.id in setOf("infrastructure", "service", "orchestration", "release")) 0 else 1, leaves.filter { id -> id != "ops_health_network" && id != "alerts_network" }.count { id -> id.endsWith("_${it.id}") })   // #2206 Health > Network and Alerts > Network are not the Topology network view
        }
        assertEquals("Ship", topo.release?.workflow)
        (nav().section("ops")!!.allPages() + nav().section("stores")!!.allPages() + nav().section("network")!!.allPages()).forEach {
            assertTrue("${it.id} icon ${it.icon} is not in libs:ui-icons", com.diegonmarcos.superapp.uiicons.UiIcons.has(it.icon))
        }
    }
}
