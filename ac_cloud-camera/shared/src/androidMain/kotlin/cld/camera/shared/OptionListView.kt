package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView

/** [OptionList] as the view a phone dialog shows; [ink] is the dialog theme's text color. */
fun optionListView(context: Context, rows: List<OptionState>, ink: Int, onPick: (Int) -> Unit): View =
    ComposeView(context).apply { setContent { OptionList(rows, Color(ink), onPick = onPick) } }

/** [ChoiceList] as the view a phone dialog shows. */
fun choiceListView(context: Context, items: List<String>, checked: Int, ink: Int, onPick: (Int) -> Unit): View =
    ComposeView(context).apply { setContent { ChoiceList(items, checked, Color(ink), onPick = onPick) } }
