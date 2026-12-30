package com.diegonmarcos.hardtechcad

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechcad.ui.AppShell
import com.diegonmarcos.hardtechcad.ui.AppTheme

/** #2490 the root of Hardtech-CAD on both targets: MainActivity and the generated web host call it. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    remember { platformSetup() }
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        AppTheme { AppShell(start) }
    }
}
