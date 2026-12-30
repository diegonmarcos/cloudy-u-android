package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.runtime.Composable

/** #2484 this app links no libs:web-core, so it cannot embed a web build (the twin: src/webShell). */
internal object FleetWebView {
    const val AVAILABLE: Boolean = false

    @Composable
    fun Page(@Suppress("UNUSED_PARAMETER") choice: FleetWebChoice) = Unit
}
