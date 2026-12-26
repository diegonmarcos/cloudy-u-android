package com.diegonmarcos.hardtechbiomed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.hardtechbiomed.ui.AppShell
import com.diegonmarcos.hardtechbiomed.ui.AppTheme

/** #2352 the root of Hardtech-BioMed on both targets: MainActivity and the generated web host call it (build.json::web.entry). */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        AppTheme { AppShell(start) }
    }
}
