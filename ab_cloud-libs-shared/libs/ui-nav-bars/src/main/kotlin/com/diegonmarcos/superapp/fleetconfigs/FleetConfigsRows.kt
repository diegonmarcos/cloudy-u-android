package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.diegonmarcos.superapp.themebg.ThemeColors

/**
 * #1415 the public building blocks of Configs v2 for an app's OWN Configs pages (Cloud Dialer's SIM, Status, Usage):
 * the same card, row and table General and About draw, sized so nothing runs off the screen. Every text cell has a
 * weight and wraps (a label never wider than [LABEL_WEIGHT] of the row; a long value wraps under itself), so a row is
 * never wider than the card whatever the device returns.
 */
public object ConfigsRowSpec {
    public const val LABEL_WEIGHT: Float = 0.42f
    public const val VALUE_WEIGHT: Float = 0.58f
}

/** A Configs card: title with an icon, then [body]. */
@Composable
public fun ConfigsCard(
    title: String, c: ThemeColors, modifier: Modifier = Modifier, icon: ImageVector = Icons.Filled.Tune,
    body: @Composable ColumnScope.() -> Unit,
) {
    SectionCard(title, icon, c, modifier, body = body)
}

/** One label / value row. Both cells wrap; [onClick] makes the row a button (e.g. tap to reveal a masked id). */
@Composable
public fun ConfigsRow(label: String, value: String, c: ThemeColors, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }.padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, Modifier.weight(ConfigsRowSpec.LABEL_WEIGHT), color = c.inkDim, fontSize = 13.sp)
        Text(
            value.ifEmpty { "–" }, Modifier.weight(ConfigsRowSpec.VALUE_WEIGHT), color = c.ink, fontSize = 13.sp,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.End, softWrap = true,
        )
    }
}

/** A small heading inside a card (a period of the Usage table, a group of Status rows). */
@Composable
public fun ConfigsSubheading(text: String, c: ThemeColors) {
    Text(text, Modifier.padding(top = 6.dp), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

/** #2038 one action of a table row's detail (Refresh one, Clear one, Open, ...): [tag] is its test tag. */
public data class ConfigsRowAction(val label: String, val tag: String, val onClick: () -> Unit)

/** #2038 the test tags of a tappable [ConfigsTable] row and of the detail it opens. */
public object ConfigsTableTags {
    public fun row(index: Int): String = "configs-table-row-$index"
    public fun detail(rowTag: String): String = "$rowTag-detail"
}

/**
 * A table: a header row, then [rows]. Every column has an equal weight, each cell is one line with an ellipsis, numbers
 * align to the end; a table fits its card's width on any screen (the label column wraps instead).
 *
 * #2038 optional, add-only: with [rowActions] a row whose list is not empty is tappable (a › at its end); a tap opens its
 * detail under it (every column as label / value, untruncated, then the actions), a second tap closes it. One row is open
 * at a time, remembered by its first cell so a re-sorted table keeps the same row open. Without [rowActions] (every
 * existing caller) the table is drawn exactly as before.
 */
@Composable
public fun ConfigsTable(
    header: List<String>, rows: List<List<String>>, c: ThemeColors, modifier: Modifier = Modifier,
    rowActions: ((Int) -> List<ConfigsRowAction>)? = null,
    rowTag: (Int) -> String = { ConfigsTableTags.row(it) },
) {
    val shape = RoundedCornerShape(10.dp)
    var open by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().clip(shape).border(1.dp, c.islandBorder, shape)) {
        val marked = rowActions != null
        TableLine(header, c, head = true, mark = if (marked) "" else null)
        rows.forEachIndexed { i, cells ->
            val actions = rowActions?.invoke(i).orEmpty()
            if (actions.isEmpty()) TableLine(cells, c, head = false, mark = if (marked) "" else null)
            else {
                val key = cells.firstOrNull().orEmpty()
                val shown = open == key
                val tag = rowTag(i)
                TableLine(cells, c, head = false, mark = if (shown) "▾" else "›",
                    modifier = Modifier.testTag(tag).clickable(role = Role.Button) { open = if (shown) null else key })
                if (shown) ConfigsRowDetail(header, cells, actions, c, Modifier.testTag(ConfigsTableTags.detail(tag)))
            }
        }
    }
}

/** #2038 a table row's detail: every column as a label / value row (nothing truncated), then the row's actions. */
@Composable
public fun ConfigsRowDetail(header: List<String>, cells: List<String>, actions: List<ConfigsRowAction>, c: ThemeColors, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(c.tabStrip).padding(horizontal = 8.dp, vertical = 4.dp)) {
        cells.forEachIndexed { i, v -> ConfigsRow(header.getOrElse(i) { "" }, v, c) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            actions.forEach { a ->
                Text(a.label, Modifier.testTag(a.tag).clickable(role = Role.Button, onClick = a.onClick).padding(horizontal = 10.dp, vertical = 8.dp),
                    color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TableLine(cells: List<String>, c: ThemeColors, head: Boolean, mark: String? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().let { if (head) it.background(c.tabStrip) else it }.padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        cells.forEachIndexed { i, cell ->
            Text(
                cell, Modifier.weight(if (i == 0) 1.4f else 1f),
                color = if (head) c.inkDim else c.ink, fontSize = 12.sp,
                fontWeight = if (head) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                maxLines = if (i == 0) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // #2038 a tappable table keeps one narrow column for the row's › (blank on the header and on rows with no actions)
        if (mark != null) Text(mark, Modifier.width(10.dp), color = c.accent, fontSize = 12.sp, textAlign = TextAlign.End, maxLines = 1)
    }
}
