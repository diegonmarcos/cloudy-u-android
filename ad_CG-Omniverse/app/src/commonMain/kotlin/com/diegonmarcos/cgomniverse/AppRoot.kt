package com.diegonmarcos.cgomniverse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.cgomniverse.ui.AppShell
import com.diegonmarcos.cgomniverse.ui.AppTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform

/** The root of CG-Omniverse on both targets: MainActivity and the generated web host call it. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?, startWorld: String? = null, incoming: String? = null, onIncoming: () -> Unit = {}) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        AppTheme { AppShell(startSection = start, startWorld = startWorld, incoming = incoming, onIncoming = onIncoming) }
    }
}
