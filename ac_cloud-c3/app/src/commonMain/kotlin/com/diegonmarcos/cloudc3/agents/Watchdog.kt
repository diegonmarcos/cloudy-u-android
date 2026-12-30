package com.diegonmarcos.cloudc3.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The dashboard page: the asset libs:watchdog ships. */
const val DASHBOARD_ASSET = "watchdog-app.html"

/**
 * Watchdog: the real dashboard (drawn by c3-watchdog-tui in the terminal env and shipped as [DASHBOARD_ASSET]) filled from the envelopes the env
 * pushes in. Nothing here measures anything or reaches any host. #2045 the page's scroll is bridged to the chrome, so it hides as everywhere.
 */
@Composable
fun WatchdogScreen(host: (BottomNavCollapse, Int) -> WebHost) {
    val surface = LocalKitPalette.current.surface
    NavChromeScroll { collapse ->
        val web = remember(collapse) { host(collapse, surface.toArgb()) }
        Box(Modifier.fillMaxSize().background(surface).fleetPage("agi_healing_watchdog")) {
            HostedWebView(web, Modifier.fillMaxSize())
        }
    }
}
