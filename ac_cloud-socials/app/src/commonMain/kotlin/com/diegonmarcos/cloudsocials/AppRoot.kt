package com.diegonmarcos.cloudsocials

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.cloudsocials.ui.AppTheme
import com.diegonmarcos.cloudsocials.ui.SocialsShell
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform

/** #2527 THE root of Cloud Socials on both targets (build.json::web.entry). [start] is a tab id of build.json::ui (the page's #hash). */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        AppTheme { SocialsShell(start) }
    }
}
