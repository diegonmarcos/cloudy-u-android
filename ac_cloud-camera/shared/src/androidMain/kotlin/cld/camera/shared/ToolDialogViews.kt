package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView

/** [PhotoQualityField] as the view the phone's dialog shows. */
fun photoQualityView(context: Context, initial: String, ink: Int, onOutOfRange: () -> Unit, onText: (String) -> Unit): View =
    ComposeView(context).apply { setContent { PhotoQualityField(initial, Color(ink), onOutOfRange = onOutOfRange, onText = onText) } }

/** [ModelPicker] as the view the phone's dialog shows. */
fun modelPickerView(context: Context, initial: String, slugs: List<String>, ink: Int, onText: (String) -> Unit): View =
    ComposeView(context).apply { setContent { ModelPicker(initial, slugs, Color(ink), onText = onText) } }

/** [Confirm] as the view a phone dialog shows; [ink] and [accent] are the dialog theme's colors. */
fun confirmView(
    context: Context, tag: String, title: String, description: String, yes: String, no: String, ink: Int, accent: Int,
    onYes: () -> Unit, onNo: () -> Unit,
): View = ComposeView(context).apply {
    setContent { Confirm(tag, title, description, yes, no, Color(ink), Color(accent), onYes = onYes, onNo = onNo) }
}
