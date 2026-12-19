package com.diegonmarcos.superapp.navbartop1

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.NavUiSettings
import com.diegonmarcos.superapp.bottomnav.currentNavUi

/** #2207 the Android side of the seam declared in NavBarsPlatform.kt: the lib's own calls, unchanged. */
@Composable
internal fun platformCurrentNavUi(): NavUiSettings = currentNavUi()

@Composable
internal fun platformChromeBarVisibility(hidden: Boolean, content: @Composable () -> Unit) {
    ChromeBarVisibility(hidden = hidden) { content() }
}

internal fun Modifier.platformTestTagsAsResourceId(): Modifier = this.semantics { testTagsAsResourceId = true }

@Composable
internal fun platformWindowHeightPx(): () -> Int {
    val root = LocalView.current.rootView
    return { root.height }
}
