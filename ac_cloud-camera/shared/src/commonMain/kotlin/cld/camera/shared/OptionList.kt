package cld.camera.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One setting of a category as it is now: what it is called, what it is set to (or why it cannot be), and whether it can be tapped. */
data class OptionState(val name: String, val status: String, val enabled: Boolean)

/** Every option of a category, none left out: a row that cannot act is dimmed and says why. */
@Composable
fun OptionList(rows: List<OptionState>, ink: Color, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("option_list")) {
        rows.forEachIndexed { i, row ->
            Column(
                Modifier.fillMaxWidth().clickable(enabled = row.enabled) { onPick(i) }.alpha(if (row.enabled) 1f else DIMMED)
                    .testTag("option:${row.name}").padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text(row.name, color = ink, fontSize = 16.sp)
                if (row.status.isNotEmpty()) Text(row.status, color = ink.copy(alpha = SECONDARY), fontSize = 13.sp)
            }
        }
    }
}

/** One of several values, the current one marked. */
@Composable
fun ChoiceList(items: List<String>, checked: Int, ink: Color, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("choice_list")) {
        items.forEachIndexed { i, item ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = i == checked) { onPick(i) }.testTag("choice:$i")
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = i == checked, onClick = null, colors = RadioButtonDefaults.colors(unselectedColor = ink))
                Text(item, color = ink, fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}

private const val DIMMED = 0.45f
private const val SECONDARY = 0.7f
