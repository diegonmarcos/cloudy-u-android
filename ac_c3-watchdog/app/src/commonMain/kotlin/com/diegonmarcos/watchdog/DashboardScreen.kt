package com.diegonmarcos.watchdog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsMenu
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2045 the test tag of the dashboard's chrome (the Configs menu), the part that hides on a downward scroll. */
internal const val DASHBOARD_CONFIGS_TAG = "watchdog:configs"

/** The dashboard page: the shipped asset on both targets. */
internal const val DASHBOARD_ASSET = "watchdog-app.html"

/** The page fills the screen; the Configs menu sits over its top-right corner and hides with the chrome (#2045). */
@Composable
internal fun DashboardScreen() {
    NavChromeScroll { collapse ->
        val ctx = LocalContext.current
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
