package com.diegonmarcos.ide

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy

/** Apply the shared dark surface to a screen's window bars. */
fun Ui.screen(a: Activity) {
    val bg = a.getColor(R.color.ide_bg)
    a.window.statusBarColor = bg
    a.window.navigationBarColor = bg
}

/** [content] on the hub's dark surface, as the view an Activity sets. */
fun Ui.composeView(a: Activity, content: @Composable () -> Unit): ComposeView {
    screen(a)
    return ComposeView(a).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { Theme(content) }
    }
}

/** The activity's whole screen: [content] under the hub's CloudKitTheme (what androidx.activity.compose.setContent is elsewhere). */
fun Activity.setContent(content: @Composable () -> Unit) = setContentView(Ui.composeView(this, content))
