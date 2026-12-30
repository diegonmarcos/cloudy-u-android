package com.diegonmarcos.watchdog

import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse

/** The web view that shows the packed dashboard ([DASHBOARD_ASSET]) with the chrome's scroll hooks. */
internal expect fun platformDashboardHost(ctx: FleetContext, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost
