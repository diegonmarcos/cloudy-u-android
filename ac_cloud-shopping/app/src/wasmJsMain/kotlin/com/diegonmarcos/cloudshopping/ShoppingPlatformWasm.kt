package com.diegonmarcos.cloudshopping

import androidx.compose.runtime.Composable
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl

/** #2216 the browser twin: a page has no Configs activity; false = the shell draws the same Configs screen in place. */
internal actual fun platformOpenFleetConfigs(ctx: FleetContext): Boolean = false

/** A page has no system Back to take over. */
@Composable
internal actual fun ShopBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

internal actual fun platformNavDecl(): NavDecl = FleetPlatform.current.docs.let { docs ->
    NavDecl.parse(docs.require("ui.sections"), docs.require("ui.bottom_nav"), docs.require("ui.default_section"))
}
