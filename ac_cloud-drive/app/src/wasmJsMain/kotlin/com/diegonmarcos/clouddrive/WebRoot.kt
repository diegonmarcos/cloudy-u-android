package com.diegonmarcos.clouddrive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clouddrive.sync.ProjectsPage
import com.diegonmarcos.clouddrive.ui.DriveColors
import com.diegonmarcos.clouddrive.ui.DriveShellFrame
import com.diegonmarcos.clouddrive.ui.DriveThemeFrame
import com.diegonmarcos.clouddrive.ui.DriveTopRow
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.bottomnav.appTopBarLabels
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.uiicons.UiIcons

/** What a page whose code is not in commonMain yet says (the page only: the APK has every page). */
private const val PENDING = "this page is in the Android app only for now"

/**
 * #2490 the web page's root (called by the entry point web-host/fleet-web.gradle writes): the APK's theme and shell
 * (DriveShellFrame) over the same build.json::ui. [start] is the address: a section id, or the id of one of its pages.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        DriveThemeFrame(
            DriveColors(
                background = fleetColor("drive_background"),
                surface = fleetColor("drive_surface"),
                raised = fleetColor("drive_surface_raised"),
                accent = fleetColor("drive_accent"),
                accentOnCard = fleetColor("drive_accent_on_card"),
                onAccent = fleetColor("drive_on_accent"),
                text = fleetColor("drive_text"),
                textSecondary = fleetColor("drive_text_secondary"),
                outline = fleetColor("drive_outline"),
                off = fleetColor("status_light_off"),
            ),
        ) { Surface(Modifier.fillMaxSize()) { Shell(start) } }
    }
}

/** The app's own shell; a page that is not in commonMain yet says so. */
@Composable
private fun Shell(start: String?) {
    val nav = Declarations.nav
    val entries = nav.islandEntries()
    // a section id wins over a page id of the same name
    val section = start?.let { id -> nav.section(id) ?: nav.sections.firstOrNull { s -> s.pages.any { it.id == id } } }
    val startPage = section?.takeIf { it.id != start }?.let { start }
    var select by remember { mutableStateOf(section?.id) }
    val topRow: DriveTopRow = { title, hierarchy, onNavigate, onConfigs, onAi, page ->
        val labels = appTopBarLabels().let { it.copy(account = fleetString("top_bar_profile")) }
        NavBarTopFirstRowScaffold(
            title = title,
            hierarchy = hierarchy,
            sections = nav.sections,
            onNavigate = onNavigate,
            onAccount = rememberAccountLauncher(),
            onConfigs = onConfigs,
            onAi = onAi,
            labels = labels,
            content = page,
        )
    }
    DriveShellFrame(
        nav = nav,
        island = { selectedId, onSelect, modifier, page ->
            NavBarBottomHost(entries = entries, selectedId = selectedId, onSelect = onSelect, modifier = modifier, content = page)
        },
        defaultTab = Declarations.defaultTab,
        topRow = topRow.takeIf { Declarations.topBar != null },
        appName = fleetString("app_name"),
        drawerIcon = { UiIcons.painter(it) },
        select = select,
        onSelected = { select = null },
        resolve = { it },
        unknown = { Text(fleetString("chrome_unknown_tab")) },
    ) { tabId, _ -> TabPage(tabId, startPage?.takeIf { tabId == section?.id }) }
}

/** One tab: its declared sub-pages as tabs, over the page's content. */
@Composable
private fun TabPage(tabId: String, addressed: String?) {
    val section = Declarations.nav.section(tabId)
    val pages = section?.pages.orEmpty()
    // null: the section itself is open (its first tab is marked), as opposed to one of its pages
    var picked by remember(tabId) { mutableStateOf(addressed) }
    if (tabId == "projects") {
        ProjectsPage(fleetString("projects_sample_header"))
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (pages.size > 1) PageTabs(pages, picked ?: pages.first().id, onSelect = { picked = it.id })
        // the section itself shows its first page (the marked tab) under the section's own name, so its address and the page's differ
        val open = pages.firstOrNull { it.id == picked } ?: pages.firstOrNull()
        val name = listOfNotNull(section?.label, pages.firstOrNull { it.id == picked }?.label).joinToString(" · ")
        val shared = webPage(tabId, open?.id.orEmpty(), name)
        Box(Modifier.weight(1f).fillMaxWidth().padding(if (shared == null) 12.dp else 0.dp)) {
            if (shared != null) shared() else Text("$name: $PENDING", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
