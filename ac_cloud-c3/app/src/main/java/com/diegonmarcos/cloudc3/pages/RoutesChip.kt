package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** #2207 stage B: the filter chip, moved unchanged out of RoutesTable.kt (an Android screen) so the shared pages that draw it compile on the wasm page. */
@Composable
internal fun Chip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary.copy(alpha = 0.22f) else c.surfaceVariant.copy(alpha = 0.5f))
            .border(BorderStroke(1.dp, if (selected) c.primary else c.outline.copy(alpha = 0.4f)), RoundedCornerShape(12.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .testTag(tag).semantics { this.selected = selected; contentDescription = label },
    ) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = if (selected) c.primary else c.onSurface,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
