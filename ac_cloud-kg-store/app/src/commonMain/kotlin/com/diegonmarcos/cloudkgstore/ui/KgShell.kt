package com.diegonmarcos.cloudkgstore.ui

import com.diegonmarcos.cloudkgstore.str
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.cloudkgstore.LocalKgHost
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudkgstore.Decl
import com.diegonmarcos.cloudkgstore.KgConfig
import com.diegonmarcos.cloudkgstore.KgHost
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground

/**
 * The shell: the shared first row (Profile at the top right opens Cloud Account; the hamburger opens the assistant's sessions
 * drawer; the AI icon opens the assistant), the second row (two rows in Cloud), the bottom nav API, Scrapped, Home, Me, Cloud, the shared page
 * gradient and the shared scroll collapse, all from libs (#1154, #1157). Which sections and pages exist is build.json::ui, read
 * through [Decl.nav]; what each page shows is the kg dataset (Cloud Store), read through [KgServices].
 */
@Composable
fun KgShell(host: KgHost, start: String? = null) = CompositionLocalProvider(LocalKgHost provides host) {
    KgTheme { KgScreen(host, start) }
}

@Composable
private fun KgScreen(host: KgHost, start: String?) {
    val nav = host.nav
    // the browser's #<page> (or a section id) opens that page; the phone starts at the declared default
    val from = nav.sections.firstOrNull { s -> s.id == start || s.pages.any { it.id == start } }
    var section by rememberSaveable { mutableStateOf(from?.id ?: nav.default()?.id ?: Decl.SECTION_HOME) }
    var page by rememberSaveable { mutableStateOf(start?.takeIf { from != null && it != from.id }) }
    // #1630 Settings (the app's Configs) ends with the fleet-default tail: {own tabs} | Agents, Perms, Logcat, X-Ray App, About.
    val sec = nav.section(section)?.let { s ->
        if (s.id == Decl.SECTION_SETTINGS) s.copy(pages = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(s.pages)) else s
    }
    val pageId = page?.takeIf { p -> sec?.pages?.any { it.id == p } == true } ?: sec?.pages?.firstOrNull()?.id
    // #1547 the page declaration is served by Cloud Store: retry (off the main thread) until it arrives, then rebuild what depends on it.
    var ready by remember { mutableStateOf(host.kg !== KgConfig.EMPTY) }
    LaunchedEffect(Unit) { while (!ready) { delay(3_000); ready = host.refresh() } }
    val entries = nav.islandEntries()
    fun open(sectionId: String, pageId: String?) { section = sectionId; page = pageId }

    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: str("app_name"),
            hierarchy = sec?.let { titleHierarchy(it, pageId) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> open(e.sectionId, if (e.depth == 0) null else e.id) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { open(Decl.SECTION_SETTINGS, null) },
            onAi = { open(Decl.SECTION_ASK, null) },
            dark = true,
        ) {
            NavBarBottomHost(
                entries = entries,
                selectedId = section,
                onSelect = { open(it.id, null) },
                modifier = Modifier.testTag(KgTags.SHELL),
            ) {
                // The hamburger's left drawer: new chat, then the assistant's sessions (open, rename, delete).
                TopBarDrawerWithActions { close -> host.AssistantSessions(ready, onPicked = { open(Decl.SECTION_ASK, null); close() }) }
                val pageBody: @Composable () -> Unit = {
                    Box(Modifier.fillMaxSize()) {
                        val kg = pageId?.let { host.kg.page(it) }
                        when {
                            // keyed on ready: the page reads the kg dataset, so it is drawn again the moment it is served (#1547)
                            sec?.id == Decl.SECTION_SCRAPPED -> androidx.compose.runtime.key(ready) { ScrappedPage(host) }
                            sec?.id == Decl.SECTION_HOME -> HomePage(
                                nav.sections,
                                nav.bottomNav.mapNotNull { id -> nav.section(id)?.let { id to it.label } },
                                onTile = { s, p -> open(s, p.takeIf { it != s }) },
                            ) { open(it, null) }
                            sec?.id == Decl.SECTION_ME -> host.MePage()
                            sec?.id == Decl.SECTION_ASK -> host.Assistant(ready, Modifier.imePadding().testTag(KgTags.CHAT))
                            kg != null -> when (kg.kind) {
                                KgConfig.KIND_PHONE_APPS -> PhoneAppsPage(host)
                                KgConfig.KIND_NEWS, KgConfig.KIND_VERTICALS -> WebPage(kg, host)
                                else -> CloudPage(kg, host)
                            }
                            else -> when (pageId) {
                                "perms", "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications" -> com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(pageId.orEmpty())   // #2031 Cache & Data
                                Decl.PAGE_MODELS -> TextPage("models_title", str("models_body")) { host.ModelPickers(ready) }
                                Decl.PAGE_BACKEND -> TextPage("backend_title", str("backend_body") + "\n\n" + str("backend_gateway", host.gatewayUrl))
                                Decl.PAGE_ABOUT -> TextPage("about_title", str("about_body", host.versionName, host.gitSha))
                            }
                        }
                    }
                }
                // The section's child pages in the mode it declares or the user chose in Configs (one row, two rows, side menu).
                if (sec != null && sec.pages.isNotEmpty()) {
                    NavSectionLayout(sec, pageId, onSelect = { page = it.id }, modifier = Modifier.fillMaxSize().testTag(KgTags.SECOND_ROW), content = pageBody)
                } else pageBody()
            }
        }
    }
}

/** A plain settings page: a title, a paragraph, and the page's own controls under them. */
@Composable
private fun TextPage(title: String, body: String, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(str(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp).testTag(KgTags.PAGE_TEXT))
        extra()
    }
}
