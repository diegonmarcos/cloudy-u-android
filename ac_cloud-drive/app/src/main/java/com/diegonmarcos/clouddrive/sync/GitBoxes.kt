package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.cloudlib.gitui.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.Pill

/** #2521 a declared colour "#rrggbb"; grey when it cannot be read. */
internal fun boxColor(hex: String): Color = hex.removePrefix("#").toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: Color.Gray

/** #2521 one colour-coded box: its header folds it. */
@Composable
internal fun GitBox(decl: GitBlocks.Box, open: Boolean, note: String, onToggle: () -> Unit, onNote: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val ink = Color.Black
    val shape = RoundedCornerShape(DriveMetrics.pad)
    Column(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.tight).border(DriveMetrics.hairline, boxColor(decl.color), shape).clip(shape).testTag("git_box_" + decl.id)) {
        Row(Modifier.fillMaxWidth().background(boxColor(decl.color)).clickable(onClick = onToggle).padding(horizontal = DriveMetrics.pad, vertical = DriveMetrics.gap).testTag("git_box_head_" + decl.id)) {
            Text(decl.mark + " " + decl.title + if (open) " ▾" else " ▸", Modifier.weight(1f), color = ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            Text(note, if (onNote != null) Modifier.clickable(onClick = onNote).testTag("git_box_note_" + decl.id) else Modifier, color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (open) content()
    }
}

/** One table line of a box: a colour dot, the name, what it is, the count at the end. [on] tints it, [dim] greys it. */
@Composable
internal fun GitBoxRow(tag: String, name: String, value: String = "", count: String = "", on: Boolean = false, dim: Boolean = false, dot: String = "", onClick: (() -> Unit)? = null) {
    val ink = MaterialTheme.colorScheme.onSurface.let { if (dim) it.copy(alpha = 0.4f) else it }
    Row(
        Modifier.fillMaxWidth().let { if (on) it.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) else it }
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = DriveMetrics.pad, vertical = DriveMetrics.gap).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gap),
    ) {
        if (dot.isNotBlank()) Box(Modifier.size(DriveMetrics.gapWide).background(boxColor(dot)))
        Text(name, color = ink, style = MaterialTheme.typography.labelMedium)
        Text(value, Modifier.weight(1f), color = ink.copy(alpha = 0.65f), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(count, color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

/** A value with its choices: the text is a button, each choice carries its label. */
@Composable
internal fun GitPick(tag: String, shown: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text("$shown ▾", Modifier.clickable { open = true }.padding(DriveMetrics.gap).testTag(tag), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (id, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(id) }, modifier = Modifier.testTag(tag + "_" + id)) }
        }
    }
}

/** #2521 View Mode: how the list is laid out (never which rows). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GitViewBox(
    decl: GitBlocks.Decl, groupBy: String, onGroupBy: (String) -> Unit, sortColumn: RepoColumn, ascending: Boolean, onSort: (RepoColumn, Boolean) -> Unit,
    density: String, onDensity: (String) -> Unit, hidden: Set<RepoColumn>, onColumn: (RepoColumn) -> Unit, onExpandAll: () -> Unit, onCollapseAll: () -> Unit,
) {
    val names = RepoTable.COLUMNS.map { it to stringResource(columnLabelRes(it)) }
    Column(Modifier.padding(horizontal = DriveMetrics.pad, vertical = DriveMetrics.gap)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gap)) {
            Text(decl.label("group_by"), style = MaterialTheme.typography.labelSmall)
            decl.groupBy.forEach { g -> FilterChip(selected = groupBy == g.id, onClick = { onGroupBy(g.id) }, label = { Text(g.label, style = MaterialTheme.typography.labelSmall) }, modifier = Modifier.testTag("git_group_" + g.id)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
            GitPick("git_view_sort", decl.label("sort") + " " + names.first { it.first == sortColumn }.second + if (ascending) " ▲" else " ▼", names.map { it.first.name to it.second }) { id ->
                val c = RepoColumn.valueOf(id); onSort(c, if (c == sortColumn) !ascending else true)
            }
            GitPick("git_view_density", decl.label("density") + " " + decl.densities.firstOrNull { it.id == density }?.label.orEmpty(), decl.densities.map { it.id to it.label }, onDensity)
            GitPick("git_view_columns", decl.label("columns") + " " + (names.size - hidden.size), names.filter { it.first != RepoColumn.STATUS && it.first != RepoColumn.NAME }.map { (c, n) -> c.name to (if (c in hidden) "☐ " else "☑ ") + n }) { onColumn(RepoColumn.valueOf(it)) }
            Pill(decl.label("expand_all"), onExpandAll, modifier = Modifier.testTag("git_view_expand"))
            Pill(decl.label("collapse_all"), onCollapseAll, modifier = Modifier.testTag("git_view_collapse"))
        }
    }
}

/** #2521 the login status bar of the chosen account (one line per account under All accounts); red when signed out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GitLoginBar(logins: List<GitBlocks.Login>, onSignIn: (String) -> Unit, onTest: (String) -> Unit, onSwitch: (String) -> Unit, onSignOut: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.tight).testTag("git_login_bar")) {
        logins.forEach { l ->
            val out = l.needsLogin && !l.signedIn
            FlowRow(
                Modifier.fillMaxWidth().background(if (out) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant).padding(DriveMetrics.gap).testTag("git_login_" + l.account),
                horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide),
            ) {
                Text("● " + GitBlocks.loginLine(l), style = MaterialTheme.typography.labelSmall)
                @Composable fun link(label: String, tag: String, go: (String) -> Unit) = Text(label, Modifier.clickable { go(l.account) }.testTag("git_login_${tag}_" + l.account), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (l.needsLogin) {
                    if (out) link("Sign in", "signin", onSignIn)
                    link("Test", "test", onTest)
                    if (!out) { link("Switch", "switch", onSwitch); link("Sign out", "signout", onSignOut) }
                }
            }
        }
    }
}
