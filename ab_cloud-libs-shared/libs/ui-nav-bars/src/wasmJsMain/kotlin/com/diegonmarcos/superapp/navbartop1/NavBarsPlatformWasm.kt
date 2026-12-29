package com.diegonmarcos.superapp.navbartop1

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import com.diegonmarcos.superapp.bottomnav.LocalNavUiSettings
import com.diegonmarcos.superapp.bottomnav.NavUiDecl
import com.diegonmarcos.superapp.bottomnav.NavUiSettings

/** #2207 the wasm side of the seam declared in NavBarsPlatform.kt: the app default (no persisted prefs on the page), the same slide as the Android bar, no resource ids, the window's own size. */
@Composable
internal actual fun platformCurrentNavUi(): NavUiSettings = LocalNavUiSettings.current ?: NavUiDecl.DEFAULT

@Composable
internal actual fun platformChromeBarVisibility(hidden: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible = !hidden, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) { content() }
}

internal actual fun Modifier.platformTestTagsAsResourceId(): Modifier = this

@Composable
internal actual fun platformWindowHeightPx(): () -> Int {
    val info = LocalWindowInfo.current
    return { info.containerSize.height }
}

@Composable
internal actual fun platformConfigsMemory(): ConfigsMemory = object : ConfigsMemory {
    override fun get(key: String): String? = kotlinx.browser.localStorage.getItem("fleetcfg_strip." + key)
    override fun put(key: String, value: String) { kotlinx.browser.localStorage.setItem("fleetcfg_strip." + key, value) }
}
