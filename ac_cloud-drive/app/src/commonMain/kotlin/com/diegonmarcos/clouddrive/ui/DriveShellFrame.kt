package com.diegonmarcos.clouddrive.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.diegonmarcos.superapp.bottomnav.BottomNavEntry
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.titleHierarchy

/** The bottom island: each host hands in the fleet's NavBarBottomHost over its declared entries. */
typealias DriveIsland = @Composable (selectedId: String, onSelect: (BottomNavEntry) -> Unit, modifier: Modifier, page: @Composable () -> Unit) -> Unit

/** The top row: each host draws the fleet's NavBarTopFirstRowScaffold over what the frame hands it. */
typealias DriveTopRow = @Composable (
    title: String,
    hierarchy: List<HierarchyEntry>,
    onNavigate: (HierarchyEntry) -> Unit,
    onConfigs: () -> Unit,
    onAi: () -> Unit,
    page: @Composable () -> Unit,
) -> Unit

/**
 * #2355 (#2351) the shell both hosts draw: the fleet's first row, the side menu and the island over the
 * open tab. The APK's [DriveShell] and the web page give it the same declaration (build.json::ui);
 * what differs is only what each host passes in: the glyph of a drawer row, the labels and the pages.
 */
@Composable
fun DriveShellFrame(
    nav: NavDecl,
    island: DriveIsland,
    defaultTab: String,
    topRow: DriveTopRow?,
    appName: String,
    drawerIcon: @Composable (String) -> Painter,
    select: String?,
    onSelected: () -> Unit,
    resolve: (String) -> String,
    unknown: @Composable () -> Unit,
    content: @Composable (tabId: String, reselectTick: Int) -> Unit,
) {
    val tabs = nav.bottomSections().map { it.id }
    val routable = { id: String -> nav.section(id) != null }
    var selected by rememberSaveable { mutableStateOf(defaultTab.takeIf { it in tabs } ?: tabs.firstOrNull() ?: "") }
    var reselectTick by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(select) {
        // #1537 a legacy id (the deleted Home) is resolved to its new tab first.
        if (select != null) resolve(select).let { if (routable(it)) selected = it }
        if (select != null) onSelected()
    }

    // The fleet's own host: the page above the island, the scroll collapse and the inset handling.
    // Every page below scrolls inside it; DriveChromeCollapseTest proves at runtime that a swipe collapses and restores the chrome.
    val host: @Composable () -> Unit = {
        island(
            selected,
            { entry -> if (entry.id == selected) reselectTick++ else selected = entry.id },
            Modifier.testTag(DriveTags.SHELL),
        ) {
            // #1149 the hamburger's left side menu: every destination, the two the top bar also opens included.
            TopBarDrawer { close ->
                nav.bottomSections().forEach { sec -> DrawerRow(sec.label, drawerIcon(sec.icon), selected == sec.id, DriveTags.drawerItem(sec.id)) { selected = sec.id; close() } }
                nav.sections.filter { sec -> sec.id !in tabs }.forEach { sec -> DrawerRow(sec.label, drawerIcon(sec.icon), selected == sec.id, DriveTags.drawerItem(sec.id)) { selected = sec.id; close() } }
            }
            Box(Modifier.fillMaxSize().testTag(DriveTags.CONTENT)) {
                AnimatedContent(targetState = selected, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "drive_tab") { id ->
                    Box(Modifier.fillMaxSize().testTag(DriveTags.tab(id))) {
                        if (routable(id)) content(id, reselectTick)
                        else unknown()
                    }
                }
            }
        }
    }
    // The fleet's first row (declared by ui.top_bar; the host's [topRow] draws it): the round Settings button at the top right,
    // a dropdown of Profile (Cloud Account) and Configs (this app's Configs tab). It owns the top inset, which the
    // pages' own toolbar islands then find already consumed.
    if (topRow == null) host() else {
        Box(Modifier.fillMaxSize().windowInsetsPadding(topIslandInsets())) {
            // #1154 the first row is libs:ui-nav-bars's: plain icons, the open page's title as the island, whose dropdown
            // is the open destination's tree (the same one the side menu lists); a pick below it asks the destination's second row.
            val section = nav.section(selected)
            val onConfigs = { if (routable(CONFIGS_TAB)) selected = CONFIGS_TAB }
            val onAi = { if (routable(AI_TAB)) selected = AI_TAB }
            topRow(
                section?.label ?: appName,
                section?.let { titleHierarchy(it, null) }.orEmpty(),
                { e -> if (routable(e.sectionId)) selected = e.sectionId },
                onConfigs,
                onAi,
                host,
            )
        }
    }
}

private const val CONFIGS_TAB = "configs"
private const val AI_TAB = "ai"

/** One row of the side menu: the declared glyph and label; the open destination is bold. */
@Composable
private fun DrawerRow(label: String, icon: Painter, current: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = DriveMetrics.tap).clickable(onClick = onClick).padding(horizontal = DriveMetrics.padWide, vertical = DriveMetrics.gap).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(DriveMetrics.glyphIcon))
        Spacer(Modifier.width(DriveMetrics.padWide))
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal)
    }
}
