package com.diegonmarcos.superapp.navbartop1

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.NavUiSettings
import com.diegonmarcos.superapp.bottomnav.currentNavUi

/** #2207 the Android side of the seam declared in NavBarsPlatform.kt: the lib's own calls, unchanged. */
@Composable
internal actual fun platformCurrentNavUi(): NavUiSettings = currentNavUi()

@Composable
internal actual fun platformChromeBarVisibility(hidden: Boolean, content: @Composable () -> Unit) {
    ChromeBarVisibility(hidden = hidden) { content() }
}

internal actual fun Modifier.platformTestTagsAsResourceId(): Modifier = this.semantics { testTagsAsResourceId = true }

@Composable
internal actual fun platformWindowHeightPx(): () -> Int {
    val root = LocalView.current.rootView
    return { root.height }
}

@Composable
internal actual fun platformConfigsMemory(): ConfigsMemory {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember(ctx) {
        val prefs = ctx.getSharedPreferences("fleetcfg_strip", android.content.Context.MODE_PRIVATE)
        object : ConfigsMemory {
            override fun get(key: String): String? = prefs.getString(key, null)
            override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
        }
    }
}
