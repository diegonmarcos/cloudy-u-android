package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.pages.FleetModel
import com.diegonmarcos.cloudc3.pages.RoutesTableModel
import com.diegonmarcos.cloudc3.pages.TopologyModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * #648 THE ONE reader of the build-time declarations. app/build.gradle bakes every
 * declarative list this app renders — build.json::ui (bottom_nav + sections +
 * default_section, external_apps) — into BuildConfig; this file decodes each ONCE into
 * typed models and nothing else touches a BuildConfig blob. #2207 it reads them by name through C3Data (C3Doc), so it is shared with the wasm page.
 *
 * #868 the navigation is libs:bottomnav's [NavDecl]: ui.bottom_nav picks the bar's
 * sections, each section's `pages` are the strip PageTabsView draws over it. The
 * external-apps parser takes the JSON TEXT, not BuildConfig, so the JVM suite
 * (DeclarationsTest) exercises the exact parser the phone runs against this
 * repository's own build.json — a declared icon name with no drawable, or a tab with no
 * page, fails there before it fails on a device.
 */
object Declarations {

    /**
     * One Apps-tab tile: a SIBLING APK, not a page. [packageName] is resolved against the
     * device rather than assumed installed, so a missing app reads as "not installed"
     * instead of a tap that does nothing.
     *
     * THERE IS NO `label`: [id] is the fleet name and is what the tile shows. A display
     * name beside a package would be a second statement of the application's one name
     * (#351), which is what #224 reverted and what the superapp's test-app-names-pattern.sh
     * T4 fails the build on.
     */
    data class ExternalAppDecl(
        val id: String,
        val icon: String,
        val packageName: String,
    ) {
        /**
         * What the tile PRINTS: the fleet name with its family prefix dropped, so
         * `c3-watchdog` reads "Watchdog" and `cloud-c3-webserver` reads "Webserver" — the
         * family prefix is `cloud-c3-` or `c3-`, so dropping only the first dash-segment
         * would print "C3-webserver".
         *
         * DERIVED, never declared. That is the whole point: a stored display name beside a
         * fleet package is a second statement of the app's one name and drifts from it
         * (#351, reverted in #224, and failed by the superapp's app-names guard). A pure
         * function of [id] cannot drift — rename the app and this follows with no edit.
         */
        val display: String
            get() = id.removePrefix("cloud-").removePrefix("c3-").replaceFirstChar { it.uppercaseChar() }
    }

    // ── the baked declarations, decoded once ───────────────────────────────

    /** THE navigation declaration (#868): ui.bottom_nav + ui.sections + ui.default_section. */
    val nav: NavDecl by lazy {
        runCatching { NavDecl.parse(doc(C3Doc.UI_SECTIONS), doc(C3Doc.UI_BOTTOM_NAV), doc(C3Doc.UI_DEFAULT_SECTION)) }.getOrDefault(NavDecl.EMPTY)
    }

    /** #2105 ui.sections as JSON, for the pages that declare more than nav (Obsv > Analytics: its views, sources and headline KPIs). */
    val uiSectionsJson: JsonElement? by lazy { element(doc(C3Doc.UI_SECTIONS)) }

    /** The bar's sections, in DECLARED ORDER — the order is load-bearing, it IS the nav order. */
    val tabs: List<NavSection> get() = nav.bottomSections()
    val defaultTab: String get() = nav.default()?.id.orEmpty()

    /** A section's declared pages — the strip PageTabsView draws over it. */
    fun pages(sectionId: String): List<NavPage> = nav.section(sectionId)?.pages.orEmpty()

    /** ui.top_bar (libs:bottomnav [TopBarDecl]); null = the app declares none. */
    val topBar: TopBarDecl? by lazy { TopBarDecl.parse(doc(C3Doc.UI_TOP_BAR)) }

    val iconDefault: String get() = doc(C3Doc.UI_ICON_DEFAULT)
    val externalApps: List<ExternalAppDecl> by lazy { parseExternalApps(doc(C3Doc.UI_EXTERNAL_APPS)) }
    val infraPages: List<NavPage> get() = pages("infra")
    val storesPages: List<NavPage> get() = pages("stores")
    val configsPages: List<NavPage> get() = pages("configs")
    val opsPages: List<NavPage> get() = pages("ops")
    val networkPages: List<NavPage> get() = pages("network")
    /** #2047 the Projects tab (was Services): the tree data/gen_projects_nav.py generates from Cloud Me > Proj. */
    val projectsPages: List<NavPage> get() = pages("projects")
    /** #2171 the Topology tab: one row per category of maps (build.json ui.sections[topology].groups). */
    val topologyPages: List<NavPage> get() = pages("topology")
    /** #2219 the Apps pages (the former Containers tab): the hidden `containers` section, hosted by Obsv > Health (AppsFragment). */
    val appsPages: List<NavPage> get() = pages("containers")

    /** #2171 what each Topology page is (its declared `_doc`), for the All pages: page id -> text. */
    val topologyDocs: Map<String, String> by lazy {
        val secs = (uiSectionsJson as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
        val pages = (secs.firstOrNull { (it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "topology" }?.get("pages") as? kotlinx.serialization.json.JsonArray).orEmpty()
        pages.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.mapNotNull { o ->
            val id = (o["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            val doc = (o["_doc"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            id to doc
        }.toMap()
    }

    /** #2171 the ids of the Docs rows of Projects (Home and one row per area): every page of the Projects tab (the Apps rows moved to the `apps` section, #2219). */
    val projectsDocsIds: Set<String> get() = nav.section("projects")?.groups?.flatMap { g -> g.pages.map { it.id } }.orEmpty().toSet()
    /**
     * #2219 the Docs rows in the shape the Home grid and the project chips read: Home's pages as they are, and each area (a ROW of the section now, not a page) as a page that holds
     * its projects, labelled and drawn emoji-only as the generated row declares.
     */
    val projectsDocsPages: List<NavPage> by lazy {
        // #2250 the Docs row's Table page is no group of the Projects Home: the pages declared `kind: projects_table`
        val projectsTableIds = (uiSectionsJson as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .flatMap { (it["pages"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { p -> p as? kotlinx.serialization.json.JsonObject } }
            .filter { (it["kind"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "projects_table" }
            .mapNotNull { (it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content }.toSet()
        val raw = (uiSectionsJson as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .firstOrNull { (it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "projects" }?.get("groups") as? kotlinx.serialization.json.JsonArray
        val emoji = raw.orEmpty().mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .associate { ((it["id"] as? kotlinx.serialization.json.JsonPrimitive)?.content).orEmpty() to ((it["emoji_only"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true") }
        nav.section("projects")?.groups.orEmpty().flatMap { g ->
            if (g.id == "home") g.pages.filterNot { it.id in projectsTableIds } else listOf(NavPage(g.id, g.label, g.icon, pages = g.pages, emojiOnly = emoji[g.id] == true))
        }
    }

    /**
     * #2171 the Apps pages in the layout of the former Containers tab (what ContainersNav reads): All, every project (hoisted out of its category
     * page, whose own `_all` view is the category scope), then every host page.
     */
    val containersPages: List<NavPage> get() = appsPages.flatMap { p ->
        if (p.id.startsWith("cat-")) p.pages.filterNot { it.id.endsWith("_all") } else listOf(p)
    }

    /** The category pages of the Apps by Proj row: page id -> category label (All excluded). */
    val appsCategoryLabels: Map<String, String> get() = nav.section("containers")?.groups?.firstOrNull { it.id == "apps_proj" }?.pages.orEmpty()
        .filter { it.id.startsWith("cat-") }.associate { it.id to it.label }

    /** The All page of Apps by Proj (the first page of that row) and its label. */
    val appsAllId: String get() = nav.section("containers")?.groups?.firstOrNull { it.id == "apps_proj" }?.pages?.firstOrNull()?.id.orEmpty()
    val appsAllLabel: String get() = nav.section("containers")?.groups?.firstOrNull { it.id == "apps_proj" }?.pages?.firstOrNull()?.label.orEmpty()

    /** The Stores pages and the nested Ops pages (`<page>_<view>`) that show a topology [view]: its pivot target and label. #2047 the Network
     *  view's page (Routes) moved with Ops > Network to Network > VPN > Topo: Topo's pages are searched too. */
    fun opsViewPage(view: String): NavPage? = (storesPages + opsPages.flatMap { it.pages } + topoPages).firstOrNull { it.id.endsWith("_$view") }

    /** #2047 Topo's pages (Network > VPN > Topo, the former Ops > Network): the pages below the declared page `net`. */
    val topoPages: List<NavPage> get() = nav.section("network")?.allPages()?.firstOrNull { it.id == "net" }?.pages.orEmpty()


    /** #2250 the horizontal parents and hosted rows ([NavHierarchy]) Home and the Infra tab read. */
    val hierarchy: NavHierarchy.Decl by lazy { NavHierarchy.parse(uiSectionsJson.toString()) }

    /** ui.aliases: ids that moved keep working ([C3Nav.resolve]). */
    val aliases: Aliases by lazy { parseAliases(doc(C3Doc.UI_ALIASES)) }

    /** ui.home (#1969): which live source feeds each Home row; the rows come from the nav declaration. */
    val home: com.diegonmarcos.cloudc3.pages.HomeLive.Decl by lazy { com.diegonmarcos.cloudc3.pages.HomeLive.parse(doc(C3Doc.UI_HOME)) }

    /** The Containers > Table rows: data/infra_slice.json::routes. */
    val routes: List<RoutesTableModel.Row> by lazy { RoutesTableModel.parse(element(doc(C3Doc.ROUTES))) }

    /** Per-container declarations for the Table's More page (data/declarations.json), keyed by container name. */
    val declarations: JsonObject by lazy { element(doc(C3Doc.DECLARATIONS)) as? JsonObject ?: JsonObject(emptyMap()) }

    /** A blob baked as base64 chunks (see app/build.gradle chunkedB64): join, then decode. */
    fun decodeChunks(chunks: Array<String>): String = decode(chunks.joinToString(""))

    /** ui.apps_page (the Services/Tools declaration) and the derived data/infra_slice.json. */
    val appsCatalog: AppsCatalog.Decl by lazy { AppsCatalog.parse(doc(C3Doc.UI_APPS_PAGE)) }
    /** ui.topology: the Ops section's five views (grouping key, metric, question, what no endpoint provides). */
    val topology: TopologyModel.Decl by lazy { TopologyModel.parseDecl(doc(C3Doc.UI_TOPOLOGY)) }
    val infraSlice: JsonObject by lazy { element(doc(C3Doc.INFRA_SLICE)) as? JsonObject ?: JsonObject(emptyMap()) }
    val opsBaseUrl: String get() = doc(C3Doc.C3_OPS_BASE_URL)

    /** The Infra section's data: data/fleet_slice.json, derived by data/gen_fleet_slice.py from the fleet's own declarations. */
    val fleet: FleetModel.Slice by lazy { FleetModel.parse(doc(C3Doc.FLEET_SLICE)) }

    /** ui.private_sources (build.json): WHERE the owner's private data lives; the content is never baked (pages/PrivateData.kt). */
    val privateSources: Map<String, com.diegonmarcos.cloudc3.pages.PrivateData.Source> by lazy {
        com.diegonmarcos.cloudc3.pages.PrivateData.parseSources(doc(C3Doc.UI_PRIVATE_SOURCES))
    }

    /** data/public_identities.json: the owner's public email addresses, declared directly (the private source can add to them). */
    val publicIdentities: List<com.diegonmarcos.cloudc3.pages.PrivateData.Identity> by lazy {
        com.diegonmarcos.cloudc3.pages.PrivateData.parseIdentities(doc(C3Doc.PUBLIC_IDENTITIES))
    }

    /** data/api_providers.json (#1471): the third-party API providers of Infra > APIs, with secret NAMES only. */
    val apiProviders: com.diegonmarcos.cloudc3.pages.ApiProviders.Decl by lazy {
        com.diegonmarcos.cloudc3.pages.ApiProviders.parse(doc(C3Doc.API_PROVIDERS))
    }

    /** data/api_providers.json::fleet_endpoints (#1718): the fleet services with their public and mesh URLs, Infra > APIs > C3 Endpoints. */
    val fleetEndpoints: com.diegonmarcos.cloudc3.pages.FleetEndpoints.Decl by lazy {
        com.diegonmarcos.cloudc3.pages.FleetEndpoints.parse(doc(C3Doc.API_PROVIDERS))
    }

    /** data/api_providers.json::mcp_catalogue (#1725): the C3 MCP servers, their tools and c3-api routes, Infra > APIs > C3 MCP. */
    val c3Mcp: com.diegonmarcos.cloudc3.pages.C3Mcp.Decl by lazy {
        com.diegonmarcos.cloudc3.pages.C3Mcp.parse(doc(C3Doc.API_PROVIDERS))
    }

    /** data/orch_flow.json (#1954): the Stores > Home pipeline stages and pipelines. */
    /** #2210 Group > Category of every declared action, from the CI taxonomy baked inside the orch-flow blob. */
    val ciTaxonomy: com.diegonmarcos.cloudc3.pages.ActionTaxonomy.Taxonomy by lazy {
        com.diegonmarcos.cloudc3.pages.ActionTaxonomy.parse(runCatching { (element(doc(C3Doc.ORCH_FLOW)) as? JsonObject)?.get("ci_taxonomy")?.toString() }.getOrNull())
    }
    val orchFlow: com.diegonmarcos.cloudc3.pages.OrchFlow.Decl by lazy { com.diegonmarcos.cloudc3.pages.OrchFlow.parse(doc(C3Doc.ORCH_FLOW)) }

    /** data/ops_maps.json (#1480): the Ops maps, and the wg-mesh snapshot (data/mesh.json) the Network map reads. */
    val opsMaps: JsonObject by lazy { element(doc(C3Doc.OPS_MAPS)) as? JsonObject ?: JsonObject(emptyMap()) }
    /** #2119 the alert channel catalogue (data/alert_channels.json, generated in cloudy-u-containers), Obsv > Alerts' fallback. */
    val alertChannels: JsonObject? by lazy { element(doc(C3Doc.ALERT_CHANNELS)) as? JsonObject }
    /** #2152 data/tests_declared.json: every declared test (scripts, workflows, API suites) Health > Tests lists. */
    val testsDeclared: JsonObject by lazy { element(doc(C3Doc.TESTS_DECLARED)) as? JsonObject ?: JsonObject(emptyMap()) }
    /** data/mail_stack.json (#1926): the Ops > Mail tables and the two declared topologies with their probe bindings. */
    val mailStack: com.diegonmarcos.cloudc3.pages.MailStack.Decl by lazy {
        com.diegonmarcos.cloudc3.pages.MailStack.parseDecl(doc(C3Doc.MAIL_STACK))
    }
    val meshJson: JsonObject by lazy { element(doc(C3Doc.MESH_JSON)) as? JsonObject ?: JsonObject(emptyMap()) }
    /** data/vpn_framework.json (#2015, generated by data/gen_vpn_framework.py): the 3-tier VPN framework Network > VPN renders. */
    val vpnFramework: JsonObject by lazy { element(doc(C3Doc.VPN_FRAMEWORK)) as? JsonObject ?: JsonObject(emptyMap()) }

    /** data/routing_decl.json (#2167, generated by data/gen_routing_decl.py): the DNS and Caddy declarations Network > Routing shows and stages edits against. */
    val routingDecl: com.diegonmarcos.cloudc3.pages.DeclEdit.Decl by lazy { com.diegonmarcos.cloudc3.pages.DeclEdit.parse(doc(C3Doc.ROUTING_DECL)) }

    /** data/storage_decl.json (#2469, data/gen_storage_decl.py): planned storage and container mounts of Infra > Storage. */
    val storageDecl: com.diegonmarcos.cloudc3.pages.StorageDecl.Decl by lazy { com.diegonmarcos.cloudc3.pages.StorageDecl.parse(doc(C3Doc.STORAGE_DECL)) }
    /** data/net_decl.json (#2218, generated by data/gen_net_decl.py): the SSO, HTTPS/TLS and DNS layers declarations. */
    val netDecl: com.diegonmarcos.cloudc3.cloud.NetDecl.Decl by lazy { com.diegonmarcos.cloudc3.cloud.NetDecl.parse(doc(C3Doc.NET_DECL)) }

    /** data/mesh_peers.json (#2167): the mesh peer SoT mirror, read through [com.diegonmarcos.cloudc3.pages.VpnPeers] (the one provider of Network > VPN > Peers). */
    val meshPeers: com.diegonmarcos.cloudc3.pages.VpnPeers.Decl by lazy { com.diegonmarcos.cloudc3.pages.VpnPeers.parse(doc(C3Doc.MESH_PEERS)) }

    /** data/container_projects.json: which project each container belongs to (Containers sub-pages). */
    val containerProjects: com.diegonmarcos.cloudc3.pages.ContainerProjects.Decl by lazy {
        com.diegonmarcos.cloudc3.pages.ContainerProjects.parse(doc(C3Doc.CONTAINER_PROJECTS), doc(C3Doc.REPOS_DECLARED)).let { d ->
            d.copy(hostIds = com.diegonmarcos.cloudc3.pages.ContainerHosts.derive(fleet, com.diegonmarcos.cloudc3.pages.ContainersSource.bundled, d.vm.hostOrder).map { it.id })  // #1971 derived, not typed
        }
    }

    /** Renamed section ids (old -> new) and moved page ids (old -> "section/page"). */
    data class Aliases(val sections: Map<String, String> = emptyMap(), val pages: Map<String, String> = emptyMap())

    fun parseAliases(text: String): Aliases {
        val o = element(text) as? JsonObject ?: return Aliases()
        fun map(k: String) = (o[k] as? JsonObject)?.mapNotNull { (a, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { a to it } }?.toMap().orEmpty()
        return Aliases(map("sections"), map("pages"))
    }

    // ── parsing ───────────────────────────────────────────────────────────

    /** #2207 one document by name from the platform source (the Android build bakes them, the wasm page reads them from its declared routes). */
    private fun doc(d: C3Doc): String = C3Data.document(d)

    @OptIn(ExperimentalEncodingApi::class)
    fun decode(b64: String): String =
        if (b64.isBlank()) "" else runCatching { Base64.Default.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(b64.filterNot { it.isWhitespace() }).decodeToString() }.getOrDefault("")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun element(text: String): JsonElement? =
        if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun objects(e: JsonElement?): List<JsonObject> = when (e) {
        is JsonArray -> e.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(e)
        else -> emptyList()
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /**
     * ui.external_apps. An entry with no package is DROPPED, because a tile that cannot name
     * the app it opens is exactly the "tab that opens nothing" the ac_c3-watchtower
     * application-id note warns about; the tester asserts the parsed count equals the
     * declared count so the drop cannot pass unnoticed.
     */
    fun parseExternalApps(text: String): List<ExternalAppDecl> = objects(element(text)).mapNotNull { o ->
        val id = o.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val pkg = o.str("package")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        ExternalAppDecl(id = id, icon = o.str("icon") ?: "", packageName = pkg)
    }

    /**
     * Every icon name any declaration uses. These are DRAWABLE names now, not Compose
     * vocabulary keys, so the tester holds them against res/drawable in both directions:
     * a name with no file resolves to 0 and draws a blank square.
     */
    fun iconNames(): Set<String> =
        (tabs.map { it.icon } +
            externalApps.map { it.icon } +
            nav.sections.flatMap { s -> s.allPages().map { it.icon } } +
            iconDefault)
            .filter { it.isNotBlank() }
            .toSet()
}
