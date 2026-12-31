package cld.camera.shared

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource

/** [OptionBar] in the viewfinder's layout; [icons] are the app's drawables, one per item. */
fun ComposeView.showOptionBar(items: List<OptionIcon>, icons: List<Int>, rotation: ChromeRotation, onPick: (Int) -> Unit) =
    setContent {
        OptionBar(items, onPick, Modifier.fillMaxSize(), rotation.degrees) { i ->
            Image(painterResource(icons[i]), null, Modifier.fillMaxSize())
        }
    }

/** [ZoomPresetBar] in the viewfinder's layout. */
fun ComposeView.showZoomPresets(presets: List<Float>, state: ZoomState, rotation: ChromeRotation, onPick: (Float) -> Unit) =
    setContent { ZoomPresetBar(presets, state, onPick, rotation = rotation.degrees) }
