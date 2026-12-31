package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView

/** [FileDetailsCard] as the view the phone's File Details dialog shows; [ink] is the dialog theme's text color. */
fun fileDetailsView(context: Context, rows: List<Pair<String, String>>, ink: Int): View =
    ComposeView(context).apply { setContent { FileDetailsCard(rows, Color(ink)) } }
