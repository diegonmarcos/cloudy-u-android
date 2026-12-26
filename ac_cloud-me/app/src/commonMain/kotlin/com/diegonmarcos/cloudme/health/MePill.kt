package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors

@Composable
internal fun Pill(text: String, selected: Boolean = false, color: Color? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val bg = if (selected) (color ?: MeColors.primary) else MeColors.surfaceHigh
    Text(
        text, color = if (selected) MeColors.onPrimary else MeColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = modifier.padding(end = 8.dp, top = 8.dp).clip(shape).background(bg).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
