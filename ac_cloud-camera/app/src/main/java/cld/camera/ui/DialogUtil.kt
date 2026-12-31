package cld.camera.ui

import android.content.Context
import android.graphics.Color
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import cld.camera.shared.choiceListView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * When in an activity where the status bar is hidden, the window layoutInDisplayCutoutMode
 * is set to [WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES], and a
 * material alert dialog is present that is large enough, the layout of the dialog will appear
 * broken and sometimes will shift randomly. These extensions force the dialog window to ignore
 * the short edges mode so that it will appear as normal.
 */

fun AlertDialog.ignoreShortEdges() {
    window?.attributes?.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
}

fun AlertDialog.showIgnoringShortEdgeMode(): AlertDialog {
    ignoreShortEdges()
    show()
    return this
}

fun MaterialAlertDialogBuilder.showIgnoringShortEdgeMode(): AlertDialog =
    this.create().showIgnoringShortEdgeMode()

/** The dialog theme's text color, for the shared composables a dialog hosts. */
fun dialogInk(context: Context): Int = MaterialColors.getColor(context, android.R.attr.textColorPrimary, Color.WHITE)

/** One of several values in a dialog, drawn by the shared ChoiceList; picking closes it. */
fun choiceDialog(context: Context, title: String, items: List<String>, checked: Int, onPick: (Int) -> Unit): AlertDialog {
    val builder = MaterialAlertDialogBuilder(context).setTitle(title)
    var shown: AlertDialog? = null
    builder.setView(
        choiceListView(builder.context, items, checked, dialogInk(builder.context)) { i ->
            shown?.dismiss()
            onPick(i)
        },
    )
    return builder.showIgnoringShortEdgeMode().also { shown = it }
}
