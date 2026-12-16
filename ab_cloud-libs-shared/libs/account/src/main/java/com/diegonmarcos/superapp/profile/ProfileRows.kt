package com.diegonmarcos.superapp.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.uikit.kitStateColor

/**
 * #2153 the one row of the three Profile tabs (Connect, Repos, Sync): a status dot, the name (with a small tag: primary, fallback, pendrive), the live
 * status line, ONE action button and a chevron that opens the row's detail view. [onOpen] null = no chevron; [action] null = no button.
 * The dot is [state]'s colour (the same ok / warn / bad tokens as every state pill), so a row never invents a state of its own.
 */
@Composable
fun ProfileRow(
    title: String,
    line: String,
    state: KitState,
    tag: String,
    modifier: Modifier = Modifier,
    label: String = "",
    action: String? = null,
    actionEnabled: Boolean = true,
    onAction: () -> Unit = {},
    onOpen: (() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    Row(
        modifier.fillMaxWidth().testTag(tag).then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(kitStateColor(state)).testTag("$tag:dot"))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (label.isNotBlank()) Text(label, color = p.textSecondary, fontSize = 10.sp,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(p.surfaceSelected).padding(horizontal = 6.dp, vertical = 1.dp).testTag("$tag:tag"))
            }
            if (line.isNotBlank()) Text(line, color = p.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("$tag:line"))
        }
        if (action != null) FilledTonalButton(onClick = onAction, enabled = actionEnabled, modifier = Modifier.testTag("$tag:action"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) { Text(action, fontSize = 12.sp, maxLines = 1) }
        if (onOpen != null) Text("›", color = p.textSecondary, fontSize = 20.sp, modifier = Modifier.testTag("$tag:open"))
    }
}

/** A titled card of [ProfileRow]s (the "Providers", "Can be synced to this phone" and "Details" groups of the tabs). */
@Composable
fun ProfileGroup(title: String, tag: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().testTag(tag)) {
        Text(title.uppercase(), color = p.textSecondary, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp))
        KitCard { content() }
    }
}
