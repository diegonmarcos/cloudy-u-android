package com.diegonmarcos.cloudc3.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudc3.web.generated.Res
import com.diegonmarcos.superapp.bottomnav.BottomNavHost
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.WasmFleetLive
import com.diegonmarcos.cloudc3.pages.FleetLiveState
import com.diegonmarcos.cloudc3.pages.HomePage
import com.diegonmarcos.cloudc3.pages.MailStackPage
import com.diegonmarcos.cloudc3.pages.NetDeclPage
import com.diegonmarcos.cloudc3.pages.NetTlsScreen
import com.diegonmarcos.cloudc3.pages.RoutingReport
import com.diegonmarcos.cloudc3.pages.InfraSectionScreen
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.fleet.web.FleetWebTheme
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.browser.document
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The palette is the web page's own declaration; the kit holds no colour literal.
private val NavPalette = KitPalette(
    surface = Color(0xFF14181D), surfaceSelected = Color(0xFF1E252D),
    textPrimary = Color(0xFFE8EAED), textSecondary = Color(0xFF9AA0A6),
    accent = Color(0xFF7CC4FF), hairline = Color(0xFF2A3038), tileInk = Color(0xFF0B0D10),
)

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(document.body!!) {
        FleetWebTheme(NavPalette) {
            NavScreen()
        }
    }
}

/** build.json::ui as the page's build copied it (c3-nav.json), turned into the one NavDecl the Android shell reads. */
private fun parseNav(text: String): NavDecl {
    val ui = Json.parseToJsonElement(text).jsonObject
    return NavDecl.parse(
        sections = ui["sections"].toString(),
        bottomNav = ui["bottom_nav"].toString(),
        defaultSection = ui["default_section"]?.jsonPrimitive?.contentOrNull ?: "",
    )
}

@Composable
private fun NavScreen() {
    var nav by remember { mutableStateOf<NavDecl?>(null) }
    LaunchedEffect(Unit) {
        com.diegonmarcos.cloudc3.cloud.WasmC3Data.preload()
        nav = parseNav(Res.readBytes("files/c3-nav.json").decodeToString())
    }
    val decl = nav
    if (decl == null) {
        Box(Modifier.fillMaxSize().padding(12.dp)) { KitEmptyState(null, "Loading Cloud C3…") }
    } else {
        NavShell(decl)
    }
}

/** The island of the fleet (libs:bottomnav, the one the Android app draws) over the section's page. */
@Composable
private fun NavShell(decl: NavDecl) {
    var selected by remember { mutableStateOf(decl.default()?.id) }
    var path by remember { mutableStateOf<List<String>>(emptyList()) }   // the page picked on each strip, outermost first
    val entries = decl.islandEntries { rememberVectorPainter(GenericIcons.of(it)) }
    BottomNavHost(entries = entries, selectedId = selected, onSelect = { selected = it.id; path = emptyList() }) {
        val section = decl.section(selected)
        Column(Modifier.fillMaxSize()) {
            var pages: List<NavPage> = section?.pages.orEmpty()
            var page: NavPage? = null
            var depth = 0
            while (pages.isNotEmpty()) {
                val level = depth
                val here = pages.firstOrNull { it.id == path.getOrNull(level) } ?: pages.first()
                if (pages.size > 1) PageTabs(pages, here.id, onSelect = { path = path.take(level) + it.id })
                page = here
                pages = here.pages
                depth++
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                val id = page?.id
                when {
                    section?.id == "home" -> HomePage { target ->
                        decl.sections.firstNotNullOfOrNull { s -> pathTo(s.pages, target)?.let { s.id to it } }?.let { (s, p) -> selected = s; path = p }
                    }
                    section != null && id != null && section.id in RENDERED_SECTIONS -> SectionPage(section.id, id)
                    id != null && id in RENDERED_PAGES -> SinglePage(id)
                    else -> KitEmptyState(null, "${section?.label ?: "This"} lives in the Android app for now")
                }
            }
        }
    }
}

/** The strip picks that open page [id]; null when [pages] do not hold it. */
private fun pathTo(pages: List<NavPage>, id: String): List<String>? = pages.firstNotNullOfOrNull { p ->
    if (p.id == id) listOf(p.id) else pathTo(p.pages, id)?.let { listOf(p.id) + it }
}

/** #2207 the sections whose declared pages the wasm page renders for real (the parity list: test/test-c3-web-parity.sh counts their leaf pages against build.json); a section joins when ALL its pages do. */
private val RENDERED_SECTIONS = setOf("infra")

/** #2358 the pages the wasm page renders outside a rendered section, with the screens the Android app draws (the parity list counts them one by one). */
private val RENDERED_PAGES = setOf(
    "prj-table", "mail_tables", "mail_topology_inbound", "mail_topology_outbound", "topo_svc_mail_in", "topo_svc_mail_out",
    "rt_tls", "dns_public", "dns_private", "sso_protocols", "sso_factors", "sso_tools", "sso_products", "sso_redis",
)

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

@Composable
private fun SectionPage(sectionId: String, pageId: String) {
    when (sectionId) {
        "infra" -> InfraPage(pageId)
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
