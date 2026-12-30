package com.diegonmarcos.watchdog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsMenu
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2045 the test tag of the dashboard's chrome (the Configs menu), the part that hides on a downward scroll. */
internal const val DASHBOARD_CONFIGS_TAG = "watchdog:configs"

/** The dashboard page: the shipped asset on both targets. */
internal const val DASHBOARD_ASSET = "watchdog-app.html"

/** The page fills the screen under the first row; the Configs menu sits over its top-right corner and hides with the chrome (#2045). */
@Composable
internal fun DashboardScreen() {
    val p = LocalKitPalette.current
    // #2484 the fleet's first row (Url | Home AI Settings): Home is the icon grid of the pages, Settings draws its parents inline
    var configs by remember { mutableStateOf(false) }
    NavBarTopFirstRowScaffold(
        title = "Dashboard",
        hierarchy = listOf(HierarchyEntry("dashboard", "Dashboard", 0, "dashboard", selected = true)),
        sections = listOf(NavSection("dashboard", "Dashboard", "apps")),
        onNavigate = {},
        onAccount = rememberAccountLauncher(),
        onConfigs = { configs = true },
        modifier = Modifier.background(p.surface).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
    ) {
    NavChromeScroll { collapse ->
        val ctx = fleetContext()
        val surface = LocalKitPalette.current.surface
        val host = remember(collapse) { platformDashboardHost(ctx, collapse, surface.toArgb()) }
        Box(Modifier.fillMaxSize().fleetPage("dashboard")) {
            HostedWebView(host, Modifier.fillMaxSize().background(surface))
            // #1352 Configs ▸ General / ▸ About (libs:ui-nav-bars), over the dashboard's top-right corner
            ChromeBarVisibility(Modifier.align(Alignment.TopEnd).testTag(DASHBOARD_CONFIGS_TAG), hidden = !collapse.firstRowVisible) {
                FleetConfigsMenu(tint = LocalKitPalette.current.accent)
            }
        }
    }
    }
    // Settings > Apps Configs: this app has no page of its own, so it is the shared Configs, drawn inline under Settings
    if (configs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = false }, onAppConfigs = { configs = false })
}
