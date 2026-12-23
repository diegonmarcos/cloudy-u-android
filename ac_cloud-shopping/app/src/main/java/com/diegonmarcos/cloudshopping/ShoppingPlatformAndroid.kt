package com.diegonmarcos.cloudshopping

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage

/** #2216 the Android twin: the gear opens the fleet's Configs activity on General (as before); true = handled, nothing to draw in place. */
internal fun platformOpenFleetConfigs(ctx: Context): Boolean {
    FleetConfigsEntries.open(ctx, FleetConfigsPage.General)
    return true
}
