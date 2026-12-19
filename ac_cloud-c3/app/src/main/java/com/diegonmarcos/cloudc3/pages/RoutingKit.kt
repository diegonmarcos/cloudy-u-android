package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #2167 the small pieces the four Routing pages share: a heading, a caption, a state pill (a FILTER or a choice inside a form, never navigation: the
 * two rows of the Network tab are the fleet's shared navbar), a button, a text field, a fact line and the topology drawing.
 */
internal object RK {
    fun at(ms: Long): String = if (ms <= 0L) "never" else com.diegonmarcos.cloudc3.cloud.C3Clock.hms(ms)
}

/** 0 neutral, 1 ok, 2 warn, 3 bad. */
internal fun toneColor(tone: Int, neutral: Color): Color = when (tone) {
    1 -> KitStoreRow.UP
    2 -> KitStoreRow.UPDATE
    3 -> KitStoreRow.BAD
    else -> neutral
}

@Composable
internal fun RHead(text: String, tag: String? = null) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = KitStoreRow.padH, end = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

@Composable
internal fun RCap(text: String, color: Color = LocalKitPalette.current.textSecondary, mono: Boolean = false, tag: String? = null, pad: Boolean = true) {
    Text(text, color = color, fontSize = KitStoreRow.caption, fontFamily = if (mono) FontFamily.Monospace else null,
        modifier = Modifier.then(if (pad) Modifier.padding(horizontal = KitStoreRow.padH, vertical = 1.dp) else Modifier).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

/** A state pill: a filter or a choice inside a form; lit when [on]. */
@Composable
internal fun RPill(label: String, on: Boolean, tag: String, onClick: (() -> Unit)?) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight, top = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag))
}

@Composable
internal fun RButton(label: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(label, color = if (enabled) p.accent else p.textSecondary, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.gap, top = KitStoreRow.tight).border(1.dp, if (enabled) p.accent else p.hairline, shape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(tag))
}

@Composable
internal fun RField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label, fontSize = KitStoreRow.caption) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 2.dp).testTag(tag))
}

/** One fact of a sheet: the key small, the value selectable-looking mono, wrapped. */
@Composable
internal fun RFact(key: String, value: String, color: Color = LocalKitPalette.current.textPrimary, tag: String? = null) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 2.dp).then(if (tag == null) Modifier else Modifier.testTag(tag))) {
        Text(key, color = p.textSecondary, fontSize = KitStoreRow.caption)
        Text(value.ifBlank { "-" }, color = color, fontSize = KitStoreRow.meta, fontFamily = FontFamily.Monospace)
    }
}

/** A node of the topology drawing: [tone] 0 neutral, 1 ok, 2 warn, 3 bad. */
data class TopoNode(val label: String, val sub: String = "", val tone: Int = 0)

/** One column of the drawing (a stage of the path); the arrow between two columns is drawn by [TopoDiagram]. */
data class TopoLayer(val title: String, val nodes: List<TopoNode>)

/**
 * The topology drawing of a page: the stages of the path left to right, each a column of boxes (a box is coloured by what is known of it, a gate says so),
 * an arrow between stages. Scrolls sideways; the boxes are the page's own declared rows, never a fixed picture.
 */
@Composable
fun TopoDiagram(layers: List<TopoLayer>, tag: String) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap).testTag(tag), verticalAlignment = Alignment.Top) {
        layers.forEachIndexed { i, layer ->
            if (i > 0) Text("\u2192", color = p.accent, fontSize = KitStoreRow.title, modifier = Modifier.padding(horizontal = KitStoreRow.tight).padding(top = KitStoreRow.padV * 2))
            Column(Modifier.widthIn(min = 96.dp, max = 168.dp).testTag("$tag:${layer.title}"), verticalArrangement = Arrangement.spacedBy(KitStoreRow.tight)) {
                Text(layer.title, color = p.textSecondary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
                layer.nodes.forEach { n ->
                    val c = toneColor(n.tone, p.hairline)
                    Column(Modifier.fillMaxWidth().border(1.dp, c, RoundedCornerShape(KitStoreRow.tight)).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight)) {
                        Text(n.label, color = p.textPrimary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, maxLines = 2)
                        if (n.sub.isNotBlank()) Text(n.sub, color = if (n.tone == 0) p.textSecondary else c, fontSize = KitStoreRow.caption, maxLines = 2)
                    }
                }
            }
        }
        Box(Modifier.padding(end = KitStoreRow.padH))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RSheet(tag: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = KitStoreRow.padH * 2).testTag(tag)) { content() }
    }
}
