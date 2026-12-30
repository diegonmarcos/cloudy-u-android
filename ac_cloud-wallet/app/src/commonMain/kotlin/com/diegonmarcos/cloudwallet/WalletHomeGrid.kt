package com.diegonmarcos.cloudwallet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetHomeTags
import com.diegonmarcos.superapp.fleetconfigs.homeSections
import com.diegonmarcos.superapp.homegrid.HomeGridBody
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold

/** #2489 the Home tab, on the phone and the web page: every page of the wallet as the fleet's icon grid (#2484). */
@Composable
fun WalletHomeGrid(sections: List<NavSection>, accent: Color, ink: Color, onOpen: (section: String, page: String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        HomeGridBody(homeSections(sections), FleetHomeTags, accent, ink) { onOpen(it.section, it.page) }
    }
}

/** #2499 the wallet's first row (Url | Home AI Settings), on the phone and the web page: Home opens the grid above, which left the bar. */
@Composable
fun WalletFrame(nav: NavDecl, current: String, open: (section: String) -> Unit, content: @Composable () -> Unit) {
    NavBarTopFirstRowScaffold(
        title = "Cloud Wallet",
        hierarchy = listOfNotNull(nav.section(current)?.let { HierarchyEntry(it.id, it.label, 0, it.id, selected = true) }),
        onNavigate = { open(it.sectionId) },
        onAccount = rememberAccountLauncher(),
        onConfigs = { open("config") },
        sections = nav.sections,
        bottomPages = nav.bottomSections(),
        defaultSection = nav.defaultSection,
        dark = true,
        content = content,
    )
}
