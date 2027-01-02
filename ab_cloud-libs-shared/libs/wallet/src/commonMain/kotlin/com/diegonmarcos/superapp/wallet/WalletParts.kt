package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.vcard.VCardActions

// #2528 the few shapes every tab of the redesign is made of. Public: Cloud Me's Scroll pages (#2529) draw the same ones.

internal val Accent = Color(0xFFE50914)
internal val Surface = Color(0xFF1C1C24)
internal val Faint = Color(0xFF999999)
internal val Ok = Color(0xFF4ADE80)
internal val Warn = Color(0xFFFBBF24)

/** The line a copy, save or share answers with. */
val LocalWalletSay = staticCompositionLocalOf<(String?) -> Unit> { {} }

@Composable
fun WalletChip(label: String, active: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 11.sp,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (active) Accent else Color(0xFF262633)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
fun Hero(modifier: Modifier = Modifier, brush: Brush? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).clip(shape)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(Color(0xFF181820)).border(1.dp, Color(0xFF333333), shape))
            .padding(12.dp),
        content = content,
    )
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = Faint) {
    Text(text, color = color, fontSize = 11.sp, modifier = modifier.padding(vertical = 3.dp))
}

@Composable
fun GroupTitle(text: String) {
    Text(text.uppercase(), color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp))
}

/** #2529 true where a table's values are masked: one row at a time is revealed by a tap, Copy takes the value as it is. */
internal val LocalWalletMasked = staticCompositionLocalOf { false }

/** The collapsed "Show details" bar and its table: one field a row, each with its own Copy, then Copy all. */
@Composable
fun DetailsBar(id: String, rows: List<DetailRow>, actions: VCardActions, opened: Boolean = false) {
    val say = LocalWalletSay.current
    var open by rememberSaveable(id) { mutableStateOf(opened) }
    val masked = LocalWalletMasked.current
    var revealed by remember(id) { mutableStateOf(-1) }
    Text(
        if (open) "Hide details ▴" else "Show details ▾", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF262633)).clickable { open = !open }
            .padding(9.dp).testTag("details:$id"),
    )
    if (!open) return
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { i, row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.label, color = Faint, fontSize = 12.sp, modifier = Modifier.width(110.dp).padding(end = 6.dp))
                Text(
                    if (masked && revealed != i) "••••••" else row.value, color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.weight(1f).clickable(enabled = masked) { revealed = if (revealed == i) -1 else i }.testTag("value:$id:$i"),
                )
                WalletChip("Copy") { say(actions.copy(row.label, row.value)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            WalletChip("Copy all") { say(actions.copy("all fields", copyAll(rows))) }
        }
    }
}
