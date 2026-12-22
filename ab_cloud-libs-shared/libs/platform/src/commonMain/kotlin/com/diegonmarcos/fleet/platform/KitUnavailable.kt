package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.uikit.KitEmptyState

/**
 * #2216 S4 the ONE drawing of "this needs the phone": a page that sits on a [DeviceOnly] seam (or an [Availability.Unavailable] answer) draws this with the
 * declared reason. It is the only difference allowed between an APK and its wasm, declared in build.json::web.unavailable and counted by the parity guard.
 */
object UnavailableTags {
    const val PANE = "platform_unavailable"
}

@Composable
fun KitUnavailable(title: String?, reason: String, modifier: Modifier = Modifier) {
    KitEmptyState(title, reason, modifier.testTag(UnavailableTags.PANE))
}
