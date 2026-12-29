package com.diegonmarcos.cloudshopping

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.FleetContext

/** #2216 opens the fleet's Configs on General; false = this platform has no Configs activity and the shell draws the same screen in place. */
internal expect fun platformOpenFleetConfigs(ctx: FleetContext): Boolean

/** The system Back while [enabled]. */
@Composable
internal expect fun ShopBackHandler(enabled: Boolean, onBack: () -> Unit)
