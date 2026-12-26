package com.diegonmarcos.capitalfinterm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.diegonmarcos.capitalfinterm.ui.fin.FinDim
import com.diegonmarcos.capitalfinterm.ui.fin.FinTheme
import com.diegonmarcos.capitalfinterm.ui.fin.FinUi
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetTheme
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetPage

/**
 * #2354 the root the web page draws (build.json::web.entry), partial mode (#2351): one page per id of build.json::web.screens_on_web, the same
 * composable the APK's shell draws at that page. The APK's Activity still hosts AppShell; it moves here when every page is in commonMain.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        FleetTheme {
            val ctx = LocalContext.current
            FinUi.load(ctx)
            FinTheme(cvd = FinUi.cvd, reduceMotion = false) {
                Box(Modifier.fillMaxSize().background(fleetColor("app_background"))) {
                    val entry = Modifier.fillMaxSize().padding(horizontal = FinDim.screenPad, vertical = FinDim.gap)
                    // every page listed in build.json::web.screens_on_web; the PartialApp never asks for another one
                    when (start) {
                        "cb-countries" -> Box(entry.fleetPage("cb-countries")) { CbPage("countries") }
                        "cb-groups" -> Box(entry.fleetPage("cb-groups")) { CbPage("groups") }
                        "cb-predictions" -> Box(entry.fleetPage("cb-predictions")) { CbPage("predictions") }
                        else -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).fleetPage("holdings"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) { HoldingsPanel() }
                    }
                }
            }
        }
    }
}
