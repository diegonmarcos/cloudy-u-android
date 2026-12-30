package com.diegonmarcos.cloudme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uiicons.UiIcons
import com.diegonmarcos.superapp.uikit.KitTonalButton

object RepoTreeTags {
    const val LIST = "me:repotree:list"
    const val EXPAND_ALL = "me:repotree:expand_all"
    const val COLLAPSE_ALL = "me:repotree:collapse_all"
    const val FULL = "me:repotree:full"
    const val CLOSE = "me:repotree:close"
    const val EMPTY = "me:repotree:empty"
    fun row(code: String) = "me:repotree:row:$code"
}

/**
 * The repository tree on both targets: containers collapse and expand at every level, Expand all / Collapse all act on what this screen
 * shows, and the open set is persisted by the host ([load], [save]) so the tree reopens as it was left.
 */
@Composable
internal fun RepoTreeView(
    roots: List<RepoNode>, load: () -> Set<String>, save: (Set<String>) -> Unit, onOpen: (RepoLeaf) -> Unit,
    modifier: Modifier = Modifier, listState: LazyListState = rememberLazyListState(),
) {
    val model = remember { RepoTreeModel(load()) }
    // The model is plain; this counter is what recomposes the list after a toggle.
    var version by remember { mutableStateOf(0) }
    val change: (RepoTreeModel.() -> Unit) -> Unit = { f -> model.f(); save(model.expanded); version++ }
    val rows = remember(roots, version) { model.rows(roots) }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KitTonalButton(onClick = { change { expandAll(roots) } }, modifier = Modifier.testTag(RepoTreeTags.EXPAND_ALL)) {
                Text(fleetString("repo_tree_expand_all"))
            }
            KitTonalButton(onClick = { change { collapseAll(roots) } }, modifier = Modifier.testTag(RepoTreeTags.COLLAPSE_ALL)) {
                Text(fleetString("repo_tree_collapse_all"))
            }
        }
        if (rows.isEmpty()) {
            Text(fleetString("repo_tree_empty"), Modifier.padding(16.dp).testTag(RepoTreeTags.EMPTY))
            return@Column
        }
        // Bottom clearance: the extra pad keeps the last leaf clear of the island's shadow and the gesture bar.
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag(RepoTreeTags.LIST), state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
            items(rows) { row ->
                RepoTreeRow(row, onClick = {
                    val leaf = row.node.repo
                    if (leaf == null) change { toggle(row.node.code) } else onOpen(leaf)
                })
            }
        }
    }
}

@Composable
private fun RepoTreeRow(row: RepoRow, onClick: () -> Unit) {
    val n = row.node
    val leaf = n.repo
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(RepoTreeTags.row(n.code))
            .padding(start = (12 + row.depth * 18).dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            if (n.isContainer) Text(if (row.open) "▾" else "▸", color = dim)
        }
        if (leaf != null) Icon(UiIcons.painter("code"), null, Modifier.size(18.dp), tint = dim)
        else if (n.icon.isNotBlank()) Text(n.icon, fontSize = 16.sp)
        else Icon(UiIcons.painter("account_tree"), null, Modifier.size(18.dp), tint = dim)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(n.label, color = ink, fontWeight = if (leaf == null) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(n.code, n.description).filter { it.isNotBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, color = dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (leaf != null) Icon(
            UiIcons.painter(if (leaf.private) "lock" else "public"),
            fleetString(if (leaf.private) "repo_tree_private" else "repo_tree_public"),
            Modifier.size(16.dp), tint = dim,
        )
    }
}
