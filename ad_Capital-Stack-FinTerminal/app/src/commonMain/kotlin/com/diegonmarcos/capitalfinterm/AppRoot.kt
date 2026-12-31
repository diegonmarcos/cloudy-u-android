package com.diegonmarcos.capitalfinterm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.capitalfinterm.ui.AppShell
import com.diegonmarcos.capitalfinterm.ui.AppTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform

/**
 * #2490 the root the web page draws (the generated web host calls it from this package): the SAME shell MainActivity draws, opened at [start] (a
 * section, a page, a dashboard or a function mnemonic of the page's address). Nothing is drawn before the fonts are there ([platformFontsReady]).
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        if (platformFontsReady()) AppTheme { AppShell(startDashboard = start) }
    }
}
