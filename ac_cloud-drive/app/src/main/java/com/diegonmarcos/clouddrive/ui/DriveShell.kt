package com.diegonmarcos.clouddrive.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.appTopBarLabels
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost

/**
 * #579 the shell (cloud-drive-redesign.md §2): the tab content above the fleet's
 * bottom-nav island. The tabs are build.json::ui.bottom_nav (sections, #868) — id, label, icon — in declared
 * order; the selected one is saved across process death; the island collapses to icons
 * on scroll and reads its own bottom inset while the content consumes it once (the
 * libs:bottomnav BottomNavBar pattern, with this app's entries). Re-tapping the
 * selected tab is handed to the screen as [onReselect].
 *
 * The dispatch on a tab id is the ONE place Kotlin names the ids; test-drive-shell.sh
 * diffs it against the declaration in both directions.
 *
 * #603 [select] is a DECLARED tab id a screen asked for (an Apps tile's route): the
 * shell selects it once and calls [onSelected] so the request is not re-applied on
 * every recomposition. An id that is not declared is ignored, never a blank shell.
 */
@Composable
fun DriveShell(select: String? = null, onSelected: () -> Unit = {}, content: @Composable (tabId: String, reselectTick: Int) -> Unit) {
    val entries = Declarations.nav.islandEntries()
    val profile = stringResource(R.string.top_bar_profile)
    val topRow: DriveTopRow = { title, hierarchy, onNavigate, onConfigs, onAi, page ->
        val labels = appTopBarLabels().let { it.copy(account = profile) }
        NavBarTopFirstRowScaffold(
            title = title,
            hierarchy = hierarchy,
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = Declarations.nav.sections,
            onNavigate = onNavigate,
            onAccount = rememberAccountLauncher(),
            onConfigs = onConfigs,
            onAi = onAi,
            labels = labels,
            content = page,
        )
    }
    DriveShellFrame(
        nav = Declarations.nav,
        island = { selectedId, onSelect, modifier, page ->
            NavBarBottomHost(entries = entries, selectedId = selectedId, onSelect = onSelect, modifier = modifier, content = page)
        },
        defaultTab = Declarations.defaultTab,
        topRow = topRow.takeIf { Declarations.topBar != null },
        appName = stringResource(R.string.app_name),
        drawerIcon = { rememberVectorPainter(IconCatalog.vectorOrDefault(it)) },
        select = select,
        onSelected = onSelected,
        resolve = { Declarations.resolveRoute(it, "").first },
        unknown = { EmptyState(IconCatalog.vectorOrDefault(Declarations.iconDefault), stringResource(R.string.chrome_unknown_tab), "") },
        content = content,
    )
}
