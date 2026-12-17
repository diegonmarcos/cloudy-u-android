package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.uikit.kitStateColor

/**
 * #2172 the dense building blocks of the three Profile pages (Connect, Repos, Sync). One row is ONE line: a 7dp status dot, the name, the live line after it on the same line
 * (cut with an ellipsis, never wrapped), a small text action and a chevron; a group is a one-line header with its count and a fold arrow. No card padding, no filled pill.
 * Same test tags as the lib's ProfileRow (`tag`, `tag:dot`, `tag:line`, `tag:action`, `tag:open`) so every earlier test and the field parity keep reading the same row.
 */
@Composable
fun DenseRow(
    title: String, line: String, state: KitState, tag: String, modifier: Modifier = Modifier, label: String = "",
    action: String? = null, actionEnabled: Boolean = true, onAction: () -> Unit = {}, onOpen: (() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    Row(
        modifier.fillMaxWidth().testTag(tag).then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(horizontal = 2.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(kitStateColor(state)).testTag("$tag:dot"))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (label.isNotBlank()) Text(label, color = p.textSecondary, fontSize = 9.sp,
                    modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(6.dp)).background(p.surfaceSelected).padding(horizontal = 4.dp).testTag("$tag:tag"))
            }
            if (line.isNotBlank()) Text(line, color = p.textSecondary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("$tag:line"))
        }
        if (action != null) Text(action, color = if (actionEnabled) p.accent else p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).then(if (actionEnabled) Modifier.clickable(onClick = onAction) else Modifier).padding(horizontal = 6.dp, vertical = 4.dp).testTag("$tag:action"))
        if (onOpen != null) Text("›", color = p.textSecondary, fontSize = 15.sp, modifier = Modifier.testTag("$tag:open"))
    }
}

/** A group: a one-line header (title, count, fold arrow) over its rows. [open] null = not foldable; the caller owns the open state. */
@Composable
fun DenseHeader(title: String, count: Int?, tag: String, open: Boolean? = null, onToggle: () -> Unit = {}, modifier: Modifier = Modifier) {
    val p = LocalKitPalette.current
    Row(
        modifier.fillMaxWidth().testTag(tag).background(p.surface).then(if (open != null) Modifier.clickable(onClick = onToggle) else Modifier).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (open != null) Text(if (open) "▾" else "▸", color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("$tag:fold"))
        Text(title.uppercase(), color = p.textSecondary, fontSize = 11.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = p.textPrimary, fontSize = 11.sp, modifier = Modifier.testTag("$tag:count"))
    }
}

/** A titled, non-foldable group of dense rows (the Connect and Sync lists). */
@Composable
fun DenseGroup(title: String, tag: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().testTag(tag).padding(top = 6.dp)) {
        DenseHeader(title, null, "$tag:head")
        content()
    }
}

/** One small text button of a toolbar. */
@Composable
fun DenseButton(label: String, tag: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    Text(label, color = if (enabled) p.textPrimary else p.textSecondary, fontSize = 11.sp, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(p.surfaceSelected).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp).testTag(tag))
}

/** The toolbar of a page: its actions as one scrolling line of small buttons (the same [KitAction]s and tags the lib's action bar drew), then [extra] (menus). */
@Composable
fun DenseActions(actions: List<KitAction>, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        actions.forEach { a -> DenseButton(a.label, a.tag, a.enabled, onClick = a.onClick) }
        extra()
    }
}

/**
 * The views that used to sit in the "Details" card of a tab, as toolbar buttons: one button per declared `group`; a group of one opens its view, a group of several opens a menu
 * with one item per view. Nothing is dropped: the same ids open the same detail views, with the same test tags (`me:<tab>:group:<group>`, `me:<tab>:detail:<id>`).
 */
@Composable
fun DetailMenus(details: List<Sections.Detail>, tab: String, open: (String) -> Unit) {
    details.groupBy { it.group.ifBlank { "More" } }.forEach { (group, rows) ->
        if (rows.size == 1) DenseButton(group, "me:$tab:detail:" + rows[0].id) { open(rows[0].id) }
        else {
            var shown by remember { mutableStateOf(false) }
            Box {
                DenseButton("$group ▾", "me:$tab:group:$group") { shown = true }
                DropdownMenu(expanded = shown, onDismissRequest = { shown = false }) {
                    rows.forEach { d -> DropdownMenuItem(text = { Text(d.label, fontSize = 12.sp) }, onClick = { shown = false; open(d.id) }, modifier = Modifier.testTag("me:$tab:detail:" + d.id)) }
                }
            }
        }
    }
}
