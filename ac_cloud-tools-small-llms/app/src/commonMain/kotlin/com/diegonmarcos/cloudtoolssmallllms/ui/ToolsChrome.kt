package com.diegonmarcos.cloudtoolssmallllms.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground

/**
 * The shared chrome around one page, on the phone and in the browser: the first row (Profile opens Cloud Account, the gear opens Settings,
 * the AI button the chat), the bottom nav, and the section's child pages in their declared mode (NavSectionLayout). [body] draws the page
 * for (section, page); [pages] is what the host adds to a section's declared pages.
 */
@Composable
fun ToolsChrome(
    nav: NavDecl,
    section: String,
    page: String?,
    appName: String,
    onOpen: (String, String?) -> Unit,
    onConfigs: () -> Unit,
    onAi: () -> Unit,
    pages: (NavSection) -> NavSection = { it },
    body: @Composable (String, String?) -> Unit,
) {
    val sec = nav.section(section)?.let(pages)
    val pageId = page?.takeIf { p -> sec?.pages?.any { it.id == p } == true } ?: sec?.pages?.firstOrNull()?.id
    val entries = nav.islandEntries()

    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: appName,
            hierarchy = sec?.let { titleHierarchy(it, pageId) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> onOpen(e.sectionId, if (e.depth == 0) null else e.id) },
            onAccount = rememberAccountLauncher(),
            onConfigs = onConfigs,
            onAi = onAi,
            dark = true,
        ) {
            NavBarBottomHost(
                entries = entries,
                selectedId = section,
                onSelect = { onOpen(it.id, null) },
                modifier = Modifier.testTag(Tags.SHELL),
            ) {
                val pageBody: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) { body(section, pageId) } }
                // The section's child pages in the mode it declares or the user chose in Settings (one row, two rows, side menu).
                if (sec != null && sec.pages.isNotEmpty()) {
                    NavSectionLayout(sec, pageId, onSelect = { onOpen(section, it.id) }, modifier = Modifier.fillMaxSize().testTag(Tags.SECOND_ROW), content = pageBody)
                } else pageBody()
            }
        }
    }
}
