package com.diegonmarcos.cloudcalc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Told when a control of a screen is drawn (true) and leaves (false). The browser host records them for the headless walk. */
val LocalControlProbe = staticCompositionLocalOf<(String, Boolean) -> Unit> { { _, _ -> } }

/** [Modifier.testTag] that also reports the control to [LocalControlProbe]: the canvas of the web page has no DOM to query. */
@Composable
fun Modifier.probed(tag: String): Modifier {
    val probe = LocalControlProbe.current
    DisposableEffect(tag, probe) {
        probe(tag, true)
        onDispose { probe(tag, false) }
    }
    return testTag(tag)
}
