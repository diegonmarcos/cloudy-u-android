package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable

/** #2463 the device context a shared screen hands to a lib call. Android: android.content.Context itself; browser: the page. */
expect abstract class FleetContext

@Composable
expect fun fleetContext(): FleetContext

/** #2463 an I/O failure shared code throws and catches: java.io.IOException on Android. */
expect open class FleetIOException(message: String?) : Exception
