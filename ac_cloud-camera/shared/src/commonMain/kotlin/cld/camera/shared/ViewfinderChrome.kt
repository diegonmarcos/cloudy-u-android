package cld.camera.shared

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** How far the viewfinder's icons are turned to stay upright as the phone turns, in degrees. */
class ChromeRotation {
    var degrees by mutableStateOf(0f)
}

/** [degrees] reached the short way round, over the 400 ms the phone's icons take to turn. */
@Composable
internal fun turning(degrees: Float): Float {
    val last = remember { floatArrayOf(degrees) }
    val delta = ((degrees - last[0]) % 360f + 540f) % 360f - 180f
    last[0] += delta
    val angle by animateFloatAsState(last[0], tween(400, easing = LinearEasing))
    return angle
}

/** One entry of the option bar: a declared category of res/xml/camera_options.xml. */
data class OptionIcon(val id: String, val title: String, val short: String)

/**
 * #2319 one entry per declared camera option category, in declared order, centred and scrolling when they do not fit. [icon] draws
 * the entry's glyph above its short name where the platform has one; a long press names the category.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionBar(
    items: List<OptionIcon>, onPick: (Int) -> Unit, modifier: Modifier = Modifier, rotation: Float = 0f,
    icon: (@Composable (Int) -> Unit)? = null,
) {
    val angle = turning(rotation)
    BoxWithConstraints(modifier) {
        val least = maxWidth
        Row(Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).widthIn(min = least), Arrangement.Center, Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                @Suppress("DEPRECATION")
                TooltipBox(
                    TooltipDefaults.rememberPlainTooltipPositionProvider(), { PlainTooltip { Text(item.title) } }, rememberTooltipState(),
                    Modifier.fillMaxHeight(),
                ) {
                    Column(
                        Modifier.width(56.dp).fillMaxHeight().rotate(angle).clickable { onPick(i) }
                            .testTag("category:${item.id}").semantics { contentDescription = item.title },
                        Arrangement.Center, Alignment.CenterHorizontally,
                    ) {
                        if (icon != null) Box(Modifier.size(22.dp).testTag("icon:${item.id}")) { icon(i) }
                        Text(item.short, color = Color.White, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** #2319 the zoom presets: a lens that reports 0.999 or 1.99 still has its 1x / 2x. */
object ZoomPresets {
    const val TOLERANCE = 0.05f

    fun label(preset: Float): String =
        (if (preset == preset.toInt().toFloat()) preset.toInt().toString() else preset.toString()) + "x"

    fun supported(preset: Float, min: Float, max: Float): Boolean =
        preset >= min - TOLERANCE && preset <= max + TOLERANCE

    fun clamp(preset: Float, min: Float, max: Float): Float = preset.coerceIn(min, max)

    /** The preset the camera sits on, or none while a pinch is between two of them. */
    fun active(ratio: Float, presets: List<Float>): Float? = presets.firstOrNull { abs(it - ratio) <= TOLERANCE }
}

/** What the camera last reported: until it has, every preset is closed. */
class ZoomState {
    var ratio by mutableStateOf(1f)
        private set
    var min by mutableStateOf(1f)
        private set
    var max by mutableStateOf(1f)
        private set
    var reported by mutableStateOf(false)
        private set

    fun update(ratio: Float, min: Float, max: Float) {
        this.ratio = ratio
        this.min = min
        this.max = max
        reported = true
    }
}

private const val CLOSED_ALPHA = 0.35f

/** #2319 the zoom preset buttons below the camera box; the one the camera sits on is yellow, one the lens lacks is dimmed. */
@Composable
fun ZoomPresetBar(presets: List<Float>, state: ZoomState, onPick: (Float) -> Unit, modifier: Modifier = Modifier, rotation: Float = 0f) {
    val angle = turning(rotation)
    val current = ZoomPresets.active(state.ratio, presets)
    Row(modifier) {
        for (preset in presets) {
            val label = ZoomPresets.label(preset)
            val open = state.reported && ZoomPresets.supported(preset, state.min, state.max)
            val on = open && preset == current
            Box(
                Modifier.padding(horizontal = 3.dp).size(44.dp, 32.dp).rotate(angle).alpha(if (open) 1f else CLOSED_ALPHA)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0x99000000))
                    .clickable(enabled = open) { onPick(ZoomPresets.clamp(preset, state.min, state.max)) }
                    .testTag("zoom:$label").semantics { contentDescription = "Zoom $label"; selected = on },
                Alignment.Center,
            ) {
                Text(label, color = if (on) Color.Yellow else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
