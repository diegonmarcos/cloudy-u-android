package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.drawable.toBitmap

/** One button of the phone's scan result, its picture a drawable of the app. */
class ScanButton(val label: String, val icon: Int, val onClick: () -> Unit)

/** [ScanResultCard] as the view the phone's dialog shows; [ink] and [field] are the dialog theme's colors. */
fun scanResultView(context: Context, title: String, value: String, ink: Int, field: Int, copy: ScanButton, share: ScanButton, open: ScanButton?): View {
    // a drawable, not a painter resource: one of the pictures is a state list, which painterResource cannot read
    fun ScanButton.action() = ScanAction(label, BitmapPainter(context.getDrawable(icon)!!.toBitmap().asImageBitmap()), onClick)
    val actions = Triple(copy.action(), share.action(), open?.action())
    return ComposeView(context).apply {
        setContent { ScanResultCard(title, value, Color(ink), Color(field), actions.first, actions.second, actions.third) }
    }
}
