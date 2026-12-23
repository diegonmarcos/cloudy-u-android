package com.diegonmarcos.cloudshopping

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.cloudshopping.ui.AppTheme
import com.diegonmarcos.cloudshopping.ui.ShopShell
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform

/**
 * #2216 S2 THE root of Cloud Shopping on both targets: MainActivity calls it with the Android platform, the generated web host with the browser's
 * (build.json::web.entry). [start] is the build.json::ui page id to open first (the page's #hash, every page of the parity run), else the declared default.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        AppTheme { ShopShell(start) }
    }
}
