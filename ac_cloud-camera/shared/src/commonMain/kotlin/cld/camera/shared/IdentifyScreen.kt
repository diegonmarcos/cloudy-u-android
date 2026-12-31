package cld.camera.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import cld.camera.identify.BoxMapping

/** A detected object in the pixels of the analysed frame, with its tracking [id] when the stream has one. */
class SeenBox(val label: String, val p: Double, val x: Int, val y: Int, val w: Int, val h: Int, val id: Int? = null)

/** "suit 70% #7": the label, its confidence, and the tracking id when there is one. */
fun boxCaption(b: SeenBox): String = "${b.label} ${kotlin.math.round(b.p * 100).toInt()}%" + (b.id?.let { " #$it" } ?: "")

/** What Identify shows: the line under the viewfinder, the chosen mode and the boxes of the latest detection. */
class IdentifyState {
    var status by mutableStateOf("")
    var mode by mutableStateOf("")
    var boxes by mutableStateOf<List<SeenBox>>(emptyList())
        private set
    var frameW = 0
        private set
    var frameH = 0
        private set

    fun show(found: List<SeenBox>, width: Int, height: Int) {
        frameW = width
        frameH = height
        boxes = found
    }

    fun clear() = show(emptyList(), 0, 0)
}

/** A mode of the viewfinder under its button. */
class IdentifyMode(val id: String, val label: String)

/**
 * Over the Identify viewfinder: a frame per detected object with its caption (a tap hands its index to [onBox]), then the status
 * line, the mode buttons and the shutter.
 */
@Composable
fun IdentifyScreen(
    state: IdentifyState, modes: List<IdentifyMode>, shutter: String, onMode: (String) -> Unit, onShutter: () -> Unit,
    modifier: Modifier = Modifier, onBox: (Int) -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        IdentifyBoxes(state, onBox)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding()) {
            Text(
                state.status, color = Color.White,
                modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("identify_status"),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                for (mode in modes) {
                    val on = mode.id == state.mode
                    Button(
                        onClick = { onMode(mode.id) },
                        modifier = Modifier.alpha(if (on) 1f else 0.55f).testTag("identify_mode:${mode.id}").semantics { selected = on },
                    ) { Text(mode.label) }
                }
            }
            Button(onClick = onShutter, modifier = Modifier.fillMaxWidth().testTag("identify_shutter")) { Text(shutter) }
        }
    }
}

@Composable
private fun IdentifyBoxes(state: IdentifyState, onBox: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val boxes = state.boxes
    val frameW = state.frameW
    val frameH = state.frameH
    Canvas(
        Modifier.fillMaxSize().testTag("identify_boxes").pointerInput(boxes, frameW, frameH) {
            val width = size.width
            val height = size.height
            val rects = boxes.map { BoxMapping.toView(it.x, it.y, it.w, it.h, frameW, frameH, width, height) }
            detectTapGestures { at ->
                val i = BoxMapping.hit(rects, at.x, at.y)
                if (i >= 0 && i < boxes.size) onBox(i)
            }
        },
    ) {
        val width = size.width.toInt()
        val height = size.height.toInt()
        val style = TextStyle(color = Color.White, fontSize = 14.dp.toSp())
        for (it in boxes) {
            val r = BoxMapping.toView(it.x, it.y, it.w, it.h, frameW, frameH, width, height)
            drawRect(Color.Yellow, Offset(r[0], r[1]), Size(r[2] - r[0], r[3] - r[1]), style = Stroke(3.dp.toPx()))
            val caption = measurer.measure(boxCaption(it), style, maxLines = 1)
            val top = maxOf(0f, r[1] - 20.dp.toPx())
            drawRect(Color(0xAA000000), Offset(r[0], top), Size(caption.size.width + 8.dp.toPx(), 20.dp.toPx()))
            drawText(caption, topLeft = Offset(r[0] + 4.dp.toPx(), top + (20.dp.toPx() - caption.size.height) / 2f))
        }
    }
}
