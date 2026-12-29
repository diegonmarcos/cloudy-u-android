package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable

actual abstract class FleetContext

private object PageContext : FleetContext()

@Composable
actual fun fleetContext(): FleetContext = PageContext

actual open class FleetIOException actual constructor(message: String?) : Exception(message)
