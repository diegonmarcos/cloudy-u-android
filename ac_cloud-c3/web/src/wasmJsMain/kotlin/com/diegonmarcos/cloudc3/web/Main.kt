package com.diegonmarcos.cloudc3.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudc3.C3Chrome
import com.diegonmarcos.cloudc3.C3Nav
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.NavHierarchy
import com.diegonmarcos.cloudc3.cloud.WasmFleetLive
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.pages.DeploysHost
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysPage
import com.diegonmarcos.cloudc3.pages.DeploysPlatform
import com.diegonmarcos.cloudc3.pages.FleetLive
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.C3NestedRows
import com.diegonmarcos.cloudc3.pages.C3PageState
import com.diegonmarcos.cloudc3.pages.C3PagedRows
import com.diegonmarcos.cloudc3.pages.C3ParentRows
import com.diegonmarcos.cloudc3.pages.FleetLiveState
import com.diegonmarcos.cloudc3.pages.HomePage
import com.diegonmarcos.cloudc3.pages.InfraSectionScreen
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.cloudc3.pages.LinkPageScreen
import com.diegonmarcos.cloudc3.pages.MailStackPage
import com.diegonmarcos.cloudc3.pages.NetDeclPage
import com.diegonmarcos.cloudc3.pages.NetTlsScreen
import com.diegonmarcos.cloudc3.pages.RoutingReport
import com.diegonmarcos.cloudc3.pages.asRows
import com.diegonmarcos.cloudc3.cloud.C3Http
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.pages.OpsLogsPage
import com.diegonmarcos.cloudc3.pages.OpsMapPage
import com.diegonmarcos.cloudc3.pages.TopologyModel
import com.diegonmarcos.cloudc3.pages.TopologyOverviewScreen
import com.diegonmarcos.cloudc3.pages.TopologyViewPage
import com.diegonmarcos.cloudc3.pages.releaseRunsOf
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.cloudc3.pages.ContainerProjects
import com.diegonmarcos.cloudc3.pages.ContainersSource
import com.diegonmarcos.cloudc3.pages.NavViews
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.RoutesTablePage
import com.diegonmarcos.cloudc3.pages.WebRoutesStateStore
import com.diegonmarcos.cloudc3.web.generated.Res
import com.diegonmarcos.fleet.web.FleetWebTheme
import com.diegonmarcos.superapp.bottomnav.TopBarSettings
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitPalette
import androidx.compose.material3.Text
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The app's palette from values/colors.xml (the page's build copies it into c3-nav.json), mapped as the APK's c3KitPalette maps it. */
private fun palette(navJson: String): KitPalette {
    val colors = Json.parseToJsonElement(navJson).jsonObject.getValue("colors").jsonObject
    fun c(name: String) = colors.getValue("c3_$name").jsonPrimitive.content.toLong(16).toInt()
    return KitPalette.fromArgb(
        surface = c("surface"), surfaceSelected = c("surface_raised"), textPrimary = c("text"), textSecondary = c("text_secondary"),
        accent = c("accent_on_card"), hairline = c("outline"), tileInk = c("background"),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(document.body!!) {
        var theme by remember { mutableStateOf<KitPalette?>(null) }
        LaunchedEffect(Unit) {
            com.diegonmarcos.cloudc3.cloud.WasmC3Data.preload()
            theme = palette(Res.readBytes("files/c3-nav.json").decodeToString())
        }
        theme?.let { FleetWebTheme(it) { Shell() } }
    }
}

/** #2358 the APK's own chrome ([C3Chrome]: top bar, breadcrumbs, title dropdown, bottom island) over the declared places; MainActivity is the APK's twin of this. */
@Composable
private fun Shell() {
    var tab by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf<String?>(null) }
    var serial by remember { mutableIntStateOf(0) }
    fun open(to: C3Nav.Target) {
        val target = NavHierarchy.place(Declarations.hierarchy, to)
        if (target.section == tab && (target.page == null || target.page == shown)) return
        if (Declarations.nav.section(target.section) == null) return
        tab = target.section
        requested = target.page
        shown = target.page
        serial++
    }
    remember { C3Nav.start(Declarations.nav, Declarations.aliases)?.let { open(it) } }
    Column(Modifier.fillMaxSize().themeBackground(dark = true)) {
        C3Chrome(
            selectedTab = tab,
            selectedPage = shown,
            onOpen = { open(it) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { open(C3Nav.Target(TopBarSettings.CONFIGS)) },
            aiPanel = { KitEmptyState(null, "Not on web: the AI chat is libs:ai, which needs the fleet credential Cloud Account holds on the phone") },
        ) {
            val section = tab
            if (section != null) key(section, serial) {
                Section(section, requested, onShown = { shown = it }, onTarget = { target ->
                    C3Nav.resolvePath(Declarations.nav, Declarations.aliases, target)?.let { open(it) }
                })
            }
        }
    }
}

/** One tab: the shared paged rows (and the parent row where the section declares parents) over the section's page. */
@Composable
private fun Section(id: String, page: String?, onShown: (String) -> Unit, onTarget: (String) -> Unit) {
    if (id == "home") {
        HomePage { onTarget("c3/$it") }
        return
    }
    val parents = remember { C3ParentRows(id) }
    val declared = remember { if (id == TopBarSettings.CONFIGS) FleetConfigsExtensions.withTail(Declarations.configsPages) else Declarations.pages(id) }
    val state = remember { C3PageState({ declared }) { parents.follow(it) } }
    remember {
        state.select(page ?: declared.firstOrNull()?.id)
        if (page != null) parents.restore(page, hasSelection = state.selected != null) { state.select(it) }
    }
    LaunchedEffect(state.selected, state.sub) { (state.sub ?: state.selected)?.let(onShown) }
    Column(Modifier.fillMaxSize()) {
        parents.Strip { state.select(it) }
        C3PagedRows(
            declared = declared, state = state, grouped = parents.section().asRows(), ownBody = parents.hosts.isNotBlank(),
            own = { m -> Box(m) { key(parents.hosts) { Section(parents.hosts, parents.hostedPage.ifBlank { null }, onShown, onTarget) } } },
        ) { top, leaf, leafPage, deep, m ->
            Box(m) {
                if (leafPage != null && leafPage.pages.isNotEmpty()) {
                    C3NestedRows(leafPage.pages, leafPage.id, deep, onShown) { cur, nested -> Box(nested) { key(cur.id) { Body(id, cur.id, onTarget) } } }
                } else key(leaf ?: top) { Body(id, leaf ?: top, onTarget) }
            }
        }
    }
}

/** #2207 the sections whose declared pages the wasm page renders for real (the parity list: test/test-c3-web-parity.sh counts their leaf pages against build.json); a section joins when ALL its pages do. */
private val RENDERED_SECTIONS = setOf("infra")

/** #2358 the pages the wasm page renders outside a rendered section, with the screens the Android app draws (the parity list counts them one by one). */
private val RENDERED_PAGES = setOf(
    "prj-table", "mail_tables", "mail_topology_inbound", "mail_topology_outbound", "topo_svc_mail_in", "topo_svc_mail_out",
    "rt_tls", "dns_public", "dns_private", "sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis",
    "topo_net_all", "topo_rt_all", "topo_infra_all", "topo_proj_all", "topo_host_all", "topo_svc_all", "topo_psvc_all",
    "topo_infra_service", "topo_infra_infrastructure", "topo_infra_orchestration", "topo_infra_flow", "topo_svc_mail_map",
    "obs_logs", "plugins", "general", "perms", "about",
    "stores_deployments", "stores_drift",   // #2459 Declared and Deployed
)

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

@JsFun("(url) => { window.open(url, '_blank', 'noopener'); }")
private external fun openUrl(url: String)

/** The shared table; the lights are not probed here, and a container's own sheet is not on web yet: both are said on the page. */
@Composable
private fun TablePage(project: String?, only: Set<String>?, onOpen: (String) -> Unit) {
    var note by remember { mutableStateOf("Not on web: the status lights are probed by the Android app (a browser cannot resolve DNS or read another server's reply)") }
    Column(Modifier.fillMaxSize()) {
        Text(note, color = LocalKitPalette.current.textSecondary, fontSize = KitDensity.caption)
        RoutesTablePage(project, only, WasmFleetLive, WebRoutesStateStore, prober = null, onOpenUrl = ::openUrl,
            onContainer = { note = "Not on web yet: the container sheet of $it is still an Android screen" }, onMachines = { onOpen(InfraSections.MACHINES) })
    }
}

/** The declared page: the screen the app draws where it is in commonMain, otherwise the reason it is not here. */
@Composable
private fun Body(section: String, page: String, onTarget: (String) -> Unit) {
    Box(Modifier.fillMaxSize().padding(12.dp)) {
        val table = tableScope(section, page)
        val link = ProjectsNav.attrs(page)?.takeIf { section == "projects" && ProjectsNav.str(it, "kind") == "link" }
        when {
            link != null -> LinkPageScreen(ProjectsNav.str(link, "link")) { onTarget("c3/" + it.substringAfterLast('/')) }
            section in RENDERED_SECTIONS -> InfraPage(page)
            table != null -> TablePage(table.first, table.second) { onTarget("c3/$it") }
            page in RENDERED_PAGES -> SinglePage(page) { onTarget("c3/$it") }
            else -> KitEmptyState(null, "Not on web yet: this page ($page) is still drawn by an Android screen; open it in the Cloud C3 app")
        }
    }
}

@Composable
private fun SinglePage(pageId: String, onOpen: (String) -> Unit) {
    when (pageId) {
        "topo_net_all", "topo_rt_all", "topo_infra_all", "topo_proj_all", "topo_host_all", "topo_svc_all", "topo_psvc_all" -> TopologyOverviewScreen(pageId, onOpen)
        "topo_infra_service" -> TopologyViewPage(TopologyModel.SERVICE, WasmFleetLive, ::releaseRuns, onOpen)
        "topo_infra_infrastructure" -> TopologyViewPage(TopologyModel.INFRASTRUCTURE, WasmFleetLive, ::releaseRuns, onOpen)
        "topo_infra_orchestration" -> TopologyViewPage(TopologyModel.ORCHESTRATION, WasmFleetLive, ::releaseRuns, onOpen)
        "topo_infra_flow" -> OpsMapPage("flow", WasmFleetLive)
        "topo_svc_mail_map" -> OpsMapPage("mail", WasmFleetLive)
        "plugins" -> OpsMapPage("hier_plugins", WasmFleetLive)
        "obs_logs" -> OpsLogsPage(WasmFleetLive)
        "stores_deployments" -> DeploysWeb(DeploysModel.Page.DECLARED)
        "stores_drift" -> DeploysWeb(DeploysModel.Page.DEPLOYED)
        "general", "perms", "about" -> FleetConfigsPageBody(pageId, onAppConfigs = { onOpen("build") })
        "prj-table" -> InfraPage(InfraSections.PROJECTS)   // #2250 the table moved from Infra to Projects > Docs > Table
        "mail_tables" -> MailStackPage("tables", WasmFleetLive)
        "mail_topology_inbound", "topo_svc_mail_in" -> MailStackPage("inbound", WasmFleetLive)
        "mail_topology_outbound", "topo_svc_mail_out" -> MailStackPage("outbound", WasmFleetLive)
        else -> NetDeclPage(if (pageId == "rt_tls") "tls" else pageId, WasmFleetLive) { decl ->
            val pub = remember { RoutingReport.publicRows() }
            val priv = remember { RoutingReport.privateRows() }
            NetTlsScreen(decl, pub, priv, emptyMap(), emptyMap(), running = false, onRun = {}, notOnWeb = "a browser cannot read a server's TLS certificate; the days left are probed by the Android app")
        }
    }
}

@JsFun("(name, mime, text) => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: mime })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")
private external fun download(name: String, mime: String, text: String)

/** #2459 Declared and Deployed: the shared pages over reads kept for this visit, the view mode in localStorage, exports as downloads. The gated container actions are the app's. */
@Composable
private fun DeploysWeb(page: DeploysModel.Page) {
    var reads by remember { mutableStateOf<Map<String, StoresBoard.Read>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    val platform = remember {
        DeploysPlatform(
            WasmFleetLive,
            loadView = { window.localStorage.getItem("c3_deploys_${it.id}") },
            saveView = { p, v -> window.localStorage.setItem("c3_deploys_${p.id}", v) },
            export = { download(it.fileName, it.mime, it.text) },
            openUrl = { window.open(it, "_blank") },
        )
    }
    DeploysHost(page, reads, busy, visible = true, platform, refresh = { keys, _ ->
        busy = true
        for (key in keys) {
            val (body, error) = if (key == StoresBoard.PHONES) DeploysPage.phones(WasmFleetLive) else when (val r = WasmFleetLive.get(key.removePrefix("api:"))) {
                is FleetLive.Result.Body -> r.text to null
                is FleetLive.Result.Failed -> null to r.why
            }
            reads = reads + (key to StoresBoard.keep(reads[key], body, error, C3Clock.nowMs()))
        }
        busy = false
    })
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
private fun InfraPage(pageId: String) {
    val live = remember { FleetLiveState() }
    val slice = remember { Declarations.fleet }
    LaunchedEffect(pageId) {
        try { live.refresh(slice, WasmFleetLive) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { live.notes = live.notes + ("dns" to (e.message ?: "unreachable")) }
    }
    InfraSectionScreen(pageId, slice, live)
}
