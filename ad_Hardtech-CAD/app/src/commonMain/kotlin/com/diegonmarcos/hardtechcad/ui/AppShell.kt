package com.diegonmarcos.hardtechcad.ui

import com.diegonmarcos.superapp.fleetconfigs.appHomeSection
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeGrid
import com.diegonmarcos.hardtechcad.str
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.hardtechcad.Decl
import com.diegonmarcos.hardtechcad.Pages
import com.diegonmarcos.hardtechcad.platformOpenedOverlay
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.themebg.themeBackground

/** #2490 the address of one model's page. */
internal const val MODEL_ADDRESS = "model:"

/** The test tags the shell is driven by. */
object Tags {
    const val SHELL = "app_shell"
    const val PAGE = "app_page"
    const val PAGES = "app_pages"
    const val TICKER = "holdings_ticker"
    const val QUANTITY = "holdings_quantity"
    const val COST = "holdings_cost"
    fun entry(title: String): String = "entry:$title"
}

/**
 * The shell: the shared first row (Profile at the top right opens Cloud Account, the gear opens the About section), the shared
 * bottom nav, the shared page gradient and the shared scroll collapse, all from libs (#1154, #1157). Which sections exist is
 * build.json::ui, read through [Decl.nav]; what a section's page shows is ui.stacks, drawn by [SectionPage].
 */
@Composable
fun AppShell(start: String? = null) {
    val nav = Decl.nav
    // #2490 the web page address: "#<section or sub-page>" or "#model:<id>"; the phone starts on the default section
    val startSection = start?.let { a -> nav.sections.firstOrNull { it.id == a || it.page(a)?.id == a } }
    var section by rememberSaveable { mutableStateOf(startSection?.id ?: start?.takeIf { it.startsWith(MODEL_ADDRESS) }?.let { "models" } ?: nav.default()?.id ?: Decl.SECTION_ABOUT) }
    // #1777 the sub-page of the section (ui.sections[].pages, the shared second row); null = the section's first page
    var pageId by rememberSaveable { mutableStateOf(start?.takeIf { startSection != null && it != startSection.id }) }
    val sec = nav.section(section)
    val page = sec?.page(pageId)
    // #2511 the Models tabs carry how many models each lists, counted from the bundled models.json
    val catalog = rememberModelCatalog()
    val rowsSection = sec?.let { s -> if (catalog == null) s else Pages.counted(s, Decl.stacks, catalog.models.map { it.category }) }
    // #1697 the gear opens the fleet Configs strip: {own pages} | Agents, Perms, Logcat, X-Ray App, About (FleetConfigsScreen draws the tail
    // through FleetConfigsExtensions.stripOrder). The app's former Configs target stays one tap away: General > App.
    var fleetConfigsOpen by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.remember {
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab("holdings", "Holdings", "layers") { _ -> androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { HoldingsPanel() } })
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab("app_page", "App", "info") { _ -> SectionPage(Decl.SECTION_ABOUT) })
    }
    if (fleetConfigsOpen) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen(com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage.General, dark = true, onDismiss = { fleetConfigsOpen = false }, onAppConfigs = { section = Decl.SECTION_ABOUT })
    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: str("app_name"),
            hierarchy = sec?.let { titleHierarchy(it, page?.id) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> section = e.sectionId; pageId = if (e.depth > 0) e.id else null },
            onAccount = rememberAccountLauncher(),
            onConfigs = { fleetConfigsOpen = true },
            dark = true,
        ) {
            NavBarBottomHost(
                entries = nav.islandEntries(),
                selectedId = section,
                onSelect = { section = it.id; pageId = null },
                modifier = Modifier.testTag(Tags.SHELL),
            ) {
                // #1695 a STEP / STP opened from another app is drawn over the section until it is closed (the phone only)
                if (!platformOpenedOverlay()) Column(Modifier.fillMaxSize()) {
                    // #1777 a section with sub-pages draws them as the shared second row (#2511 one row per group of pages, as Cloud Me draws them)
                    if (rowsSection != null && rowsSection.pages.size > 1) NavBarTopSecondRows(
                        section = rowsSection, selectedId = page?.id,
                        onSelect = { pageId = it.id },
                        modifier = Modifier.fillMaxWidth().testTag(Tags.PAGES), underTopChrome = false,
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SectionPage(page?.id ?: section, onNav = { s, p -> section = s; pageId = p.ifBlank { null } }, start = start) {
                            // #2499 Home: the generated grid of every declared page above its own cards
                            if (sec != null && sec.id == appHomeSection(nav.sections)?.id) {
                                FleetHomeGrid(nav.sections, dark = true) { t -> section = t.section; pageId = t.page.takeIf { it != t.section } }
                            }
                        }
                    }
                }
            }
        }
    }
}
