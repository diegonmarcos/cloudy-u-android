package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.C3MeshFragment
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.ops.dagu.DaguFragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #648 the three paged content tabs. Each one is only two things: WHICH declaration it
 * reads, and WHICH fragment each of its declared page ids resolves to. Everything else —
 * the strip, the selection, the swap, the state restore — is [PagedFragment].
 *
 * Every page id below resolves to a real, working fragment. That is not a coincidence, it
 * is the rule this ticket added: a page is DECLARED when it is implemented and not before,
 * so there is no "not built yet" body anywhere in this app and no flag that could excuse
 * one. The pages still to arrive (the GHA / Dagu / commit feeds, the ntfy centre, the
 * container dashboards) are absent from build.json until their fragments exist.
 */

/**
 * INFRA - the fleet's hardware and accounts (#1437, #1471) under three declared horizontal parents (#2250, build.json ui.sections[infra].parents):
 * Bare = the rows Infra Cloud (Providers, VMs, Containers-as-Service, Containers-Node-Python, Storage) and Infra Bare (Desktop, Mobile, Gadgets);
 * Services = the rows API (one page per group of data/api_providers.json) and Domains (Private, Public); Diagrams = the Topology section, drawn
 * whole by [TopologyFragment]. Each Infra page is [InfraSectionFragment] over data/fleet_slice.json (derived from the fleet's own declarations,
 * never typed here), refreshed live from c3-infra-api where it can say more. The projects table is Projects > Docs > Table.
 */
class InfraFragment : PagedFragment() {
    private val parents = Declarations.hierarchy.parentsOf("infra")
    private var parentSel by mutableStateOf(parents.firstOrNull()?.id.orEmpty())
    /** The Diagrams page a deep link or a restore asked for ("" = its first). */
    private var diagramPage = ""
    private val current get() = parents.firstOrNull { it.id == parentSel }

    override fun pages(): List<NavPage> = Declarations.infraPages
    override fun sectionKey(): Any = parentSel
    override fun section() = Declarations.nav.section("infra")?.let { s ->
        val groups = s.groups.filter { it.id in current?.groups.orEmpty() }
        s.copy(groups = groups, pages = groups.flatMap { it.pages })
    }
    override fun ownBody(): Boolean = !current?.hosts.isNullOrBlank()

    override fun onSelected(id: String?) {
        val group = Declarations.nav.section("infra")?.groups?.firstOrNull { g -> g.pages.any { it.id == id } } ?: return
        parents.firstOrNull { group.id in it.groups }?.let { parentSel = it.id }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val want = savedInstanceState?.getString(STATE_PARENT) ?: arguments?.getString(ARG_PAGE) ?: return
        val diagrams = parents.firstOrNull { p -> p.hosts.isNotBlank() && Declarations.nav.section(p.hosts)?.allPages()?.any { it.id == want } == true }
        val parent = parents.firstOrNull { it.id == want } ?: diagrams ?: return
        if (diagrams != null) diagramPage = want
        // a parent picked by itself (drawer, title dropdown) shows the first page of its own first row, never another parent's
        if (selectedTop == null) openPage((Declarations.nav.section("infra")?.groups?.firstOrNull { it.id == parent.groups.firstOrNull() }?.pages?.firstOrNull() ?: pages().firstOrNull())?.id.orEmpty())
        parentSel = parent.id
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (ownBody()) outState.putString(STATE_PARENT, diagramPage.ifBlank { parentSel })
    }

    /** The parents, drawn by the shared second row; a row parent opens its first page, Diagrams draws the hosted section. */
    @Composable
    override fun AboveStrip() {
        NavBarTopSecondRow(
            pages = parents.map { NavPage(it.id, it.label, it.icon) },
            selectedId = parentSel,
            onSelect = { pick ->
                parents.firstOrNull { it.id == pick.id }?.let { p ->
                    Declarations.nav.section("infra")?.groups?.firstOrNull { it.id == p.groups.firstOrNull() }?.pages?.firstOrNull()?.let { openPage(it.id) }
                    parentSel = p.id
                }
            },
            underTopChrome = false,
        )
    }

    @Composable
    override fun OwnBody(modifier: Modifier) {
        val hosted = current?.hosts.orEmpty()
        C3FragmentHost(fm = childFragmentManager, containerId = R.id.page_container, key = "hosted|$hosted", modifier = modifier) {
            TopologyFragment().apply { arguments = PagedFragment.args(hosted, diagramPage.ifBlank { null }) }
        }
    }

    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "providers" -> InfraSectionFragment.newInstance(InfraSections.PROVIDERS)
        "machines" -> InfraSectionFragment.newInstance(InfraSections.MACHINES)
        "serverless" -> InfraSectionFragment.newInstance(InfraSections.SERVERLESS)
        "storage" -> InfraSectionFragment.newInstance(InfraSections.STORAGE)
        "node_python" -> InfraSectionFragment.newInstance(InfraSections.NODE_PYTHON)
        "desktop" -> InfraSectionFragment.newInstance(InfraSections.DESKTOP)
        "mobile" -> InfraSectionFragment.newInstance(InfraSections.MOBILE)
        "gadgets" -> InfraSectionFragment.newInstance(InfraSections.GADGETS)
        "domains_public" -> InfraSectionFragment.newInstance(InfraSections.DOMAINS_PUBLIC)
        "domains" -> InfraSectionFragment.newInstance(InfraSections.DOMAINS)
        else -> Declarations.apiProviders.groupOfPage(pageId)?.let { InfraSectionFragment.newInstance(pageId) }
    }

    private companion object { const val STATE_PARENT = "c3_infra_parent" }
}

/* #2171 the Containers tab is merged into Projects (Apps by Proj | Apps by Host rows): ProjectsFragment (pages/ProjectsPages.kt) draws what
 * ContainersFragment drew, ids unchanged. The maps of Cloud C3 are gathered in the Topology tab: TopologyFragment (pages/TopologyPages.kt). */

/**
 * STORES (#2168) - TWO ROWS declared in build.json (`nav_mode: horizontal_two_rows` + `groups`) and drawn by the fleet's shared
 * [com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows] (see [PagedFragment]), never a row of this app's own: Pipeline | Releases | Deployments, and under
 * them Commits | Actions | Queue | Builds, All | Images | Bin, Deployments | History (#2208). Every page but Topology is one [StoresBoardFragment]
 * (cache first, one header whose counts are the filters, rows, a detail sheet); the page ids are `stores_*`, the old ids (Apps, Home, Agents, Dagu, Drift, Installs, ...)
 * are ui.aliases.pages.
 */
class StoresFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.storesPages
    override fun section() = Declarations.nav.section("stores")
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        // #2219 Tickets (the Product Backlog index) and Agents (the sessions the usage beacon reported)
        "stores_tickets_open" -> StoresBoardFragment.newInstance("tickets_open")
        "stores_tickets_all" -> StoresBoardFragment.newInstance("tickets_all")
        "stores_tickets_owner" -> StoresBoardFragment.newInstance("tickets_owner")
        "stores_tickets_phone" -> StoresBoardFragment.newInstance("tickets_phone")
        "stores_tickets_done" -> StoresBoardFragment.newInstance("tickets_done")
        "stores_agents_active" -> StoresBoardFragment.newInstance("agents_active")
        "stores_agents_idle" -> StoresBoardFragment.newInstance("agents_idle")
        "stores_agents_history" -> StoresBoardFragment.newInstance("agents_history")
        "stores_commits" -> StoresBoardFragment.newInstance("commits")
        "stores_workflows" -> StoresBoardFragment.newInstance("actions")   // #2208 Actions (the id stays: aliases and links)
        "stores_queues" -> StoresBoardFragment.newInstance("queues")
        "stores_builds" -> StoresBoardFragment.newInstance("builds")
        "stores_releases" -> StoresBoardFragment.newInstance("releases")
        "stores_images" -> StoresBoardFragment.newInstance("images")
        "stores_bin" -> StoresBoardFragment.newInstance("bin")
        "stores_deployments" -> StoresBoardFragment.newInstance("deployments")
        "stores_drift" -> StoresBoardFragment.newInstance("drift")
        else -> null
    }
}

/**
 * OPS, labelled Obsv since #2047 (id unchanged; its Network group is Network > VPN > Topo, its Obsv group is labelled Logs). (#1480, #1495: the catalog pages Security, Tests, Metrics, Alerts, Notify draw their API routes and MCP tools from data/c3_hierarchy.json via [OpsMapFragment]): Network Mail | Health Obsv (Orchestration moved to the Stores tab, #1942), one top page each, every one a nested strip of views (build.json,
 * ids `<page>_<view>`). Network and Mail are the maps of data/ops_maps.json ([OpsMapFragment], derived from mesh.json, infra_slice.json
 * and containers_declared.json); Orchestration is the CI/CD flow map, then the topology views and Agents ([TopologyViewFragment] over
 * ui.topology); Health is Summary | Infra | Services | Containers | Engines ([HealthPageFragment], #2155); Observability is the logs catcher [OpsLogsFragment].
 */
class OpsFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.opsPages
    // #2105 Obsv > Analytics is ONE console (Matomo, Umami and Both merged are its data sources, not sub-pages)
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "analytics" -> AnalyticsFragment.newInstance()
        "self_healing" -> SelfHealingFragment.newInstance()   // #2270
        else -> null
    }

    /**
     * A nested page `<page>_<view>`: the view is the rest of its id. #2155 Health is Summary | Infra | Services | Containers | Engines, one
     * [HealthPageFragment] each; Alerts lists Channels Apps | Websites | Infra | Network | Stores | Obsv (the declared page's `section`, #2206); the old ids of
     * both are ui.aliases. (#2047 Network is Network > VPN > Topo, Mail is under Projects; #2105 Analytics is one console, a top page.)
     */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = if (parentId == "${HealthBoard.PARENT}_infra" || parentId == "${HealthBoard.PARENT}_network")
        // #2248 the second-row views of Infra and Network: ops_health_<page>_<view>
        HealthPageFragment.newInstance(parentId.removePrefix("${HealthBoard.PARENT}_"), leafId.removePrefix("${parentId}_"))
    else when (leafId.removePrefix("${parentId}_")) {
        "summary" -> HealthPageFragment.newInstance(HealthBoard.SUMMARY)
        "infra" -> if (parentId == HealthBoard.PARENT) HealthPageFragment.newInstance(HealthBoard.INFRA) else alertsPage(leafId)
        "network" -> if (parentId == HealthBoard.PARENT) HealthPageFragment.newInstance(HealthBoard.NETWORK) else alertsPage(leafId)
        "stores" -> if (parentId == HealthBoard.PARENT) HealthPageFragment.newInstance(HealthBoard.STORES) else alertsPage(leafId)
        "apps" -> if (parentId == HealthBoard.PARENT) HealthPageFragment.newInstance(HealthBoard.APPS) else alertsPage(leafId)
        "webs" -> HealthPageFragment.newInstance(HealthBoard.WEBS)
        "sec" -> HealthPageFragment.newInstance(HealthBoard.SEC)
        "containers" -> HealthPageFragment.newInstance(HealthBoard.CONTAINERS)
        "engines" -> HealthPageFragment.newInstance(HealthBoard.ENGINES)
        // #2219 Apps by Proj and Apps by Host moved here from the Projects tab: the former Containers rows, drawn by AppsFragment
        "apps_proj" -> if (parentId == HealthBoard.PARENT) AppsFragment.newInstance("proj") else null
        "apps_host" -> if (parentId == HealthBoard.PARENT) AppsFragment.newInstance("host") else null
        "logs" -> OpsLogsFragment()
        "logcat" -> LogcatFleetFragment.newInstance()   // #2209 Obsv > Logs > Logcat Fleet
        "websites" -> alertsPage(leafId)
        "obsv" -> alertsPage(leafId)   // #2206 Channels Obsv
        else -> null
    }

    /** #2119 the page's declared `section` (build.json ui.sections[ops] pages[alerts]) picks what the Alerts page lists. */
    private fun alertsPage(leafId: String): Fragment? =
        Alerts.decl(Declarations.uiSectionsJson).pages.firstOrNull { it.id == leafId }?.let { AlertsFragment.newInstance(it.section) }
}

/**
 * NETWORK (#2167) - the Network bottom tab, TWO ROWS declared in build.json (`nav_mode: horizontal_two_rows` + `groups`) and drawn by the fleet's
 * shared [com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows] (see [PagedFragment]), never a row of this app's own:
 * VPN = Health (the Probes are a section of it) | Topo | Tiers | Peers | Keys; Routing = Public | Private | DNS | Caddy.
 * Topo (#2047, the former Ops > Network) nests Hub | Mesh WG WS CF1 | Routes | Security. Public and Private are one probed table each
 * ([RoutingFragment]), DNS and Caddy the declarative viewers and editors; each draws its own topology section. The pages this replaces
 * (vpn, vpn_probes, net_public_auth, net_public_open, net_c3, net_dns) are ui.aliases.pages.
 */
class NetworkFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.networkPages
    override fun section() = Declarations.nav.section("network")
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "vpn_t0", "vpn_t1", "vpn_t2", "vpn_t3", "vpn_peers", "vpn_keys" -> VpnFragment.newInstance(pageId.removePrefix("vpn_"))
        "net_readme" -> ReadmeFragment.newInstance("prj-unix-cloudy_readme")
        // #2218 HTTPS/TLS, the DNS layers and SSO read data/net_decl.json (NetFragment)
        "rt_tls" -> NetFragment.newInstance("tls")
        "dns_public", "dns_private", "sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis" -> NetFragment.newInstance(pageId)
        "rt_public" -> RoutingFragment.newInstance(RoutingModel.Kind.PUBLIC)
        "rt_private" -> RoutingFragment.newInstance(RoutingModel.Kind.PRIVATE)
        "rt_dns" -> RoutingFragment.newInstance(RoutingModel.Kind.DNS)
        "rt_caddy" -> RoutingFragment.newInstance(RoutingModel.Kind.CADDY)
        else -> null
    }
    /** A page of VPN > Topo (`net_<view>`: Hub, then the former Ops > Network pages). */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = when (parentId) {
        "net" -> networkTopoLeaf(leafId)
        "net_health" -> networkHealthLeaf(leafId)
        else -> null
    }
}

/** #2218 Home > Health: VPN (the former VPN > Health, Probes included), Containers (production), Public and Private Routes (uptime). */
internal fun networkHealthLeaf(leafId: String): Fragment? = when (leafId) {
    "vpn_health" -> VpnFragment.newInstance("health")
    "net_health_containers" -> HealthPageFragment.newInstance(HealthBoard.CONTAINERS)
    "net_health_public" -> RoutingFragment.newInstance(RoutingModel.Kind.PUBLIC)
    "net_health_private" -> RoutingFragment.newInstance(RoutingModel.Kind.PRIVATE)
    else -> null
}

/**
 * #2047 Topo (was Ops > Network, the same pages and ids): Mesh WG WS CF1 (WireGuard + WG Mesh merged, #2012) and Security (Auth + Security
 * merged) are pages with in-page sections (data/ops_maps.json nav_views); Routes is the Network topology viewer. #2167 Hub is the VPN drawing.
 * #2171 shared: the Topology tab draws the same four through this one function (`net_<view>` ids, or the bare view).
 */
internal fun networkTopoLeaf(leafId: String): Fragment? = when (leafId.removePrefix("net_")) {
    // #2218 Home > Topo: Repos and Containers (the declaration tables) and VPN Tiers (the former VPN > Tiers page, id vpn_tiers) join the four views
    "repos" -> RoutesTableFragment.newInstance(only = ContainersSource.current().entries.filter { it.role == "repo" }.map { it.name }.toSet())
    "containers" -> RoutesTableFragment.newInstance(only = ContainersSource.current().entries.filter { it.role != "repo" }.map { it.name }.toSet())
    "vpn_tiers" -> VpnFragment.newInstance("tiers")
    "hub" -> VpnTopoFragment.newInstance()
    "wgmesh" -> SubTabsFragment.newInstance("net_wgmesh")
    "network" -> NetViewerFragment.newInstance("net_network")
    "security" -> SubTabsFragment.newInstance("net_security")
    else -> null
}

/* #2047 the Services tab (#2012) is the Projects tab now: ProjectsFragment (pages/ProjectsPages.kt). Its pages are Projects > Unix > Cloudy >
 * Services, same ids, each Containers > Table the same navViewTable over the same nav_views rows; the link page is svc_network_link. */

/**
 * CONFIGS — #1443 starts General | Perms | About (the fleet's shared pages of libs:ui-nav-bars), then this app's own settings.
 * Its own build-info card is [AboutFragment], real because everything it shows is baked.
 */
class ConfigsFragment : PagedFragment() {
    // #1630 {own tabs} | Agents, Perms, Logcat, X-Ray App, About: the declared pages through the fleet tail (the tail pages are libs:ui-nav-bars').
    override fun pages(): List<NavPage> = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(Declarations.configsPages)
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "general" -> FleetConfigsPageFragment.newInstance(pageId)
        "perms" -> FleetConfigsPageFragment.newInstance(pageId)
        "about" -> FleetConfigsPageFragment.newInstance(pageId)
        "build" -> AboutFragment()
        "plugins" -> OpsMapFragment.newInstance("hier_plugins")
        // #1630 Agents / Logcat / X-Ray App are the opt-in libs' tail tabs (withTail above), not declared pages
        else -> if (com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.isOptInTail(pageId)) FleetConfigsPageFragment.newInstance(pageId) else null
    }
}

/** #1443 One of the fleet's shared Configs pages (General, Perms, About) as a tab page; the pages are libs:ui-nav-bars', drawn once for the fleet. */
class FleetConfigsPageFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(arguments?.getString(ARG_PAGE).orEmpty(), onAppConfigs = { (parentFragment as? PagedFragment)?.openPage("build") })
    }

    companion object {
        private const val ARG_PAGE = "page"
        fun newInstance(pageId: String) = FleetConfigsPageFragment().apply {
            arguments = Bundle().apply { putString(ARG_PAGE, pageId) }
        }
    }
}

/**
 * Drawn ONLY when a declared page id resolves to no fragment — a declaration that is not
 * true. It names the id and says what is wrong, because the alternative (an empty pane) is
 * indistinguishable from a page that legitimately has nothing to show. It is not a
 * placeholder to ship behind: test-c3-shell.sh fails the build if any declared page reaches
 * it, so on a shipped APK this class is unreachable by construction.
 */
class UndeclaredPageFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val p = LocalKitPalette.current
        Text(
            stringResource(R.string.page_has_no_body, arguments?.getString(ARG_PAGE) ?: ""),
            color = p.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 16.dp),
        )
    }

    companion object {
        private const val ARG_PAGE = "page"
        fun newInstance(pageId: String) = UndeclaredPageFragment().apply {
            arguments = Bundle().apply { putString(ARG_PAGE, pageId) }
        }
    }
}
