package com.diegonmarcos.superapp.appstore

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

// The phone's half of [LibsTable]: its callers hold the baked file as org.json, and the table draws with the Store's row parts.

private fun JSONObject.shared(): JsonObject = jsonDocument(toString()) ?: JsonObject(emptyMap())

internal fun LibsTable.parse(root: JSONObject, ml: Boolean): List<LibsTable.Row> = parse(root.shared(), ml)

internal fun LibsTable.groups(root: JSONObject, rows: List<LibsTable.Row>, filter: Int): List<LibsTable.Group> = groups(root.shared(), rows, filter)

/** The table. [group] draws one category's header and its content (the page's collapsible group header). */
@Composable
internal fun LibsTable.Page(root: JSONObject, ml: Boolean, group: @Composable (key: String, title: String, count: Int, content: @Composable () -> Unit) -> Unit) {
    val rows = remember(root, ml) { LibsTable.parse(root, ml) }
    if (rows.isEmpty()) return
    var filter by remember { mutableIntStateOf(0) }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    StoreRow.Summary(LibsTable.summary(rows), tag = "store-libs-summary")
    StoreRow.Filters(LibsTable.FILTERS, filter, { if (filter != it) filter = it }, tags = LibsTable.FILTER_TAGS)
    val groups = LibsTable.groups(root, rows, filter)
    if (groups.isEmpty()) StoreCaption("Nothing in this filter.")
    for (g in groups) group("lib_group_${if (ml) "ml" else "shared"}_${g.id}", g.label, g.rows.size) {
        for (r in g.rows) {
            val isOpen = open[r.id] == true
            StoreRow.Item(r.id, isOpen, { open[r.id] = !isOpen }, tag = "store-lib:${r.id}",
                dot = if (r.ships == "apk") "▣" else "·", meta = r.meta, headTag = "store-lib-head:${r.id}",
                detail = { for (l in LibsTable.detail(r)) StoreRow.Line(l, Modifier) })
        }
    }
}
