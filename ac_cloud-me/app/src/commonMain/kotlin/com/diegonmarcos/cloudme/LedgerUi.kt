package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The ledger pages' card and lines, drawn as the Health pages draw theirs (libs:health TrackerCard, health/HealthUi.kt), on both targets.

@Composable
internal fun LCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth().padding(top = 12.dp).clip(shape).background(MeColors.surface).border(1.dp, MeColors.outline, shape).padding(14.dp)) { content() }
}

@Composable internal fun LHead(text: String) = Text(text, color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)

@Composable internal fun LText(text: String, modifier: Modifier = Modifier) =
    Text(text, color = MeColors.textDim, fontSize = 13.sp, lineHeight = 19.sp, modifier = modifier.padding(top = 4.dp))

@Composable internal fun LRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(label, color = MeColors.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = MeColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
