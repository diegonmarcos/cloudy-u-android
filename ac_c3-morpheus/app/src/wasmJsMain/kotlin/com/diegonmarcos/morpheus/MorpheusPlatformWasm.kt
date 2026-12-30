package com.diegonmarcos.morpheus

import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse

/** #2294 the browser twins: no Cloud Account provider and no SuperApp on a page; the web view is an iframe of the same page. */
internal actual fun platformSurfaces(): Surfaces = FleetPlatform.current.docs.let { docs ->
    Surfaces(
        docs.require("surfaces.dagu_url"), docs.require("surfaces.paca_url"), docs.require("surfaces.paca_direct"), docs.require("auth_host"),
        docs.require("surfaces.superapp_package"),
    )
}

internal actual fun platformProbeRegistry(ctx: FleetContext): String? = null

internal actual fun platformOpenFleetPanel(ctx: FleetContext): (() -> Unit)? = null

internal actual fun platformMorpheusHost(ctx: FleetContext, state: MorpheusState, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost = object : WebHost {
    override val url: String? get() = state.load.url
    override val html: String? get() = state.load.html
    override fun create(context: Any): Any = error("a browser builds no Android view")
}
