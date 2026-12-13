package com.diegonmarcos.superapp.ops.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #2105 THE shared data table of the operations consoles: a search field, sortable column heads (tap = sort, tap again = reverse),
 * a share-of-total bar behind each row and, when [drill] is given, rows that expand in place into their drill-down. Palette tokens and
 * the kit type ramp only (no monospace, no colour literal). The sort and filter are [OpsTableModel], pure and tested on the JVM.
 */
data class OpsColumn(val id: String, val label: String, val numeric: Boolean = true, val weight: Float = 1f)

/** One row: its [key] (stable id for the drill-down), the [name] cell, the numeric [values] by column id and its [share] of the total (0..100). */
data class OpsRow(val key: String, val name: String, val values: Map<String, Double?>, val share: Double, val lead: String = "", val note: String = "")

object OpsTableModel {
    /** Rows whose name (or note) contains [query], case-insensitively; blank = all. */
    fun filter(rows: List<OpsRow>, query: String): List<OpsRow> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) rows else rows.filter { it.name.lowercase().contains(q) || it.note.lowercase().contains(q) }
    }

    /** Rows sorted by column [by] ("name" = the name cell); nulls last whatever the direction. */
    fun sort(rows: List<OpsRow>, by: String, descending: Boolean): List<OpsRow> {
        if (by == "name") return if (descending) rows.sortedByDescending { it.name.lowercase() } else rows.sortedBy { it.name.lowercase() }
        val (has, none) = rows.partition { it.values[by] != null }
        val sorted = if (descending) has.sortedByDescending { it.values[by]!! } else has.sortedBy { it.values[by]!! }
        return sorted + none
    }
}

@Composable
fun OpsDataTable(
    rows: List<OpsRow>,
    columns: List<OpsColumn>,
    modifier: Modifier = Modifier,
    nameLabel: String = "Name",
    searchHint: String = "Search",
    emptyText: String = "No rows",
    format: (String, Double?) -> String = { _, v -> if (v == null) "–" else opsCompact(v) },
    drill: (@Composable (OpsRow) -> Unit)? = null,
    tag: String = "ops_table",
    initialSort: String = columns.firstOrNull()?.id ?: "name",
) {
    val p = LocalKitPalette.current
    var query by rememberSaveable(tag) { mutableStateOf("") }
    var sortBy by rememberSaveable(tag) { mutableStateOf(initialSort) }
    var desc by rememberSaveable(tag) { mutableStateOf(true) }
    var open by rememberSaveable(tag) { mutableStateOf("") }
    Column(modifier.fillMaxWidth().testTag(tag)) {
        if (rows.size > 6) KitSearchBar(query, { query = it }, {}, Modifier.padding(bottom = 4.dp).testTag("$tag:search"), placeholder = searchHint)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            @Composable
            fun head(id: String, label: String, w: Float) = Text(
                label + if (sortBy == id) (if (desc) " ▼" else " ▲") else "",
                color = if (sortBy == id) p.accent else p.textSecondary, fontSize = KitDensity.caption, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(w).clickable { if (sortBy == id) desc = !desc else { sortBy = id; desc = id != "name" } }.testTag("$tag:sort:$id"),
            )
            head("name", nameLabel, 3f)
            columns.forEach { head(it.id, it.label, it.weight) }
        }
        val shown = OpsTableModel.sort(OpsTableModel.filter(rows, query), sortBy, desc)
        if (shown.isEmpty()) Text(emptyText, color = p.textSecondary, fontSize = KitDensity.body, modifier = Modifier.padding(vertical = 4.dp))
        val top = shown.maxOfOrNull { it.share }?.takeIf { it > 0 } ?: 1.0
        shown.forEach { r ->
            val isOpen = drill != null && open == r.key
            Column(Modifier.fillMaxWidth().testTag("$tag:row:${r.key}")) {
                Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(4.dp)).let { m -> if (drill != null) m.clickable { open = if (isOpen) "" else r.key } else m }) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((r.share / top).toFloat().coerceIn(0.005f, 1f)).background(p.accent.copy(alpha = if (isOpen) 0.32f else 0.18f)))
                    Row(Modifier.fillMaxWidth().align(Alignment.CenterStart).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((if (drill != null) (if (isOpen) "▾ " else "▸ ") else "") + (if (r.lead.isNotBlank()) r.lead + "  " else "") + r.name,
                            color = p.textPrimary, fontSize = KitDensity.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(3f))
                        columns.forEach { c ->
                            Text(format(c.id, r.values[c.id]), color = if (c.id == columns.first().id) p.textPrimary else p.textSecondary, fontSize = KitDensity.body,
                                maxLines = 1, modifier = Modifier.weight(c.weight))
                        }
                    }
                }
                if (r.note.isNotBlank()) Text(r.note, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 8.dp))
                if (isOpen) Column(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 6.dp).testTag("$tag:drill:${r.key}")) { drill!!(r) }
            }
        }
    }
}
