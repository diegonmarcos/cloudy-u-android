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
import com.diegonmarcos.cloudc3.pages.C3NestedRows
import com.diegonmarcos.cloudc3.pages.C3PageState
import com.diegonmarcos.cloudc3.pages.C3PagedRows
import com.diegonmarcos.cloudc3.pages.C3ParentRows
import com.diegonmarcos.cloudc3.pages.FleetLiveState
import com.diegonmarcos.cloudc3.pages.HomePage
import com.diegonmarcos.cloudc3.pages.InfraSectionScreen
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.cloudc3.pages.MailStackPage
import com.diegonmarcos.cloudc3.pages.NetDeclPage
import com.diegonmarcos.cloudc3.pages.NetTlsScreen
import com.diegonmarcos.cloudc3.pages.RoutingReport
import com.diegonmarcos.cloudc3.pages.asRows
import com.diegonmarcos.cloudc3.web.generated.Res
import com.diegonmarcos.fleet.web.FleetWebTheme
import com.diegonmarcos.superapp.bottomnav.TopBarSettings
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.browser.document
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
                    C3NestedRows(leafPage.pages, leafPage.id, deep, onShown) { cur, nested -> Box(nested) { key(cur.id) { Body(id, cur.id) } } }
                } else key(leaf ?: top) { Body(id, leaf ?: top) }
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
)

/** The declared page: the screen the app draws where it is in commonMain, otherwise the reason it is not here. */
@Composable
private fun Body(section: String, page: String) {
    Box(Modifier.fillMaxSize().padding(12.dp)) {
        when {
            section in RENDERED_SECTIONS -> InfraPage(page)
            page in RENDERED_PAGES -> SinglePage(page)
            else -> KitEmptyState(null, "Not on web yet: this page ($page) is still drawn by an Android screen; open it in the Cloud C3 app")
        }
    }
}

@Composable
private fun SinglePage(pageId: String) {
    when (pageId) {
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
