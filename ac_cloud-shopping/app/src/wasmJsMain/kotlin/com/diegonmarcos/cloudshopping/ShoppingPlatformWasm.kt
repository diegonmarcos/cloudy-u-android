package com.diegonmarcos.cloudshopping

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.FleetContext

/** #2216 the browser twin: a page has no Configs activity; false = the shell draws the same Configs screen in place. */
internal actual fun platformOpenFleetConfigs(ctx: FleetContext): Boolean = false

/** A page has no system Back to take over. */
@Composable
internal actual fun ShopBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
