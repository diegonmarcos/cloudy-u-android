package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
 * INFRA - the fleet's hardware and accounts in four declared rows (#1437, #1471): Bare = Providers, VMs, Containers-as-Service, Containers-Node-Python, Storage; APIs = one page per group of data/api_providers.json (AI, Scraper); Personal = Desktop, Mobile, Gadgets; Domains = Private, Public (was:
 * Electronics, Domains. Each page is [InfraSectionFragment] over data/fleet_slice.json (derived from the fleet's own
 * declarations, never typed here), refreshed live from c3-infra-api where it can say more. Containers - the DBs, APIs
 * and MCPs among them - are NOT on this section: they live in Containers (Topology and Table).
 */
class InfraFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.infraPages
    override fun section() = Declarations.nav.section("infra")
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
        "projects" -> InfraSectionFragment.newInstance(InfraSections.PROJECTS)
        else -> Declarations.apiProviders.groupOfPage(pageId)?.let { InfraSectionFragment.newInstance(pageId) }
    }
}

/**
 * CONTAINERS (was Topology) - #1941 four rows: the project category (the Cloud Me Proj groups, plus All), the project names of that
 * category, Topology | Table, and the page's own Filters row (see [ContainersChrome]). Every project is a declared page (build.json) with a
 * nested Topology | Table switch (#1454). `topology` is the SuperApp's Topology page minus its address cards: [C3StackFragment] over
 * ui.carried_c3.stack_topology, scoped to the project; `table` is [RoutesTableFragment]: the sortable, filterable table over the
 * same containers. Which project a container belongs to is data/container_projects.json (ContainerProjects), never code. Agents
 * moved to Ops (#1454).
 */
class ContainersFragment : PagedFragment() {
    /** #1982 the VM row's choice (a VM page id; blank = All) and the Projects row's category (blank = All); the project is the selected page. */
    private var vmSel by androidx.compose.runtime.mutableStateOf("")
    private var catSel by androidx.compose.runtime.mutableStateOf("")

    override fun pages(): List<NavPage> = Declarations.containersPages
    override fun pageFragment(pageId: String): Fragment? = null

    @Composable
    override fun Content() {
        val decl = Declarations.containerProjects
        val allPages = remember { pages() }
        // #1982 the Projects row and the VM row are both always drawn and filter together (project AND VM; All = no filter on that row)
        val declared = remember { allPages.filterNot { decl.isVmPage(it.id) } }
        val vmPages = remember { allPages.filter { decl.isVmPage(it.id) } }
        val allPage = remember { ContainersNav.allPageOf(decl, declared) }
        val top = selectedTop ?: declared.first().id
        val vmAll = decl.vm.prefix + decl.vm.all
        // a VM page opened by id (a pivot link) is the All project page with that VM chosen
        val vmTop = decl.isVmPage(top)
        val projTop = if (vmTop) allPage.id else top
        val leaf = selectedLeaf?.let { if (vmTop) projTop + it.removePrefix(top) else it }
        val vmNow = if (vmTop) top else vmSel
        val catNow = if (vmTop || decl.project(top) == null) catSel else ""
        LaunchedEffect(top, leaf) {
            val tab = arguments?.getString(PagedFragment.ARG_TAB)
            val page = leaf ?: top
            if (tab != null) (activity as? PagedFragment.PageListener)?.onPageShown(tab, page)
        }
        val category = decl.project(projTop)?.category ?: catNow.ifBlank { ContainersNav.categoryOf(decl, declared, projTop) }
        val categories = ContainersNav.categories(decl, declared)
        val view = leaf?.removePrefix("${projTop}_")?.let { "_$it" }.orEmpty()
        // pick a page keeping the Topology | Table view; the VM choice is carried across a project pick
        fun go(page: String) { if (vmTop) vmSel = top; openPage(page + view) }
        // the scope the leaf pages draw: the AND of the chosen project (or category) and the chosen VM
        val scope = ContainersNav.scope(decl, projTop, catNow, vmNow).ifBlank { projTop }
        val views = allPages.firstOrNull { it.id == projTop }?.pages.orEmpty()
        val topology = leaf?.endsWith("_topology") == true
        val version = ContainersSource.version
        ContainersChrome(
            categories = categories, selectedCategory = category,
            onCategory = { c -> catSel = if (c == allPage.label) "" else c; go(allPage.id) },
            projects = ContainersNav.subProjects(decl, declared, category), selectedProject = projTop.takeIf { decl.project(it) != null },
            onProject = { catSel = ""; go(it.id) },
            vmPages = vmPages, selectedVm = vmNow.ifBlank { vmAll }, onVm = { v -> vmSel = if (v.id == vmAll) "" else v.id; if (vmTop) openPage(allPage.id + view) },
            projectsLabel = decl.vm.modes.firstOrNull { it.first == "projects" }?.second ?: "Projects", vmLabel = decl.vm.modes.firstOrNull { it.first == "vm" }?.second ?: "VM",
            views = views, selectedView = leaf, onView = { if (vmTop) { vmSel = top; openPage(it.id) } else selectLeaf(it.id) },
            filters = {
                if (topology) {
                    val scoped = remember(version, scope) { ContainerProjects.scope(decl, ContainersSource.current(), scope.takeIf { decl.scopeKnown(it) }) }
                    TopologyFilters(
                        vms = remember(scoped) { RoutesTableModel.vmOptions(scoped.entries.map { RoutesTableModel.Row("", "", "", "", "", it.host, "") }) },
                        types = remember(scoped) { RoutesTableModel.typeOptions(scoped.entries.map { RoutesTableModel.Row("", "", "", "", "", "", "", type = decl.typeOf(it)) }, decl.types) },
                    )
                }
            },
        ) { modifier ->
            if (leaf != null) C3FragmentHost(
                fm = childFragmentManager, containerId = R.id.page_container, key = "$leaf|$vmNow|$catNow", modifier = modifier,
            ) { leafFragment(scope, leaf) ?: UndeclaredPageFragment.newInstance(leaf) }
        }
    }

    /** A nested page `<project>_<view>` (build.json): the project is its parent page, the view the rest of its id. */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = when (leafId.removePrefix(leafId.substringBeforeLast("_") + "_")) {
        "topology" -> C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, parentId)
        "table" -> RoutesTableFragment.newInstance(parentId)
        else -> null
    }
}

/**
 * STORES (#2137, renamed from Orch #1942/#1954) - the fleet progress watcher and the CI/CD orchestration page: Builds and Installs (the Ship progress per service and per VM), Home (the pipeline flow with live status), Workflows, Deploy history, GH Releases
 * ([Table | Graph], the former Release page is its Graph), GHCR, the static Flow map, Dagu (libs:ops' own [DaguFragment]) and Agents. What is
 * deployed (the old Service and Declared pages) is in Containers. The page ids are `stores_*`; the old `orch_*` ids are ui.aliases.
 */
class StoresFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.storesPages
    /** #1954 the strip is four declared groups (Progress | Pipeline | Registries | CI/CD), as Infra's rows are. */
    override fun section() = Declarations.nav.section("stores")
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "stores_factory" -> StoresFactoryFragment.newInstance(FactoryViews.FLOOR)
        "stores_registry" -> StoresFactoryFragment.newInstance(FactoryViews.REGISTRY)
        "stores_matrix" -> StoresFactoryFragment.newInstance(FactoryViews.MATRIX)
        "stores_artifact" -> StoresFactoryFragment.newInstance(FactoryViews.ARTIFACT)
        "stores_builds" -> StoresBuildsFragment.newInstance()
        "stores_installs" -> StoresInstallsFragment.newInstance()
        "stores_home" -> OrchHomeFragment.newInstance()
        "stores_workflows" -> OrchWorkflowsFragment.newInstance()
        "stores_deploys" -> OrchDeploysFragment.newInstance()
        "stores_agents" -> AgentsFragment()
        "stores_dagu" -> DaguFragment.newInstance()
        "stores_gh_releases" -> GhReleasesViewerFragment.newInstance()
        "stores_ghcr" -> OrchRegistryFragment.newInstance(OrchRegistryFragment.KIND_GHCR)
        else -> null
    }

    /** #2149 By host nests Catalog, Installed and History: the nested page is the view after "stores_host_". */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = when (leafId.removePrefix("${parentId}_")) {
        "catalog" -> StoresFactoryFragment.newInstance(FactoryViews.CATALOG)
        "installed" -> StoresFactoryFragment.newInstance(FactoryViews.INSTALLED)
        "history" -> StoresFactoryFragment.newInstance(FactoryViews.HISTORY)
        else -> pageFragment(leafId)
    }
}

/**
 * OPS, labelled Obsv since #2047 (id unchanged; its Network group is Network > VPN > Topo, its Obsv group is labelled Logs). (#1480, #1495: the catalog pages Security, Tests, Metrics, Alerts, Notify draw their API routes and MCP tools from data/c3_hierarchy.json via [OpsMapFragment]): Network Mail | Health Obsv (Orchestration moved to the Stores tab, #1942), one top page each, every one a nested strip of views (build.json,
 * ids `<page>_<view>`). Network and Mail are the maps of data/ops_maps.json ([OpsMapFragment], derived from mesh.json, infra_slice.json
 * and containers_declared.json); Orchestration is the CI/CD flow map, then the topology views and Agents ([TopologyViewFragment] over
 * ui.topology); Health is [OpsHealthFragment]; Observability is the logs catcher [OpsLogsFragment].
 */
class OpsFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.opsPages
    // #2105 Obsv > Analytics is ONE console (Matomo, Umami and Both merged are its data sources, not sub-pages)
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "analytics" -> AnalyticsFragment.newInstance()
        else -> null
    }

    /** A nested page `<page>_<view>`: the view is the rest of its id; the Ops pivot links open the topology views by that view id. */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = when (leafId.removePrefix("${parentId}_")) {
        // #2047 the Network group (Mesh WG WS CF1, Routes, Security) is Network > VPN > Topo now: NetworkFragment resolves it.
        // #2047 Mail (Mail-Topo) moved to Projects > Unix > Cloudy > Services > Mail: ProjectsFragment resolves its three pages by kind.
        "uptime" -> OpsHealthFragment()
        "health" -> HealthDebugFragment.newInstance()
        // #2119 Health > Probes: Ping URL | Ping IP | Probe service | Probe API (one console, the mode is the declared `probe`), and Checks (Tests data)
        "probe_url" -> ProbesFragment.newInstance(Probes.URL)
        "probe_ip" -> ProbesFragment.newInstance(Probes.IP)
        "probe_svc" -> ProbesFragment.newInstance(Probes.SERVICE)
        "probe_api" -> ProbesFragment.newInstance(Probes.API)
        "checks" -> ChecksFragment.newInstance()
        // #2119 Metrics (now under Health), Observability = the ntfy centre, Alerts and Notify (now under Alerts) are `ops_health_metrics` / `alerts_stack` / `alerts_alerts` / `alerts_notify` (the old obs_* ids are ui.aliases)
        "stack" -> C3StackFragment.newInstance(C3StackFragment.STACK_OBSERVABILITY)
        "logs" -> OpsLogsFragment()
        "tests" -> XrayFragment.newInstance()
        "metrics" -> OpsMapFragment.newInstance("hier_$leafId")
        "alerts" -> OpsMapFragment.newInstance("hier_$leafId")
        "notify" -> OpsMapFragment.newInstance("hier_$leafId")
        // #2119 Obsv > Alerts > Channels Apps | Channels Websites | Channels Infra: the section is the declared page's `section`
        "apps" -> alertsPage(leafId)
        "websites" -> alertsPage(leafId)
        "infra" -> alertsPage(leafId)
        // #2047 Obsv > Analytics > Matomo | Umami are gone as pages (#2105): one console, the sources are its selector; the old ids are ui.aliases
        else -> null
    }

    /** #2119 the page's declared `section` (build.json ui.sections[ops] pages[alerts]) picks what the Alerts page lists. */
    private fun alertsPage(leafId: String): Fragment? =
        Alerts.decl(Declarations.uiSectionsJson).pages.firstOrNull { it.id == leafId }?.let { AlertsFragment.newInstance(it.section) }
}

/**
 * NETWORK (#2012) - the Network bottom tab: VPN (#2047 Topo, the former Ops > Network, then the #2011 pillars Tiers, Health, Peers, Probes, Keys) | Public Auth, Public Open | C3, DNS & Caddy.
 * Public Auth and Public Open are the Containers Table over the public services split by auth tier (data/ops_maps.json nav_views).
 */
class NetworkFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.networkPages
    override fun pageFragment(pageId: String): Fragment? = when (pageId) {
        "net_public_auth", "net_public_open" -> navViewTable(pageId)
        "net_c3" -> InfraSectionFragment.newInstance(NavViews.infraPage(Declarations.opsMaps, pageId))
        "net_dns" -> NetViewerFragment.newInstance(pageId)
        else -> null
    }
    /** A nested page `vpn_<view>`: the VPN pillar of that view; #2047 a page of VPN > Topo (`net_<view>`, the former Ops > Network). */
    override fun leafFragment(parentId: String, leafId: String): Fragment? = when {
        parentId == "vpn" && leafId.removePrefix("vpn_") in VpnTags.VIEWS -> VpnFragment.newInstance(leafId.removePrefix("vpn_"))
        parentId == "net" -> topoLeaf(leafId)
        else -> null
    }

    /**
     * #2047 Topo (was Ops > Network, the same pages and ids): Mesh WG WS CF1 (WireGuard + WG Mesh merged, #2012) and Security (Auth + Security
     * merged) are pages with in-page sections (data/ops_maps.json nav_views); Routes is the Network topology viewer.
     */
    private fun topoLeaf(leafId: String): Fragment? = when (leafId.removePrefix("net_")) {
        "wgmesh" -> SubTabsFragment.newInstance("net_wgmesh")
        "network" -> NetViewerFragment.newInstance(leafId)
        "security" -> SubTabsFragment.newInstance("net_security")
        else -> null
    }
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
