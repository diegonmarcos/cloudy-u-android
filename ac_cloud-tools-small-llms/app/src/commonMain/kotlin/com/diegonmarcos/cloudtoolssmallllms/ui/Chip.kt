package com.diegonmarcos.cloudtoolssmallllms.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag

/** A small rounded chip: the data-dense control every page uses (task, model, cost, choices). */
@Composable
fun Chip(text: String, selected: Boolean = false, icon: ImageVector? = null, tag: String? = null, onClick: (() -> Unit)? = null) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    var m = Modifier.height(ToolsMetrics.chipHeight).clip(RoundedCornerShape(ToolsMetrics.corner)).background(bg)
        .border(ToolsMetrics.hairline, if (selected) Color.Transparent else MaterialTheme.colorScheme.outline, RoundedCornerShape(ToolsMetrics.corner))
    if (onClick != null) m = m.clickable(onClick = onClick)
    if (tag != null) m = m.testTag(tag)
    Row(m.padding(horizontal = ToolsMetrics.gap), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(ToolsMetrics.icon))
            Spacer(Modifier.width(ToolsMetrics.small))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1)
    }
}
