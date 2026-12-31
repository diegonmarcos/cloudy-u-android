package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView

/** [IdentifyScreen] as the view over the phone's preview, its buttons in the app's [accent]. */
fun identifyView(
    context: Context, state: IdentifyState, modes: List<IdentifyMode>, shutter: String, accent: Int, onAccent: Int,
    onMode: (String) -> Unit, onShutter: () -> Unit, onBox: (Int) -> Unit,
): View = ComposeView(context).apply {
    setContent {
        MaterialTheme(darkColorScheme(primary = Color(accent), onPrimary = Color(onAccent))) {
            IdentifyScreen(state, modes, shutter, onMode, onShutter, onBox = onBox)
        }
    }
}
