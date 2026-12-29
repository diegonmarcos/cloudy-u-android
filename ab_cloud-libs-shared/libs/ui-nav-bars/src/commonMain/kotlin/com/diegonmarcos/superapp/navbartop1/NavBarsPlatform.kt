package com.diegonmarcos.superapp.navbartop1

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.diegonmarcos.superapp.bottomnav.NavUiSettings

/*
 * #2207 THE PLATFORM SEAM OF THE SHARED NAV BARS (expect/actual since #2463). Android: src/androidMain/.../NavBarsPlatformAndroid.kt;
 * browser: src/wasmJsMain/.../NavBarsPlatformWasm.kt.
 */

/** The settings in force (Android: the persisted prefs over the app default). */
@Composable
internal expect fun platformCurrentNavUi(): NavUiSettings

/** Slides a bar away while the chrome is hidden. */
@Composable
internal expect fun platformChromeBarVisibility(hidden: Boolean, content: @Composable () -> Unit)

/** Test tags as resource ids (Android UI tests; nothing on the web). */
internal expect fun Modifier.platformTestTagsAsResourceId(): Modifier

/** The window's height, read on each layout. */
@Composable
internal expect fun platformWindowHeightPx(): () -> Int

@Composable
internal expect fun platformConfigsMemory(): ConfigsMemory

/** #2461 Where a Configs strip remembers its last parent and each parent's last page: platformConfigsMemory(), one per platform. */
internal interface ConfigsMemory {
    fun get(key: String): String?
    fun put(key: String, value: String)
}
