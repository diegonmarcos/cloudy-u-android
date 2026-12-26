package com.diegonmarcos.capitalfinterm.ui.fin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** A chip (spec 1.4, #1722 a terminal tab): square, a rule outline; selected = the amber fill with black ink. */
@Composable
fun FinChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalFinPalette.current
    val shape = RoundedCornerShape(FinDim.chipRadius)
    Box(
        modifier.height(FinDim.chip).clip(shape).background(if (selected) p.accent else Color.Transparent)
            .border(1.dp, if (selected) p.accent else p.hairline, shape).clickable(onClick = onClick).padding(horizontal = 10.dp).testTag("fin:chip:$text"),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) p.canvas else p.text2, style = FinType.label) }
}
