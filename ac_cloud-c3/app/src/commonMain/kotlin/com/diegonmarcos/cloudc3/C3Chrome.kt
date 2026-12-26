package com.diegonmarcos.cloudc3

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy

/** Test tags of the shell's chrome. */
object C3Tags {
    const val CONTENT = "c3_content"
    fun drawerSection(id: String) = "c3_drawer_section_$id"
    fun drawerPage(section: String, page: String) = "c3_drawer_page_${section}_$page"
}

/**
 * #2449 where a pick in the title dropdown goes. A section entry names no page (that section, as it opens), except the section ALREADY open:
 * with no page named it stayed on the page shown, so "Projects" in the path could not get back to the list of projects. It names its first page.
 */
internal fun dropdownTarget(tree: List<NavSection>, e: HierarchyEntry, open: String?): C3Nav.Target = C3Nav.Target(
    e.sectionId,
    if (e.depth > 0) e.id else if (e.sectionId == open) tree.firstOrNull { it.id == open }?.pages?.firstOrNull()?.id else null,
)

/**
 * The shell's chrome: the fleet's shared first row ([NavBarTopFirstRowScaffold], libs:ui-nav-bars; ui.top_bar declares that it shows) over
 * the page and the bottom island. The scaffold draws the hamburger, the title, the AI button and the Settings
 * dropdown; this file only FEEDS it: the AI panel and the Account launch come from the host ([aiPanel], [onAccount]),
 * Settings > Configs is [onConfigs], and the drawer is the full tree of the declared nav ([DrawerTree]).
 *
 * #2358 one chrome for the APK and the web page: the host hands in the app's name, the Account launch and the AI panel.
 *
 * A page that wants its own drawer calls TopBarDrawer while it is shown and takes this one's place.
 */
@Composable
fun C3Chrome(
    selectedTab: String?,
    selectedPage: String?,
    onOpen: (C3Nav.Target) -> Unit,
    onAccount: () -> Unit,
    onConfigs: () -> Unit,
    aiPanel: @Composable (close: () -> Unit) -> Unit,
    decl: TopBarDecl? = Declarations.topBar,
    appName: String = "Cloud C3",
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val body: @Composable () -> Unit = {
        TopBarDrawer { close ->
            DrawerTree(selectedTab, selectedPage) { target -> close(); onOpen(target) }
        }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().testTag(C3Tags.CONTENT)) { content() }
            // The fleet's ONE bottom nav (#531/#565), below the content so nothing a page draws can hide under it.
            C3BottomNav.Island(selectedId = selectedTab, onOpen = { onOpen(C3Nav.Target(it)) })
        }
    }
    if (decl == null) {
        Box(modifier.fillMaxSize()) { body() }
    } else {
        // #1154 the first row is libs:ui-nav-bars's: the open section's name is the island, whose dropdown lists the
        // section and its pages (the drawer's tree); a pick opens that place like a drawer row does.
        val tree = NavHierarchy.tree(Declarations.nav, Declarations.hierarchy)
        val section = tree.firstOrNull { it.id == selectedTab } ?: Declarations.nav.section(selectedTab)
        NavBarTopFirstRowScaffold(
            title = section?.label ?: appName,
            hierarchy = section?.let { titleHierarchy(it, selectedPage) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            // #2250 a section a parent draws whole is listed inside it (nav-shape N14), every other one is a peer
            sections = tree,
            onNavigate = { e -> onOpen(dropdownTarget(tree, e, selectedTab)) },
            onAccount = onAccount,
            onConfigs = { onConfigs() },
            aiPanel = aiPanel,
            modifier = modifier,
            content = body,
        )
    }
}

/**
 * The drawer's content: every declared section with its pages beneath it, each tappable. The current section and
 * page are marked selected. Built from [C3Nav.drawerRows], so the tree is the declaration and nothing else.
 */
@Composable
private fun ColumnScope.DrawerTree(tab: String?, page: String?, go: (C3Nav.Target) -> Unit) {
    C3Nav.drawerRows(Declarations.nav, Declarations.hierarchy).forEach { row ->
        val isSection = row.page == null
        val here = if (isSection) row.section == tab else row.section == tab && row.page == page
        Text(
            row.label,
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) { go(C3Nav.Target(row.section, row.page)) }
                .padding(start = (16 + 16 * row.depth).dp, end = 16.dp, top = if (isSection) 10.dp else 6.dp, bottom = if (isSection) 6.dp else 6.dp)
                .testTag(if (isSection) C3Tags.drawerSection(row.section) else C3Tags.drawerPage(row.section, row.page!!))
                .semantics { selected = here },
            color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (isSection || here) FontWeight.SemiBold else FontWeight.Normal,
            style = if (isSection) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
        )
    }
}
