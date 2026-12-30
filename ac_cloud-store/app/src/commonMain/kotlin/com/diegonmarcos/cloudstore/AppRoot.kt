package com.diegonmarcos.cloudstore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetTheme
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.appstore.StoreDocuments
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground

/**
 * #2490 the Store's shell over its declared navigation (build.json::ui), the one the APK declares: the shared first row, the bottom island and
 * each section's side menu. The pages are libs:appstore's shared ones, fed by the fleet's documents ([storeDocuments]).
 * The web build's entry calls this; [start] is a section or page id (the page's #hash).
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        FleetTheme { StoreShellPage(platform, start) }
    }
}

/** The fleet's documents on this platform: the APK reads what its build baked, the browser what is published. */
internal expect fun storeDocuments(platform: AppPlatform): StoreDocuments

/** The section an address opens: a section with no pages of its own, else the one holding the page [id] names, else the section [id] names. */
internal fun sectionOf(nav: NavDecl, id: String?): NavSection? =
    nav.section(id)?.takeIf { it.pages.isEmpty() }
        ?: nav.sections.firstOrNull { s -> s.allPages().any { it.id == id } }
        ?: nav.section(id)

@Composable
private fun StoreShellPage(platform: AppPlatform, start: String?) {
    val nav = remember { NavDecl.parse(platform.docs.require("ui.sections"), platform.docs.require("ui.bottom_nav"), platform.docs.require("ui.default_section")) }
    val documents = remember { storeDocuments(platform) }
    val first = remember { sectionOf(nav, start) ?: nav.default() ?: nav.sections.first() }
    var sectionId by remember { mutableStateOf(first.id) }
    var pageId by remember { mutableStateOf(start?.takeIf { s -> first.allPages().any { it.id == s } }) }
    val section = nav.section(sectionId) ?: first
    val page = section.allPages().firstOrNull { it.id == pageId } ?: section.pages.firstOrNull()
    var configs by remember { mutableStateOf(false) }
    if (configs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = false }, onAppConfigs = {})

    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = page?.label ?: section.label,
            hierarchy = titleHierarchy(section, page?.id),
            sections = nav.sections,
            onNavigate = { e ->
                val to = if (e.depth > 0) sectionOf(nav, e.id) else nav.section(e.id)
                if (to != null) { sectionId = to.id; pageId = e.id.takeIf { e.depth > 0 } }
            },
            onAccount = rememberAccountLauncher(),
            onConfigs = { configs = true },
            dark = true,
        ) {
            NavBarBottomHost(
                entries = nav.islandEntries(),
                selectedId = sectionId,
                onSelect = { sectionId = it.id; pageId = null },
            ) {
                val content = @Composable { StorePageContent(section.id, page?.id, documents, platform) }
                if (section.pages.isEmpty()) content()
                else NavSectionLayout(section, page?.id, onSelect = { pageId = it.id }, modifier = Modifier.fillMaxSize()) { content() }
            }
        }
    }
}
