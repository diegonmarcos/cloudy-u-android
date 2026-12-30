package com.diegonmarcos.ide

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy

const val HUB_TERMINAL = "terminal"
const val HUB_CONFIGS = "configs"

/** The hub's pages; "configs" is the app's own page under Settings > Apps Configs, so Home does not list it. */
val HUB_SECTIONS = listOf(NavSection(HUB_TERMINAL, "Terminal", "terminal"), NavSection(HUB_CONFIGS, "Configs", "configs"))

/** #2484 the fleet's shared first row (Url | Home AI Settings), Home grid and inline Settings around the APK's and the web page's pages. */
@Composable
fun HubShell(section: String, onSection: (String) -> Unit, content: @Composable () -> Unit) {
    val current = HUB_SECTIONS.firstOrNull { it.id == section } ?: HUB_SECTIONS.first()
    NavBarTopFirstRowScaffold(
        title = current.label,
        hierarchy = titleHierarchy(current, null),
        onNavigate = { onSection(it.sectionId) },
        onAccount = rememberAccountLauncher(),
        onConfigs = { onSection(HUB_CONFIGS) },
        sections = HUB_SECTIONS,
        bottomPages = HUB_SECTIONS.filter { it.id != HUB_CONFIGS },
        defaultSection = HUB_TERMINAL,
        dark = true,
        content = content,
    )
}
