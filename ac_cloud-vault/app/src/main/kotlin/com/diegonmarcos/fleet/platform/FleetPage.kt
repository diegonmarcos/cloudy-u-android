package com.diegonmarcos.fleet.platform

import androidx.compose.ui.Modifier

/**
 * Android twin of libs:platform's page mark, which this APK does not link. The mark is read by the
 * web build only, so here it changes nothing.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.fleetPage(id: String): Modifier = this
