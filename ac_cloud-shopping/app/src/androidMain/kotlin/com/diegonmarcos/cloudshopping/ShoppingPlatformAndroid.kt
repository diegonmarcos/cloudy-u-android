package com.diegonmarcos.cloudshopping

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage

/** #2216 the Android twin: the gear opens the fleet's Configs activity on General (as before); true = handled, nothing to draw in place. */
internal actual fun platformOpenFleetConfigs(ctx: FleetContext): Boolean {
    FleetConfigsEntries.open(ctx, FleetConfigsPage.General)
    return true
}

@Composable
internal actual fun ShopBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
