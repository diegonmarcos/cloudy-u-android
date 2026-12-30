package com.diegonmarcos.cloudbrowser.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.UrlUriDecl
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.themebg.themeBackground

/** The sections whose sub-pages are top tabs under the first row (ui.sections[<id>].pages). */
private val TABBED = setOf("cloudy", "domains")

/**
 * The browser's frame as the web page draws it, from the same shared nav libs as MainActivity: the fleet background, the insets, the page and the island under it.
 * While the keyboard is up the island would sit between it and the page, taking the room the address suggestions need, so it is not drawn.
 */
@Composable
fun BrowserFrame(onCollapse: (BottomNavCollapse) -> Unit, island: @Composable () -> Unit, content: @Composable () -> Unit) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // #1157 one scroll connection for the whole chrome: the first row, the tabs and the bar read it.
    NavChromeScroll { collapse ->
        SideEffect { onCollapse(collapse) }
        Column(
            Modifier.fillMaxSize().themeBackground(true)
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .imePadding(),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            if (!imeVisible) island()
        }
    }
}

/**
 * The first row over the page (Url | Home AI Settings), then the section's top tabs, then [content]; [drawer] registers the
 * hamburger's page actions.
 */
@Composable
fun BrowserShell(
    decl: NavDecl,
    selectedId: String?,
    title: String,
    configsPage: String?,
    sitesPage: String?,
    onOpenSection: (String) -> Unit,
    onSitesPage: (String) -> Unit,
    onConfigsPage: (String) -> Unit,
    onTitleClick: (() -> Unit)?,
    urlUri: UrlUriDecl,
    defaultSection: String,
    onUrlUriAction: (String) -> Unit,
    drawer: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val section = selectedId?.let { decl.section(it) }
    NavBarTopFirstRowScaffold(
        title = title,
        hierarchy = when (selectedId) {
            "configs" -> section?.let { titleHierarchy(it, configsPage) }.orEmpty()
            "cloudy", "domains" -> section?.let { titleHierarchy(it, sitesPage) }.orEmpty()
            else -> emptyList()
        },
        // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
        sections = decl.sections,
        onNavigate = { e -> if (e.depth == 0) onOpenSection(e.sectionId) else if (selectedId in TABBED) onSitesPage(e.id) else onConfigsPage(e.id) },
        onAccount = rememberAccountLauncher(),
        // #1401 the app bar's ⋮ opens the app's Configs, like every fleet app; Page-Tools is the tab row's icon.
        onConfigs = { onOpenSection("configs") },
        onAi = { onOpenSection("search") },
        dark = true,
        onTitleClick = onTitleClick,
        // #1842 the Url-Uri dropdown (the far-left control, every app has it): Pages = the bottom-nav pages (+ the app's slot, ui.url_uri.pages);
        // Tools = back, up, home, background, force close, restart (+ the app's slot, ui.url_uri.tools, run by the host).
        bottomPages = decl.bottomSections(),
        defaultSection = defaultSection,
        urlUri = urlUri,
        onUrlUriAction = onUrlUriAction,
    ) {
        drawer()
        Column(Modifier.fillMaxSize()) {
            // #900 Configs is a section of top tabs (one per config category), sideways-scrolling when they do not fit.
            if (selectedId == "configs") {
                // #1630 {own tabs} | Agents, Perms, Logcat, X-Ray App, About
                val tabs = remember { FleetConfigsExtensions.withTail(decl.section("configs")?.pages.orEmpty()) }
                NavBarTopSecondRow(tabs, configsPage, onSelect = { pg -> onConfigsPage(pg.id) }, dark = true, underTopChrome = false)
            }
            // #1493 Cloudy and Domains: their sub-pages as top tabs.
            if (selectedId in TABBED) {
                val tabs = remember(selectedId) { decl.section(selectedId.orEmpty())?.pages.orEmpty() }
                NavBarTopSecondRow(tabs, sitesPage, onSelect = { pg -> onSitesPage(pg.id) }, dark = true, underTopChrome = false)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}
