package org.fossify.phone.sim

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow

/** #2102 the operations-console building blocks of the SIM pages: section card, key/value row, status chip, signal bar. */
internal object SimUi {
    const val TAG_CARD = "dialer_sim_card:"
    const val TAG_CHIP = "dialer_sim_chip:"
    const val TAG_SIGNAL = "dialer_sim_signal"
    const val TAG_PERMS_LINK = "dialer_sim_perms_link:"
    val CHIP_OK = Color(0xFF2F855A)
    val CHIP_WARN = Color(0xFFB7791F)
    val CHIP_INFO = Color(0xFF2B6CB0)
    val CHIP_DIM = Color(0xFF4A5568)

    fun chipColor(kind: String): Color = when (kind) { "ok" -> CHIP_OK; "warn" -> CHIP_WARN; "info" -> CHIP_INFO; else -> CHIP_DIM }
}

@Composable
internal fun ConsoleCard(title: String, c: ThemeColors, modifier: Modifier = Modifier, subtitle: String = "", content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().testTag(SimUi.TAG_CARD + title)
            .background(c.island, RoundedCornerShape(14.dp)).border(1.dp, c.islandBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV),
        verticalArrangement = Arrangement.spacedBy(KitStoreRow.tight),
    ) {
        Text(title.uppercase(), color = c.accentOnIsland, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
        if (subtitle.isNotEmpty()) KitStoreCaption(subtitle, color = c.onIsland.copy(alpha = 0.6f))
        content()
    }
}

/**
 * A key/value line: dim label, value. An "n/a (needs ...)" value reads italic and dimmer; when the need is a permission the row links to its row on
 * Cloud Dialer's own Configs > Perms page (never to Cloud Account). Long-press copies when [onCopy] is set.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConsoleRow(label: String, value: String, c: ThemeColors, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onCopy: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val na = value.startsWith("n/a")
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val permRow = if (na && onClick == null) SimPermsLink.target(value) else null
    val click = onClick ?: permRow?.let { id -> { org.fossify.phone.configs.DialerPermsLink.open(ctx, listOf(id)) } }
    Row(
        modifier.fillMaxWidth().combinedClickable(enabled = click != null || onCopy != null, onClick = click ?: {}, onLongClick = onCopy)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap),
    ) {
        Text(label, Modifier.weight(SimSubPages.LABEL_WEIGHT), color = c.onIsland.copy(alpha = 0.6f), fontSize = KitStoreRow.meta)
        Text(
            value, Modifier.weight(1f - SimSubPages.LABEL_WEIGHT), fontSize = KitStoreRow.body,
            color = if (na) c.onIsland.copy(alpha = 0.5f) else c.onIsland, fontStyle = if (na) FontStyle.Italic else FontStyle.Normal,
        )
        if (permRow != null) Text("Perms \u203a", Modifier.testTag(SimUi.TAG_PERMS_LINK + permRow), color = c.accentOnIsland, fontSize = KitStoreRow.caption)
        trailing()
    }
}

@Composable
internal fun ConsoleHeading(text: String, c: ThemeColors) {
    Text(text.uppercase(), Modifier.padding(top = KitStoreRow.tight), color = c.onIsland.copy(alpha = 0.55f), fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
}

@Composable
internal fun StatusChip(text: String, kind: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.testTag(SimUi.TAG_CHIP + text).background(SimUi.chipColor(kind), RoundedCornerShape(50)).padding(horizontal = KitStoreRow.gap, vertical = 2.dp),
        color = Color.White, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, maxLines = 1,
    )
}

@Composable
internal fun ChipRow(chips: List<Pair<String, String>>) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.tight)) {
        chips.forEach { (t, k) -> StatusChip(t, k) }
    }
}

/** Five rising bars, filled from the system level (0..4) or the dBm. */
@Composable
internal fun SignalBar(level: Int?, dbm: Int?, c: ThemeColors, modifier: Modifier = Modifier) {
    val filled = Math.round(SimLiveRows.barFraction(level, dbm) * 5)
    val known = level != null || SimLiveRows.ok(dbm) != null
    Row(modifier.testTag(SimUi.TAG_SIGNAL), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
        for (i in 1..5) Box(
            Modifier.width(6.dp).height((4 + i * 4).dp)
                .background(if (known && i <= filled) SimUi.CHIP_OK else c.onIsland.copy(alpha = 0.2f), RoundedCornerShape(1.dp)),
        )
    }
}

@Composable
internal fun ActionRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight), horizontalArrangement = Arrangement.spacedBy(KitStoreRow.gap)) { content() }
}

@Composable
internal fun SimEditor(f: SimField, initial: String, c: ThemeColors, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember(f.id) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().padding(vertical = KitStoreRow.tight)) {
        if (f.kind == "choice") {
            (f.options + "").forEach { o ->
                ConsoleRow(if (o.isEmpty()) "Clear" else o, if (o == initial) "selected" else "", c, onClick = { onSave(o) })
            }
        } else {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), label = { KitStoreCaption(f.label) },
                textStyle = TextStyle(fontSize = KitStoreRow.body, color = c.onIsland), singleLine = f.kind != "multiline",
                keyboardOptions = KeyboardOptions(keyboardType = if (f.kind == "number") KeyboardType.Number else KeyboardType.Text),
            )
            ActionRow {
                KitStoreQuick("Save", KitStoreRow.BLUE_FILL, onClick = { onSave(text) })
                KitStoreQuick("Cancel", KitStoreRow.RULE, onClick = onCancel)
            }
        }
    }
}
