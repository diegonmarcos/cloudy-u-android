package com.diegonmarcos.watchdog

import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse

/**
 * #2294 the browser twin: the same packed dashboard in an iframe. No environment can push an envelope into a browser, so the page is told that
 * through its own event channel instead of being left to look as if it were waiting for one.
 */
internal actual fun platformDashboardHost(ctx: FleetContext, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost = object : WebHost {
    private val page = FleetPlatform.current.docs.require(DASHBOARD_ASSET) +
        "<script>window.__wdEvent && window.__wdEvent('wait', 'no environment feeds a browser: machine data reaches the phone app only')</script>"
    override val html: String get() = page
    override fun create(context: Any): Any = error("a browser builds no Android view")
}
