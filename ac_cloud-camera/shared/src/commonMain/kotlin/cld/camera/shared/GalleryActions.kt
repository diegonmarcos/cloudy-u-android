package cld.camera.shared

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What the gallery does with the capture in view, in the order of the phone's former menu; [inMenu] ones sit under More. */
enum class GalleryAction(val inMenu: Boolean) {
    EDIT(false), DELETE(false), INFO(false), SHARE(false), EDIT_WITH(true), SCAN_CONTENTS(true)
}

/** An action as one platform offers it: under its name, with its picture if it has one. */
class GalleryButton(val action: GalleryAction, val label: String, val icon: Painter? = null)

/** The gallery's actions: the buttons in the bar, the rest under [moreLabel]. A platform passes only what it can do. */
@Composable
fun GalleryToolbar(buttons: List<GalleryButton>, ink: Color, moreLabel: String, modifier: Modifier = Modifier, onAction: (GalleryAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(modifier.testTag("gallery_toolbar"), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        for (button in buttons.filter { !it.action.inMenu }) {
            Box(
                Modifier.clickable { onAction(button.action) }.defaultMinSize(48.dp, 48.dp).padding(horizontal = 6.dp)
                    .testTag("gallery:${button.action}").semantics { contentDescription = button.label },
                Alignment.Center,
            ) {
                val icon = button.icon
                if (icon != null) Image(icon, null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(ink))
                else Text(button.label, color = ink, fontSize = 13.sp)
            }
        }
        val rest = buttons.filter { it.action.inMenu }
        if (rest.isNotEmpty()) {
            Box {
                Box(
                    Modifier.clickable { open = true }.defaultMinSize(48.dp, 48.dp).testTag("gallery:more").semantics { contentDescription = moreLabel },
                    Alignment.Center,
                ) { Text("\u22EE", color = ink, fontSize = 20.sp) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for (button in rest) {
                        DropdownMenuItem(
                            text = { Text(button.label) },
                            onClick = { open = false; onAction(button.action) },
                            modifier = Modifier.testTag("gallery:${button.action}"),
                        )
                    }
                }
            }
        }
    }
}

/** The question before a capture is deleted. */
@Composable
fun DeleteConfirm(
    title: String, description: String, delete: String, cancel: String, ink: Color, accent: Color,
    modifier: Modifier = Modifier, onDelete: () -> Unit, onCancel: () -> Unit,
) = Confirm("delete", title, description, delete, cancel, ink, accent, modifier, onYes = onDelete, onNo = onCancel)

/** A question with a yes and a no, under [tag]. */
@Composable
fun Confirm(
    tag: String, title: String, description: String, yes: String, no: String, ink: Color, accent: Color,
    modifier: Modifier = Modifier, onYes: () -> Unit, onNo: () -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp).testTag("${tag}_confirm")) {
        Text(title, color = ink, fontSize = 22.sp)
        Text(description, color = ink, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp))
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onNo, modifier = Modifier.testTag("${tag}_cancel")) { Text(no, color = accent) }
            TextButton(onClick = onYes, modifier = Modifier.testTag("${tag}_yes")) { Text(yes, color = accent) }
        }
    }
}
