package com.diegonmarcos.cloudc3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import com.diegonmarcos.cloudc3.pages.C3NestedRows
import com.diegonmarcos.cloudc3.pages.C3PageState
import com.diegonmarcos.cloudc3.pages.C3PagedRows
import com.diegonmarcos.cloudc3.pages.C3ParentRows
import com.diegonmarcos.cloudc3.pages.NestedPages
import com.diegonmarcos.cloudc3.pages.asRows
import com.diegonmarcos.cloudc3.pages.platformAiPanel
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.TopBarSettings
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.agents.DASHBOARD_ASSET
import com.diegonmarcos.cloudc3.agents.MorpheusScreen
import com.diegonmarcos.cloudc3.agents.WatchdogScreen
import com.diegonmarcos.cloudc3.agents.MorpheusTab
import com.diegonmarcos.cloudc3.agents.Surfaces
import com.diegonmarcos.cloudc3.agents.WatchtowerScreen
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthHeadroom
import com.diegonmarcos.cloudc3.pages.SelfHealingScreen
import com.diegonmarcos.fleet.platform.WebHost
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.pages.Alerts
import com.diegonmarcos.cloudc3.pages.AlertsWebPage
import com.diegonmarcos.cloudc3.pages.AnalyticsPage
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.C3Http
import com.diegonmarcos.cloudc3.cloud.ContainerSheet
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.cloudc3.pages.ContainerProjects
import com.diegonmarcos.cloudc3.pages.ContainersSource
import com.diegonmarcos.cloudc3.pages.DeployActionsHost
import com.diegonmarcos.cloudc3.pages.DeployWebapps
import com.diegonmarcos.cloudc3.pages.DeployWebappsHost
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.cloudc3.pages.DeploysPage
import com.diegonmarcos.cloudc3.pages.DeploysPlatform
import com.diegonmarcos.cloudc3.pages.FleetLive
import com.diegonmarcos.cloudc3.pages.FleetLiveState
import com.diegonmarcos.cloudc3.pages.HomePage
import com.diegonmarcos.cloudc3.pages.InfraSectionScreen
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.cloudc3.pages.LinkPageScreen
import com.diegonmarcos.cloudc3.pages.MailStackPage
import com.diegonmarcos.cloudc3.pages.NavViews
import com.diegonmarcos.cloudc3.pages.NetDeclPage
import com.diegonmarcos.cloudc3.pages.NetTlsScreen
import com.diegonmarcos.cloudc3.pages.OpsLogsPage
import com.diegonmarcos.cloudc3.pages.OpsMapPage
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.RoutesStateStore
import com.diegonmarcos.cloudc3.pages.RoutesTableModel
import com.diegonmarcos.cloudc3.pages.RoutesTablePage
import com.diegonmarcos.cloudc3.pages.RoutingReport
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.TopologyModel
import com.diegonmarcos.cloudc3.pages.TopologyOverviewScreen
import com.diegonmarcos.cloudc3.pages.TopologyViewPage
import com.diegonmarcos.cloudc3.pages.platformConfigsPage
import com.diegonmarcos.cloudc3.pages.platformRoutesTableIo
import com.diegonmarcos.cloudc3.pages.releaseRunsOf
import com.diegonmarcos.cloudc3.pages.StoresNet
import com.diegonmarcos.cloudc3.pages.DeployTheme
import com.diegonmarcos.cloudc3.pages.DeployContainersHost
import com.diegonmarcos.cloudc3.pages.DeployContainers
import com.diegonmarcos.cloudc3.pages.DeployBinsHost
import com.diegonmarcos.cloudc3.pages.DeployBins
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRoute
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** Obsv > Health: every declared page and view under ops_health that is a board page (Apps by Proj and by Host are not). */
private val HEALTH_PAGES: List<String> by lazy { Declarations.nav.section("ops")?.allPages().orEmpty().map { it.id }.filter { healthPage(it) != null } + "net_health_containers" }

/** #2358 the pages this root draws (build.json::web.screens_on_web names them), each as the page mark the parity run reads. */
/** Obsv > Alerts: the section each declared Channels page lists. */
private val ALERT_PAGES: Map<String, String> by lazy { Alerts.decl(Declarations.uiSectionsJson).pages.associate { it.id to it.section } }

private val PAGE_MARKS: Map<String, Modifier> by lazy {
    mapOf(
    "home" to Modifier.fleetPage("home"),
    "providers" to Modifier.fleetPage("providers"),
    "providers_self" to Modifier.fleetPage("providers_self"),
    "st_nas" to Modifier.fleetPage("st_nas"),
    "st_drives" to Modifier.fleetPage("st_drives"),
    "st_kernel" to Modifier.fleetPage("st_kernel"),
    "st_volumes" to Modifier.fleetPage("st_volumes"),
    "st_endpoints" to Modifier.fleetPage("st_endpoints"),
    "machines" to Modifier.fleetPage("machines"),
    "serverless" to Modifier.fleetPage("serverless"),
    "node_python" to Modifier.fleetPage("node_python"),
    "storage" to Modifier.fleetPage("storage"),
    "desktop" to Modifier.fleetPage("desktop"),
    "mobile" to Modifier.fleetPage("mobile"),
    "gadgets" to Modifier.fleetPage("gadgets"),
    "domains" to Modifier.fleetPage("domains"),
    "domains_public" to Modifier.fleetPage("domains_public"),
    "rt_tls" to Modifier.fleetPage("rt_tls"),
    "dns_public" to Modifier.fleetPage("dns_public"),
    "dns_private" to Modifier.fleetPage("dns_private"),
    "sso_protocols" to Modifier.fleetPage("sso_protocols"),
    "sso_factors" to Modifier.fleetPage("sso_factors"),
    "sso_tools" to Modifier.fleetPage("sso_tools"),
    "sso_products" to Modifier.fleetPage("sso_products"),
    "sso_redis" to Modifier.fleetPage("sso_redis"),
    "analytics" to Modifier.fleetPage("analytics"),
    "prj-repos" to Modifier.fleetPage("prj-repos"),
    "prj-table" to Modifier.fleetPage("prj-table"),
    "prj-unix-webapps_docs_table" to Modifier.fleetPage("prj-unix-webapps_docs_table"),
    "prj-unix-superapp_docs_table" to Modifier.fleetPage("prj-unix-superapp_docs_table"),
    "prj-unix-superapp_apks_link" to Modifier.fleetPage("prj-unix-superapp_apks_link"),
    "prj-unix-superapp_svc_infra-api-cloud-superapp-mcp_containers_table" to Modifier.fleetPage("prj-unix-superapp_svc_infra-api-cloud-superapp-mcp_containers_table"),
    "prj-unix-linux_docs_table" to Modifier.fleetPage("prj-unix-linux_docs_table"),
    "prj-unix-cloudy_docs_table" to Modifier.fleetPage("prj-unix-cloudy_docs_table"),
    "svc_drive_containers_table" to Modifier.fleetPage("svc_drive_containers_table"),
    "svc_mail_containers_table" to Modifier.fleetPage("svc_mail_containers_table"),
    "mail_tables" to Modifier.fleetPage("mail_tables"),
    "mail_topology_inbound" to Modifier.fleetPage("mail_topology_inbound"),
    "mail_topology_outbound" to Modifier.fleetPage("mail_topology_outbound"),
    "svc_chat_containers_table" to Modifier.fleetPage("svc_chat_containers_table"),
    "svc_analytics_containers_table" to Modifier.fleetPage("svc_analytics_containers_table"),
    "svc_others_containers_table" to Modifier.fleetPage("svc_others_containers_table"),
    "svc_dns_containers_table" to Modifier.fleetPage("svc_dns_containers_table"),
    "svc_c3_containers_table" to Modifier.fleetPage("svc_c3_containers_table"),
    "svc_network_containers_table" to Modifier.fleetPage("svc_network_containers_table"),
    "svc_network_link" to Modifier.fleetPage("svc_network_link"),
    "svc_agi_containers_table" to Modifier.fleetPage("svc_agi_containers_table"),
    "svc_stores_link" to Modifier.fleetPage("svc_stores_link"),
    "svc_obsv_link" to Modifier.fleetPage("svc_obsv_link"),
    "prj-capital-finterm_svc_infra-obs-ntfy_containers_table" to Modifier.fleetPage("prj-capital-finterm_svc_infra-obs-ntfy_containers_table"),
    "prj-unix-cloudme_docs_table" to Modifier.fleetPage("prj-unix-cloudme_docs_table"),
    "prj-unix-cloudme_apks_link" to Modifier.fleetPage("prj-unix-cloudme_apks_link"),
    "prj-unix-cloudme_svc_infra-api-cloud-me-api_containers_table" to Modifier.fleetPage("prj-unix-cloudme_svc_infra-api-cloud-me-api_containers_table"),
    "prj-cg-omniverse_docs_table" to Modifier.fleetPage("prj-cg-omniverse_docs_table"),
    "prj-cg-zirkusverse_docs_table" to Modifier.fleetPage("prj-cg-zirkusverse_docs_table"),
    "prj-capital-cb_docs_table" to Modifier.fleetPage("prj-capital-cb_docs_table"),
    "prj-capital-pm_docs_table" to Modifier.fleetPage("prj-capital-pm_docs_table"),
    "prj-capital-finterm_docs_table" to Modifier.fleetPage("prj-capital-finterm_docs_table"),
    "prj-capital-finterm_svc_user-fin-fin-api_containers_table" to Modifier.fleetPage("prj-capital-finterm_svc_user-fin-fin-api_containers_table"),
    "prj-capital-finterm_svc_user-news-news-gdelt_containers_table" to Modifier.fleetPage("prj-capital-finterm_svc_user-news-news-gdelt_containers_table"),
    "prj-hardtech-biomed_docs_table" to Modifier.fleetPage("prj-hardtech-biomed_docs_table"),
    "prj-hardtech-cad_docs_table" to Modifier.fleetPage("prj-hardtech-cad_docs_table"),
    "prj-hardtech-deepxtech_docs_table" to Modifier.fleetPage("prj-hardtech-deepxtech_docs_table"),
    "prj-wiki-modernsc_docs_table" to Modifier.fleetPage("prj-wiki-modernsc_docs_table"),
    "prj-wiki-arcanum_docs_table" to Modifier.fleetPage("prj-wiki-arcanum_docs_table"),
    "prj-wiki-projects_docs_table" to Modifier.fleetPage("prj-wiki-projects_docs_table"),
    "prj-projects-endeavours_docs_table" to Modifier.fleetPage("prj-projects-endeavours_docs_table"),
    "prj-projects-duckpeng_docs_table" to Modifier.fleetPage("prj-projects-duckpeng_docs_table"),
    "prj-lecole42-algo_docs_table" to Modifier.fleetPage("prj-lecole42-algo_docs_table"),
    "prj-lecole42-graphic_docs_table" to Modifier.fleetPage("prj-lecole42-graphic_docs_table"),
    "prj-lecole42-system_docs_table" to Modifier.fleetPage("prj-lecole42-system_docs_table"),
    "prj-lecole42-mylibs_docs_table" to Modifier.fleetPage("prj-lecole42-mylibs_docs_table"),
    "prj-lecole42-curriculum_docs_table" to Modifier.fleetPage("prj-lecole42-curriculum_docs_table"),
    "prj-lecole42-agentic_docs_table" to Modifier.fleetPage("prj-lecole42-agentic_docs_table"),
    "prj-lecole42-datascience_docs_table" to Modifier.fleetPage("prj-lecole42-datascience_docs_table"),
    "prj-lecole42-machinelearning_docs_table" to Modifier.fleetPage("prj-lecole42-machinelearning_docs_table"),
    "prj-lecole42-cyberwarfare_docs_table" to Modifier.fleetPage("prj-lecole42-cyberwarfare_docs_table"),
    "prj-lecole42-dev_docs_table" to Modifier.fleetPage("prj-lecole42-dev_docs_table"),
    "all_table" to Modifier.fleetPage("all_table"),
    "cat-unix_all_table" to Modifier.fleetPage("cat-unix_all_table"),
    "pj-unix-webapps_table" to Modifier.fleetPage("pj-unix-webapps_table"),
    "pj-unix-superapp_table" to Modifier.fleetPage("pj-unix-superapp_table"),
    "pj-unix-linux_table" to Modifier.fleetPage("pj-unix-linux_table"),
    "pj-unix-cloudy_table" to Modifier.fleetPage("pj-unix-cloudy_table"),
    "pj-unix-cloudme_table" to Modifier.fleetPage("pj-unix-cloudme_table"),
    "cat-cg_all_table" to Modifier.fleetPage("cat-cg_all_table"),
    "pj-cg-omniverse_table" to Modifier.fleetPage("pj-cg-omniverse_table"),
    "pj-cg-zirkusverse_table" to Modifier.fleetPage("pj-cg-zirkusverse_table"),
    "cat-capital_all_table" to Modifier.fleetPage("cat-capital_all_table"),
    "pj-capital-cb_table" to Modifier.fleetPage("pj-capital-cb_table"),
    "pj-capital-pm_table" to Modifier.fleetPage("pj-capital-pm_table"),
    "pj-capital-finterm_table" to Modifier.fleetPage("pj-capital-finterm_table"),
    "cat-hardtech_all_table" to Modifier.fleetPage("cat-hardtech_all_table"),
    "pj-hardtech-biomed_table" to Modifier.fleetPage("pj-hardtech-biomed_table"),
    "pj-hardtech-cad_table" to Modifier.fleetPage("pj-hardtech-cad_table"),
    "pj-hardtech-deepxtech_table" to Modifier.fleetPage("pj-hardtech-deepxtech_table"),
    "cat-wiki_all_table" to Modifier.fleetPage("cat-wiki_all_table"),
    "pj-wiki-modernsc_table" to Modifier.fleetPage("pj-wiki-modernsc_table"),
    "pj-wiki-arcanum_table" to Modifier.fleetPage("pj-wiki-arcanum_table"),
    "pj-wiki-projects_table" to Modifier.fleetPage("pj-wiki-projects_table"),
    "cat-projects_all_table" to Modifier.fleetPage("cat-projects_all_table"),
    "pj-projects-endeavours_table" to Modifier.fleetPage("pj-projects-endeavours_table"),
    "pj-projects-duckpeng_table" to Modifier.fleetPage("pj-projects-duckpeng_table"),
    "cat-42_all_table" to Modifier.fleetPage("cat-42_all_table"),
    "pj-lecole42-algo_table" to Modifier.fleetPage("pj-lecole42-algo_table"),
    "pj-lecole42-graphic_table" to Modifier.fleetPage("pj-lecole42-graphic_table"),
    "pj-lecole42-system_table" to Modifier.fleetPage("pj-lecole42-system_table"),
    "pj-lecole42-mylibs_table" to Modifier.fleetPage("pj-lecole42-mylibs_table"),
    "pj-lecole42-curriculum_table" to Modifier.fleetPage("pj-lecole42-curriculum_table"),
    "pj-lecole42-agentic_table" to Modifier.fleetPage("pj-lecole42-agentic_table"),
    "pj-lecole42-datascience_table" to Modifier.fleetPage("pj-lecole42-datascience_table"),
    "pj-lecole42-machinelearning_table" to Modifier.fleetPage("pj-lecole42-machinelearning_table"),
    "pj-lecole42-cyberwarfare_table" to Modifier.fleetPage("pj-lecole42-cyberwarfare_table"),
    "pj-lecole42-dev_table" to Modifier.fleetPage("pj-lecole42-dev_table"),
    "vm-all_table" to Modifier.fleetPage("vm-all_table"),
    "vm-oci-apps_table" to Modifier.fleetPage("vm-oci-apps_table"),
    "vm-oci-analytics_table" to Modifier.fleetPage("vm-oci-analytics_table"),
    "vm-oci-mail_table" to Modifier.fleetPage("vm-oci-mail_table"),
    "vm-gcp-proxy_table" to Modifier.fleetPage("vm-gcp-proxy_table"),
    "vm-surface-8-pro_table" to Modifier.fleetPage("vm-surface-8-pro_table"),
    "vm-samsung-a37_table" to Modifier.fleetPage("vm-samsung-a37_table"),
    "vm-samsung-s21plus_table" to Modifier.fleetPage("vm-samsung-s21plus_table"),
    "vm-unknown_table" to Modifier.fleetPage("vm-unknown_table"),
    "topo_net_all" to Modifier.fleetPage("topo_net_all"),
    "topo_rt_all" to Modifier.fleetPage("topo_rt_all"),
    "topo_infra_all" to Modifier.fleetPage("topo_infra_all"),
    "topo_infra_service" to Modifier.fleetPage("topo_infra_service"),
    "topo_infra_infrastructure" to Modifier.fleetPage("topo_infra_infrastructure"),
    "topo_infra_orchestration" to Modifier.fleetPage("topo_infra_orchestration"),
    "topo_infra_flow" to Modifier.fleetPage("topo_infra_flow"),
    "topo_proj_all" to Modifier.fleetPage("topo_proj_all"),
    "topo_host_all" to Modifier.fleetPage("topo_host_all"),
    "topo_svc_all" to Modifier.fleetPage("topo_svc_all"),
    "topo_svc_mail_in" to Modifier.fleetPage("topo_svc_mail_in"),
    "topo_svc_mail_out" to Modifier.fleetPage("topo_svc_mail_out"),
    "topo_svc_mail_map" to Modifier.fleetPage("topo_svc_mail_map"),
    "topo_psvc_all" to Modifier.fleetPage("topo_psvc_all"),
    "stores_deployments" to Modifier.fleetPage("stores_deployments"),
    "stores_wasm" to Modifier.fleetPage("stores_wasm"),
    "stores_js" to Modifier.fleetPage("stores_js"),
    "stores_deploy_actions" to Modifier.fleetPage("stores_deploy_actions"),
    "stores_bin_apk" to Modifier.fleetPage("stores_bin_apk"),
    "stores_bin_deb" to Modifier.fleetPage("stores_bin_deb"),
    "obs_logs" to Modifier.fleetPage("obs_logs"),
    "plugins" to Modifier.fleetPage("plugins"),
    "general" to Modifier.fleetPage("general"),
    "perms" to Modifier.fleetPage("perms"),
    "about" to Modifier.fleetPage("about"),
    "build" to Modifier.fleetPage("build"),
    "source" to Modifier.fleetPage("source"),
) +
        // #2495 AGI > Self Healing: the three former agent apps and the design
        (listOf("agi_healing_system", "self_healing", "agi_healing_watchdog", "agi_healing_watchtower") + MorpheusTab.entries.map { it.page }).associateWith { Modifier.fleetPage(it) } +
        // #2490 AGI > Models, Context, Memory and Agents
        (AGI_PAGES + BOARDS.keys + ALERT_PAGES.keys).associateWith { Modifier.fleetPage(it) } +
        // #2490 Obsv > Health and its Infra and Network views
        HEALTH_PAGES.associateWith { Modifier.fleetPage(it) } +
        // the API pages: their ids are declared in data/api_providers.json
        Declarations.apiProviders.groups.associate { it.page to Modifier.fleetPage(it.page) }
}

/**
 * #2358 #2490 web.entry: the app in the browser. The first row, the bottom island and the drawer are the APK's own [C3Chrome]; under it the section's
 * declared rows ([C3SectionPages]) and, per page, the APK's own shared screens. [start] is a deep link ("" or null = ui.default_section).
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    if (!FleetPlatform.isInstalled) FleetPlatform.install(platform)
    var place by remember(start) {
        DeployContainers.request(start)   // #2481 an old Cont-Declared / Cont-Deployed link opens its subpage
        val asked = C3Nav.resolvePath(Declarations.nav, Declarations.aliases, start) ?: C3Nav.start(Declarations.nav, Declarations.aliases)
        mutableStateOf(NavHierarchy.place(Declarations.hierarchy, asked ?: C3Nav.Target(Declarations.defaultTab)))
    }
    // the page the rows resolved to, for the drawer and the title path; the serial re-keys the rows on every navigation
    var shown by remember(place) { mutableStateOf(place.page) }
    var serial by remember { mutableStateOf(0) }
    val go: (C3Nav.Target) -> Unit = { to -> place = NavHierarchy.place(Declarations.hierarchy, to); serial++ }
    val open: (String) -> Unit = { target ->
        DeployContainers.request(target)
        C3Nav.resolvePath(Declarations.nav, Declarations.aliases, target)?.let(go)
    }
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        CloudKitTheme(palette()) {
            Box(Modifier.fillMaxSize().themeBackground(dark = true)) {
                C3Chrome(
                    selectedTab = place.section,
                    selectedPage = shown,
                    onOpen = go,
                    onAccount = rememberAccountLauncher(),
                    onConfigs = { go(C3Nav.Target(TopBarSettings.CONFIGS)) },
                    aiPanel = { platformAiPanel() },
                ) {
                    key(place, serial) {
                        C3SectionPages(place.section, place.page, onShown = { shown = it }) { page ->
                            Box(Modifier.fillMaxSize().then(PAGE_MARKS[page] ?: Modifier)) {
                                if (page in PAGE_MARKS) Body(page, platform, open) else ApkOnly(page, platform)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The declared rows of a section, as the APK's paged tabs draw them (the shared [C3PagedRows], [C3NestedRows] and [C3ParentRows]): [page] draws the
 * deepest selected page. A section without pages (Home) is its own page.
 */
@Composable
private fun C3SectionPages(sectionId: String, want: String?, onShown: (String) -> Unit, page: @Composable (String) -> Unit) {
    val section = Declarations.nav.section(sectionId)
    if (section == null || section.pages.isEmpty()) {
        page(sectionId)
        return
    }
    val parents = remember(sectionId) { C3ParentRows(sectionId) }
    val state = remember(sectionId) {
        C3PageState({ section.pages }) { id -> id?.let(parents::follow) }.also { state ->
            state.select(want ?: section.pages.first().id)
            if (state.selected == null) state.select(section.pages.first().id)
            if (want != null) parents.restore(want, hasSelection = state.has(want)) { state.select(it) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        parents.Strip { state.select(it) }
        val hosts = parents.hosts
        if (hosts.isNotBlank()) {
            // Infra > Diagrams draws the hosted section whole, with its own rows
            Box(Modifier.weight(1f)) { C3SectionPages(hosts, parents.hostedPage.ifBlank { null }, onShown, page) }
        } else {
            val rows = parents.section()
            val grouped = rows.asRows()
            C3PagedRows(declared = section.pages, state = state, grouped = grouped) { id, leaf, leafPage, deep, modifier ->
                Box(modifier) {
                    if (leaf != null && leafPage != null && leafPage.pages.isNotEmpty()) C3Nested(leafPage.pages, leaf, deep, onShown, page)
                    else {
                        val shown = leaf ?: id
                        LaunchedEffect(shown) { onShown(shown) }
                        key(shown) { page(shown) }
                    }
                }
            }
        }
    }
}

/** #2047 a nested page's own strip, to any depth. */
@Composable
private fun C3Nested(kids: List<NavPage>, pageId: String, deep: String?, onShown: (String) -> Unit, page: @Composable (String) -> Unit) {
    C3NestedRows(kids, pageId, deep, onShown) { cur, modifier ->
        Box(modifier) {
            if (cur.pages.isNotEmpty()) C3Nested(cur.pages, cur.id, deep?.takeIf { NestedPages.holds(cur.pages, it) }, onShown, page)
            else key(cur.id) { page(cur.id) }
        }
    }
}

/** The AGI pages [WebAgi] draws, and the pages that are a [WebStores] board (page id to board). */
private val AGI_PAGES = listOf("agi_ml_router", "agi_claude", "agi_gemini", "agi_lite", "agi_tiny", "agi_app_router", "agi_plugins", "agi_ctx_agents", "agi_skills", "agi_rules", "agi_mcps", "agi_hooks")
private val BOARDS = mapOf("agi_memory" to "memory") +
    listOf("agents_active", "agents_idle", "agents_history").flatMap { listOf("agi_$it" to it, "stores_$it" to it) } +
    // the ids and boards of StoresFragment
    listOf("tickets_summary", "tickets_hold", "tickets_backlog", "tickets_history", "roadmap_items", "roadmap_project", "roadmap_repo", "roadmap_category", "roadmap_family", "roadmap_scope", "roadmap_priority", "roadmap_timeline", "commits", "queues", "builds", "releases", "images", "bin").associateBy { "stores_$it" } +
    ("stores_workflows" to "actions")

/** Whether the browser draws [page] (a page it does not draw says so); the parity suite holds the APK's pages against it. */
internal fun webDraws(page: String): Boolean = page in PAGE_MARKS

/** The app's palette from values/colors.xml, mapped as the APK's c3KitPalette maps it. */
@Composable
private fun palette(): KitPalette = KitPalette(
    surface = fleetColor("c3_surface"),
    surfaceSelected = fleetColor("c3_surface_raised"),
    textPrimary = fleetColor("c3_text"),
    textSecondary = fleetColor("c3_text_secondary"),
    accent = fleetColor("c3_accent_on_card"),
    hairline = fleetColor("c3_outline"),
    tileInk = fleetColor("c3_background"),
)

private fun sectionOf(page: String): String = Declarations.nav.sections.firstOrNull { s -> s.id == page || s.allPages().any { it.id == page } }?.id.orEmpty()

/** A page reached by a link that the web does not draw yet, with the deep link that opens it on the phone. */
@Composable
private fun ApkOnly(page: String, platform: AppPlatform) {
    val link = "c3://${sectionOf(page)}/$page"
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        KitEmptyState(null, "$page: on the APK only for now")
        TextButton(onClick = { platform.actions.openUrl(link) }) { Text("Open $link") }
    }
}

/**
 * The browser's [FleetLive]: c3-infra-api over the declared legs of build.json::ui.c3_ops, mesh first, then the public route with the session
 * cookie. Every leg says why it failed. No app-data volume to report.
 */
private class RouteFleetLive(private val platform: AppPlatform) : FleetLive {
    private val route = FleetRoute(C3Data.document(C3Doc.C3_OPS_MESH_URLS).split(','), C3Data.document(C3Doc.C3_OPS_BASE_URL))
    override suspend fun get(path: String): FleetLive.Result = when (val r = route.get(platform.http, path)) {
        is FleetRoute.Result.Body -> FleetLive.Result.Body(r.text, if (r.leg.startsWith("https://")) "public" else "mesh")
        is FleetRoute.Result.Failed -> FleetLive.Result.Failed(r.why)
    }

    override fun thisPhoneStorage(): String? = null
}

/** The Containers Table pages by their declared kind (Projects) or id (`<scope>_table`, the Containers section); null = not a table page. */
private fun tableScope(section: String, page: String): Pair<String?, Set<String>?>? {
    val decl = Declarations.containerProjects
    if (section == "containers") {
        if (!page.endsWith("_table")) return null
        val base = page.removeSuffix("_table")
        val category = Declarations.appsCategoryLabels[base.removeSuffix("_all")]
        return (if (decl.project(base) != null) base else category?.let { ContainerProjects.CAT + it }) to null
    }
    if (section != "projects") return null
    val a = ProjectsNav.attrs(page) ?: return null
    return when (ProjectsNav.str(a, "kind")) {
        "repos" -> null to ContainersSource.current().entries.filter { it.role == "repo" }.map { it.name }.toSet()
        "project_table" -> ProjectsNav.str(a, "project") to null
        "svc_table" -> null to (ProjectsNav.str(a, "nav_view").takeIf { it.isNotBlank() }
            ?.let { NavViews.names(Declarations.opsMaps, it, Services.publicServices().map { s -> s.name to s.auth }, Declarations.routes.map { r -> r.container }) }
            ?: ProjectsNav.strs(a, "names").toSet())
        else -> null
    }
}

/** The declared page: the screen the app draws where it is in commonMain. */
@Composable
private fun Body(page: String, platform: AppPlatform, onOpen: (String) -> Unit) {
    if (page == "home") {
        HomePage { onOpen("c3/$it") }
        return
    }
    val section = remember(page) { sectionOf(page) }
    val live = remember(platform) { RouteFleetLive(platform) }
    Box(Modifier.fillMaxSize().padding(12.dp)) {
        val table = remember(page) { tableScope(section, page) }
        val link = ProjectsNav.attrs(page)?.takeIf { section == "projects" && ProjectsNav.str(it, "kind") == "link" }
        when {
            link != null -> LinkPageScreen(ProjectsNav.str(link, "link")) { onOpen("c3/" + it.substringAfterLast('/')) }
            section == "infra" -> InfraPage(page, live)
            table != null -> TablePage(table.first, table.second, platform, onOpen)
            else -> SinglePage(page, platform, live, onOpen)
        }
    }
}

/** The shared table and the shared container sheet; the lights are not probed in a browser, and the page says so. */
@Composable
private fun TablePage(project: String?, only: Set<String>?, platform: AppPlatform, onOpen: (String) -> Unit) {
    var sheet by remember { mutableStateOf<ContainerSheet.Target?>(null) }
    val store = remember(platform) {
        object : RoutesStateStore {
            override fun load() = RoutesTableModel.decode(platform.kv("c3_routes").getString("table"))
            override fun save(state: RoutesTableModel.State) = platform.kv("c3_routes").putString("table", RoutesTableModel.encode(state))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Status lights need the device: a browser cannot resolve DNS or read another server's reply", color = LocalKitPalette.current.textSecondary, fontSize = KitDensity.caption)
        RoutesTablePage(project, only, remember(platform) { RouteFleetLive(platform) }, store, prober = null,
            onOpenUrl = { platform.actions.openUrl(it) },
            onContainer = { sheet = ContainerSheet.Target(it, it, "") }, onMachines = { onOpen("c3/" + InfraSections.MACHINES) })
    }
    sheet?.let { ContainerSheet.Sheet(it, onOpenUrl = { url -> platform.actions.openUrl(url) }, onDismiss = { sheet = null }) }
}

@Composable
private fun SinglePage(pageId: String, platform: AppPlatform, live: FleetLive, onOpen: (String) -> Unit) {
    val go: (String) -> Unit = { onOpen("c3/$it") }
    when (pageId) {
        "topo_net_all", "topo_rt_all", "topo_infra_all", "topo_proj_all", "topo_host_all", "topo_svc_all", "topo_psvc_all" -> TopologyOverviewScreen(pageId, go)
        "topo_infra_service" -> TopologyViewPage(TopologyModel.SERVICE, live, ::releaseRuns, go)
        "topo_infra_infrastructure" -> TopologyViewPage(TopologyModel.INFRASTRUCTURE, live, ::releaseRuns, go)
        "topo_infra_orchestration" -> TopologyViewPage(TopologyModel.ORCHESTRATION, live, ::releaseRuns, go)
        "topo_infra_flow" -> OpsMapPage("flow", live)
        "topo_svc_mail_map" -> OpsMapPage("mail", live)
        "plugins" -> OpsMapPage("hier_plugins", live)
        "obs_logs" -> OpsLogsPage(live)
        "analytics" -> AnalyticsPage("", bearer = "", sessionAuth = true)
        "net_health_containers" -> WebHealth(HealthBoard.CONTAINERS, "", platform, live, go)
        in HEALTH_PAGES -> healthPage(pageId)!!.let { (p, v) -> WebHealth(p, v, platform, live, go) }
        in ALERT_PAGES -> AlertsWebPage(ALERT_PAGES.getValue(pageId), platform, live)
        "stores_deployments", "stores_deploy_actions", "stores_wasm", "stores_js", "stores_bin_apk", "stores_bin_deb" -> Deploys(pageId, platform, live)
        "general", "perms", "about" -> platformConfigsPage(pageId) { go("build") }
        "build" -> WebBuild(platform)
        "source" -> WebSource(platform)
        "prj-table" -> InfraPage(InfraSections.PROJECTS, live)   // #2250 the table moved from Infra to Projects > Docs > Table
        "mail_tables" -> MailStackPage("tables", live)
        "mail_topology_inbound", "topo_svc_mail_in" -> MailStackPage("inbound", live)
        "mail_topology_outbound", "topo_svc_mail_out" -> MailStackPage("outbound", live)
        "agi_healing_system", "self_healing" -> SelfHealing(live, go)
        "agi_healing_watchdog" -> Watchdog(platform)
        "agi_healing_watchtower" -> WatchtowerScreen(declared("agi_healing_watchtower", "analytics").toString())
        "agi_morpheus_workflows", "agi_morpheus_health", "agi_morpheus_fleet", "agi_morpheus_boards" -> Morpheus(MorpheusTab.entries.first { it.page == pageId }, platform)
        in AGI_PAGES -> WebAgi(pageId, platform, live, go)
        in BOARDS -> WebStores(BOARDS.getValue(pageId), platform, live)
        else -> NetDeclPage(if (pageId == "rt_tls") "tls" else pageId, live) { decl ->
            val pub = remember { RoutingReport.publicRows() }
            val priv = remember { RoutingReport.privateRows() }
            NetTlsScreen(decl, pub, priv, emptyMap(), emptyMap(), running = false, onRun = {}, notOnWeb = "a browser cannot read a server's TLS certificate; the days left are probed by the Android app")
        }
    }
}

/** The block [key] declared on the Self Healing page [page] (build.json ui.sections[agi]). */
private fun declared(page: String, key: String): JsonObject = ProjectsNav.attrs(page)?.get(key) as? JsonObject ?: JsonObject(emptyMap())

/** #2270 the control-plane design over the live health answers of c3-infra-api; a source that could not be read keeps its reason. */
@Composable
private fun SelfHealing(live: FleetLive, onOpen: (String) -> Unit) {
    val doc = remember { declared("self_healing", "doc") }
    var reads by remember { mutableStateOf<Map<String, HealthBoard.Read>>(emptyMap()) }
    LaunchedEffect(live) {
        for (key in listOf(HealthHeadroom.hosts(24), HealthHeadroom.EVENTS, HealthBoard.SVC_UPTIME)) {
            reads = reads + (key to when (val r = live.get(key)) {
                is FleetLive.Result.Body -> HealthBoard.Read(r.text, C3Clock.nowMs())
                is FleetLive.Result.Failed -> HealthBoard.Read(null, 0L, r.why)
            })
        }
    }
    SelfHealingScreen(doc, reads, onOpen)
}

/** #2495 the Watchdog dashboard in a frame: the page libs:watchdog packs into the APK. */
@Composable
private fun Watchdog(platform: AppPlatform) {
    val page = remember { platform.docs.document(DASHBOARD_ASSET).orEmpty() }
    WatchdogScreen { _, _ ->
        object : WebHost {
            override val html: String get() = page
            override fun create(context: Any): Any = context
        }
    }
}

/** #2495 one Morpheus page in a browser: the frame shows what the state loads; the probe registry and the SuperApp are the phone's. */
@Composable
private fun Morpheus(tab: MorpheusTab, platform: AppPlatform) {
    val surfaces = remember {
        val d = declared("agi_healing_morpheus", "surfaces")
        fun s(k: String) = (d[k] as? JsonPrimitive)?.content.orEmpty()
        Surfaces(s("dagu_url"), s("paca_url"), s("paca_direct"), platform.docs.document("AUTH_HOST").orEmpty(), s("superapp_package"))
    }
    MorpheusScreen(tab, surfaces, probeRegistry = { null }, openFleet = { null }) { state, _, _ ->
        object : WebHost {
            override val url: String? get() = state.load.url
            override val html: String? get() = state.load.html
            override fun create(context: Any): Any = context
        }
    }
}

/** #2459 #2481 The Deploys pages over reads kept for this visit. The gated container actions are the app's. */
@Composable
private fun Deploys(page: String, platform: AppPlatform, live: FleetLive) {
    var reads by remember { mutableStateOf<Map<String, StoresBoard.Read>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    val host = deploysPlatform(platform, live)
    val refresh: suspend (List<String>, Boolean) -> Unit = { keys, force ->
        busy = true
        for (key in keys.filter { force || reads[it]?.body == null }) {
            val (body, error) = webRead(key, live, force)
            reads = reads + (key to StoresBoard.keep(reads[key], body, error, C3Clock.nowMs()))
        }
        busy = false
    }
    DeployTheme(host) {
        when (page) {
            "stores_deploy_actions" -> DeployActionsHost(reads, busy, true, host, refresh)
            "stores_wasm" -> DeployWebappsHost(DeployWebapps.Shelf.WASM, true, host)
            "stores_js" -> DeployWebappsHost(DeployWebapps.Shelf.JS, true, host)
            "stores_bin_apk" -> DeployBinsHost(DeployBins.Kind.APK, reads, busy, true, host, refresh)
            "stores_bin_deb" -> DeployBinsHost(DeployBins.Kind.DEB, reads, busy, true, host, refresh)
            else -> DeployContainersHost(reads, busy, visible = true, host, refresh = refresh)
        }
    }
}

/** One source of a Deploys page read in the browser; (null, why) when it could not be. */
internal suspend fun webRead(key: String, live: FleetLive, force: Boolean): Pair<String?, String?> = when {
    key == StoresBoard.PHONES -> DeploysPage.phones(live)
    key.startsWith("ghall:") -> StoresNet.allReleasesText(key.removePrefix("ghall:"), force).let { (b, why) -> b to why.ifBlank { null } }
    key.startsWith("gh:") -> StoresNet.githubText(key.removePrefix("gh:"), force).let { (b, why) -> b to why.ifBlank { null } }
    key.startsWith("ghcr:") -> StoresBoard.encodeTags(StoresNet.ghcrTags(key.removePrefix("ghcr:"))) to null
    key.startsWith("src:") -> C3Http.get(key.removePrefix("src:")).let { r -> if (r.code in 200..299) r.body to null else null to StoresNet.whyFailed(r) }
    else -> when (val r = live.get(key.removePrefix("api:"))) {
        is FleetLive.Result.Body -> r.text to null
        is FleetLive.Result.Failed -> null to r.why
    }
}

/** What the Deploys pages need of the browser: a probe the page's own origin rules may refuse, and says so. */
@Composable
private fun deploysPlatform(platform: AppPlatform, live: FleetLive): DeploysPlatform {
    val io = platformRoutesTableIo()
    return DeploysPlatform(
        live,
        loadView = { platform.kv("c3_deploys").getString(it.id) },
        saveView = { p, v -> platform.kv("c3_deploys").putString(p.id, v) },
        export = { io.saveCsv(it.fileName, it.text) },
        loadPref = { platform.kv("c3_deploys").getString(it) },
        savePref = { k, v -> platform.kv("c3_deploys").putString(k, v) },
        openUrl = { platform.actions.openUrl(it) },
        published = { C3Http.get(ContainersSource.PUBLISHED_URL).takeIf { it.code in 200..299 }?.body },
        probe = { u ->
            runCatching { DeployWebapps.Probe(platform.http.send(FleetRequest("https://$u", method = "HEAD")).code) }
                .getOrElse { DeployWebapps.Probe(null, it.message ?: "the browser cannot read this origin") }
        },
    )
}

/** The release workflow's recent runs from GitHub, unauthenticated; a failure is a note, never an empty list that reads as "no runs". */
private suspend fun releaseRuns(src: TopologyModel.ReleaseSource?): Pair<List<TopologyModel.Run>, String?> {
    if (src == null) return emptyList<TopologyModel.Run>() to "ui.topology.release is not declared"
    val reply = C3Http.get("https://api.github.com/repos/${src.owner}/${src.repo}/actions/runs?per_page=30", accept = "application/vnd.github+json")
    val items = if (reply.code == 200) GitHubFeed.parseRuns(reply.body) else emptyList()
    val status = when (reply.code) {
        200 -> GitHubFeed.Status.OK
        403, 429 -> GitHubFeed.Status.RATE_LIMITED
        else -> GitHubFeed.Status.UNREACHABLE
    }
    return releaseRunsOf(GitHubFeed.Feed(items, status), src)
}

/** An Infra page: the very screen the Android app draws (InfraSectionScreen), over the declared fleet slice and the live reads of c3-infra-api. */
@Composable
private fun InfraPage(pageId: String, source: FleetLive) {
    val live = remember { FleetLiveState() }
    val slice = remember { Declarations.fleet }
    LaunchedEffect(pageId) {
        try { live.refresh(slice, source) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { live.notes = live.notes + ("dns" to (e.message ?: "unreachable")) }
    }
    InfraSectionScreen(pageId, slice, live)
}
