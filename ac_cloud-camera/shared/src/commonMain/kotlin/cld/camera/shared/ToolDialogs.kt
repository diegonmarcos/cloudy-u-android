package cld.camera.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What the photo quality field does with an edit: a deletion is always taken, anything else only when it leaves a quality. */
enum class QualityEdit { TAKEN, REFUSED, OUT_OF_RANGE }

fun photoQualityEdit(old: String, new: String): QualityEdit {
    val deletion = new.length < old.length && (0..new.length).any { old.startsWith(new.take(it)) && old.endsWith(new.drop(it)) }
    if (deletion) return QualityEdit.TAKEN
    val value = new.toIntOrNull() ?: return QualityEdit.REFUSED
    return if (value in PHOTO_QUALITY_RANGE) QualityEdit.TAKEN else QualityEdit.OUT_OF_RANGE
}

@Composable
private fun fieldColors(ink: Color) = TextFieldDefaults.colors(focusedTextColor = ink, unfocusedTextColor = ink)

/** The photo quality dialog's number: focused with the cursor at its end; [onText] has every accepted value. */
@Composable
fun PhotoQualityField(initial: String, ink: Color, modifier: Modifier = Modifier, onOutOfRange: () -> Unit, onText: (String) -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = field,
            onValueChange = { next ->
                // moving the cursor is not an edit
                when (if (next.text == field.text) QualityEdit.TAKEN else photoQualityEdit(field.text, next.text)) {
                    QualityEdit.TAKEN -> {
                        field = next
                        onText(next.text)
                    }
                    QualityEdit.OUT_OF_RANGE -> onOutOfRange()
                    QualityEdit.REFUSED -> Unit
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = fieldColors(ink),
            modifier = Modifier.weight(1f).focusRequester(focus).testTag("photo_quality_field"),
        )
        Text("%", color = ink, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** The decision model: any slug typed, or one of the engine's catalogue [slugs] tapped. */
@Composable
fun ModelPicker(initial: String, slugs: List<String>, ink: Color, modifier: Modifier = Modifier, onText: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    fun set(value: String) {
        text = value
        onText(value)
    }
    Column(modifier.fillMaxWidth()) {
        TextField(
            value = text,
            onValueChange = { set(it) },
            singleLine = true,
            colors = fieldColors(ink),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).testTag("model_field"),
        )
        ChoiceList(slugs, slugs.indexOf(text), ink) { set(slugs[it]) }
    }
}
