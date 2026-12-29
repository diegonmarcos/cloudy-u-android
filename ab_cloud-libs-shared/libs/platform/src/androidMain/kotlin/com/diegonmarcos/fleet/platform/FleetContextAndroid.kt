package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

actual typealias FleetContext = android.content.Context

@Composable
actual fun fleetContext(): FleetContext = LocalContext.current

actual typealias FleetIOException = java.io.IOException
