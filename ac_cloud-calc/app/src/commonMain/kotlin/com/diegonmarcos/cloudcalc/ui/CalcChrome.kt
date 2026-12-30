@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.BottomNavEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher

/**
 * The shell (#868, INVERTED from #770): the fleet's bottom-nav island carries the sections
 * (Calc, Sheet, Home, Measure, Tools - build.json::ui.bottom_nav), the section's PAGES (what #770 called
 * tabs, ui.sections[].pages) are the second row, and a page shows its modes (ui.modes
 * whose `tab` is its id) as the sub-strip under it when it has more than one. Above all of it is the
 * fleet's shared first row (#1154, #1157: the breadcrumb title dropdown, AI, Profile, Configs; no hamburger) in
 * NavBarTopFirstRowScaffold, which owns the ONE scroll collapse of the three bars. What the Sheet page used to put in the
 * drawer (its sheets and workbooks, [CalcDrawer]) is listed at the end of the title dropdown.
 */
/** The island the shell sits in: the fleet's NavBarBottomHost, handed in by each target (commonMain may not import libs:ui-nav-bars' bottom bar). */
typealias CalcIsland = @Composable (entries: List<BottomNavEntry>, selectedId: String, onSelect: (BottomNavEntry) -> Unit, modifier: Modifier, content: @Composable () -> Unit) -> Unit

@Composable
fun CalcChrome(
    state: CalcNav,
    appName: String,
    island: CalcIsland,
    modeScreen: @Composable (Declarations.Mode) -> Unit,
    /** Drawn inside the island's scope: the platform's title-dropdown extras and Back handling. */
    extras: @Composable () -> Unit = {},
    /** Above a page's mode strip (the APK's Convert search box). */
    pageHeader: @Composable (List<Declarations.Mode>) -> Unit = {},
) {
    val nav = Declarations.nav
    val sec = nav.section(state.section)
    val entries = nav.islandEntries()
    val noModes = fleetString("no_modes")
    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: appName,
            hierarchy = sec?.let { titleHierarchy(it, state.tab) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> state.showSection(e.sectionId); if (e.depth > 0) state.tab = e.id },
            onAccount = rememberAccountLauncher(),
            onConfigs = { state.openConfigs() },
            onAi = { state.showSection(Declarations.sectionOf(Declarations.ASK_TAB)); state.tab = Declarations.ASK_TAB },
            dark = true,
        ) {
            island(entries, state.section, { state.showSection(it.id) }, Modifier.testTag(CalcTags.SHELL)) {
                extras()
                Column(Modifier.fillMaxSize()) {
                    TopRow(state)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        key(state.tab) { TabContent(state, state.tab, noModes, pageHeader, modeScreen) }
                    }
                }
            }
        }
    }
}

/**
 * The second row: the selected section's pages as the shared pill strip (a section with ONE page draws none). The first
 * row above it, with Configs behind its Configs button, is the fleet's NavBarTopFirstRow (see [CalcShell]).
 */
@Composable
private fun TopRow(state: CalcNav) {
    val sec = Declarations.nav.section(state.section) ?: return
    // #1409 a section declaring nav_mode horizontal_two_rows (Calc: Decimals | Others) draws one labelled row per group.
    if (sec.pages.size > 1) {
        NavBarTopSecondRows(
            section = sec,
            selectedId = state.tab,
            onSelect = { state.tab = it.id },
            modifier = Modifier.fillMaxWidth().testTag(CalcTags.PAGES),
            underTopChrome = false,
        )
    }
}

@Composable
private fun TabContent(
    state: CalcNav,
    tabId: String,
    noModes: String,
    pageHeader: @Composable (List<Declarations.Mode>) -> Unit,
    modeScreen: @Composable (Declarations.Mode) -> Unit,
) {
    val modes = ConfigsTail.order(tabId, Declarations.modesOf(tabId))
    if (modes.isEmpty()) {
        Text(noModes.replace("%1\$s", tabId), Modifier.padding(CalcMetrics.gutter))
        return
    }
    val selected = state.modeByTab[tabId]?.takeIf { id -> modes.any { it.id == id } } ?: modes.first().id
    Column(Modifier.fillMaxSize().testTag(CalcTags.tab(tabId))) {
        pageHeader(modes)
        if (modes.size > 1) {
            // The page's modes are a dense icon row: icon over a short label, no minimum height.
            // #2271 Configs is two rows: the app's own modes, then the fleet's default ones.
            val cut = modes.indexOfFirst { it.id == ConfigsTail.separatorBefore(tabId, modes) }
            val rows = if (cut > 0) listOf(modes.subList(0, cut), modes.subList(cut, modes.size)) else listOf(modes)
            Column(Modifier.testTag(CalcTags.STRIP)) {
                rows.forEach { row -> ModeIcons(row, selected, Declarations.tabs.firstOrNull { it.id == tabId }?.icon.orEmpty()) { state.modeByTab[tabId] = it } }
            }
        }
        val mode = modes.first { it.id == selected }
        key(mode.id) { modeScreen(mode) }
    }
}

/** One mode per cell: [Declarations.Mode.icon] (else the page's [pageIcon]) over its short label; scrolls when it must. */
@Composable
private fun ModeIcons(modes: List<Declarations.Mode>, selectedId: String, pageIcon: String, onSelect: (String) -> Unit) {
    val listState = rememberLazyListState()
    // A mode picked elsewhere (a search hit) is scrolled into the row.
    LaunchedEffect(selectedId) { modes.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 }?.let { listState.scrollToItem(it) } }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = CalcMetrics.small),
        horizontalArrangement = Arrangement.spacedBy(CalcMetrics.hairline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(modes, key = { it.id }) { m ->
            val on = m.id == selectedId
            val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                Modifier.clip(RoundedCornerShape(CalcMetrics.small))
                    .background(if (on) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                    .clickable { onSelect(m.id) }
                    .padding(horizontal = CalcMetrics.gap, vertical = CalcMetrics.small)
                    .testTag(PageTabsTags.tab(m.id)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(IconCatalog.vector(m.icon.ifBlank { pageIcon }), contentDescription = m.label, tint = tint, modifier = Modifier.size(CalcMetrics.modeIcon))
                Text(m.short.ifBlank { m.label }, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
            }
        }
    }
}

/**
 * #1852 / #2031 The Configs strip is {the app's own modes} | General, Agents, Cache & Data, Perms, Logcat, X-Ray App, About. build.json declares the modes
 * (the own pages first, then the shared pages); this puts the tail kinds last, in the fleet order, with the "|" before the first.
 * Every other tab is returned as declared.
 */
object ConfigsTail {
    /** The tail's mode kinds, in the order they are drawn after the "|". */
    val KINDS: List<String> = listOf("fleet_general", "fleet_notifications", "fleet_agents", "fleet_cache", "fleet_perms", "fleet_logcat", "fleet_xray", "fleet_remote", "fleet_about")

    fun order(tabId: String, modes: List<Declarations.Mode>): List<Declarations.Mode> {
        if (tabId != "configs") return modes
        val own = modes.filter { it.kind !in KINDS }
        return own + KINDS.mapNotNull { k -> modes.firstOrNull { it.kind == k } }
    }

    /** The id of the first tail mode (the "|" is drawn before it), or null when the tab is not Configs. */
    fun separatorBefore(tabId: String, ordered: List<Declarations.Mode>): String? =
        if (tabId == "configs") ordered.firstOrNull { it.kind in KINDS }?.id else null
}
