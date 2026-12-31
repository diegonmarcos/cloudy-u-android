package cld.camera.ui

import androidx.compose.ui.platform.ComposeView
import cld.camera.shared.ChromeRotation
import cld.camera.shared.ZoomState
import cld.camera.shared.showZoomPresets

/** #2319 the zoom preset buttons below the camera box (shared ZoomPresetBar). The presets are declared in res/xml/camera_options.xml. */
class ZoomPresetRow(view: ComposeView, presets: List<Float>, rotation: ChromeRotation, onPick: (Float) -> Unit) {
    private val state = ZoomState()

    init {
        view.showZoomPresets(presets, state, rotation, onPick)
    }

    /** Follows the camera's ZoomState, so pinch, the zoom bar and the keys keep the highlight true. */
    fun update(ratio: Float, minRatio: Float, maxRatio: Float) = state.update(ratio, minRatio, maxRatio)
}
