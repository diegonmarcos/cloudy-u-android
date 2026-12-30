package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** Test tags of Stores > Deploys (#2459, #2464, #2466). */
object DeploysTags {
    const val ROOT = "deploys_page"
    const val TITLE = "deploys_title"
    const val ASOF = "deploys_asof"
    const val REFRESH = "deploys_refresh"
    const val SEARCH = "deploys_search"
    const val LIST = "deploys_list"
    const val NOTE = "deploys_note"
    fun view(id: String) = "deploys_view_$id"
    fun chip(id: String) = "deploys_chip_${id.ifEmpty { "all" }}"
    fun host(id: String) = "deploys_vm_${id.ifEmpty { "all" }}"
    fun export(id: String) = "deploys_export_$id"
    fun row(key: String) = "deploys_row_$key"
    fun head(id: String) = "deploys_head_$id"
    fun cell(key: String, col: String) = "deploys_cell_${key}_$col"
    fun mode(id: String) = "deploys_mode_$id"
    fun present(id: String) = "deploys_present_$id"
    fun metric(id: String) = "deploys_metric_$id"
    fun depth(levels: Int) = "deploys_depth_$levels"
    const val MAP = "deploys_map"
    const val MAP_UP = "deploys_map_up"
    const val MAP_TOTAL = "deploys_map_total"
    fun crumb(i: Int) = "deploys_crumb_$i"
    fun block(path: String) = "deploys_block_$path"
    fun legend(path: String) = "deploys_legend_$path"
}

/** An export the platform hands on: a share sheet on the phone, a download on the web. */
data class DeploysExport(val fileName: String, val mime: String, val text: String)

/** Everything one of the two pages draws. [items] are built by [DeploysModel.items]; [note] = what could not be read. */
data class DeploysUi(
    val page: DeploysModel.Page, val items: List<DeploysModel.Item>, val summary: List<Pair<String, String>>, val asOf: String, val source: String, val commit: String,
    val busy: Boolean = false, val note: String = "",
    /** #2464 null = the containers page; else the webapps shelf the page draws. */
    val shelf: DeployWebapps.Shelf? = null,
)

@Composable
private fun ink(t: StoresBoard.Tone): Color {
    val p = LocalKitPalette.current
    return when (t) { StoresBoard.Tone.BAD -> p.bad; StoresBoard.Tone.WARN -> p.warn; StoresBoard.Tone.OK -> p.ok; StoresBoard.Tone.NONE -> p.textSecondary }
}

@Composable
fun DeployChip(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(
        label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight, bottom = KitStoreRow.tight).clip(shape).background(if (on) p.accent else p.surface)
            .border(1.dp, p.hairline, shape).clickable(onClick = onClick).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag),
    )
}

private val NAME_WIDTH = 140.dp

@Composable
private fun TableRow(item: DeploysModel.Item, cols: List<DeploysModel.Col>, side: ScrollState, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val drift = "drift" in item.flags
    Column(Modifier.fillMaxWidth().then(if (drift) Modifier.background(p.bad.copy(alpha = 0.14f)) else Modifier).clickable(onClick = onClick).testTag(DeploysTags.row(item.key))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(ink(item.tone)))
            Text(item.name, color = p.textPrimary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = KitStoreRow.tight).width(NAME_WIDTH))
            Row(Modifier.weight(1f).horizontalScroll(side)) {
                cols.forEach { c ->
                    val cell = item.cells[c.id]
                    Text(cell?.text.orEmpty(), color = if (cell == null) p.textSecondary else if (cell.tone == StoresBoard.Tone.NONE) p.textPrimary else ink(cell.tone),
                        fontSize = KitStoreRow.caption, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(c.width.dp).padding(end = KitStoreRow.tight).testTag(DeploysTags.cell(item.key, c.id)))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
    }
}

/**
 * The page: title and as-of line, the Per Category | Per Host switch, state and VM chips, export, search, the summary cards, then the table (the name column
 * stays, the other columns scroll sideways together). A tap on a row opens its detail.
 */
@Composable
fun DeploysScreen(
    ui: DeploysUi,
    view: String,
    onView: (String) -> Unit,
    onRefresh: () -> Unit,
    hostNote: (String) -> String,
    onExport: (DeploysExport) -> Unit,
    onLine: (String) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    detailSections: (DeploysModel.Item) -> List<StoresBoard.Section> = { emptyList() },
    detailExtra: @Composable (StoresBoard.Row) -> Unit = {},
    detailHost: StoresDetailHost = { onDismiss, content -> StoresSheet(onDismiss, content) },
) {
    val p = LocalKitPalette.current
    val clipboard = LocalClipboardManager.current
    var chip by remember(ui.page) { mutableStateOf("") }
    // #2466 Table | Map is remembered with the view ("category|map"), per page
    val grouping = view.substringBefore('|')
    val isMap = ui.shelf == null && view.substringAfter('|', "table") == "map"
    var metric by remember(ui.page) { mutableStateOf(DeployMapModel.Metric.DISK) }
    var zoom by remember(ui.page, grouping) { mutableStateOf(listOf<String>()) }
    var levels by remember(ui.page) { mutableStateOf(DeployMapModel.ALL) }
    var host by remember(ui.page) { mutableStateOf("") }
    var query by remember(ui.page) { mutableStateOf("") }
    var open by remember(ui.page) { mutableStateOf<String?>(null) }
    var copied by remember(ui.page) { mutableStateOf("") }
    val side = rememberScrollState()
    val shown = DeploysModel.filter(ui.items, chip, host, query)
    val lines = DeploysModel.lines(shown, grouping, hostNote)
    val cols = DeploysModel.columns(ui.page, DeploysModel.urlCount(ui.items))
    val chips = if (ui.shelf == null) DeploysModel.chips(ui.page) else DeployWebapps.chips(ui.page)
    val root = if (isMap) DeployMapModel.tree(shown, grouping, metric) else null
    val hosts = ui.items.map { it.host }.filter { it.isNotBlank() }.distinct()
    val containers = ui.items.count { it.kind == DeploysModel.Kind.CONTAINER }
    val vms = ui.items.count { it.kind == DeploysModel.Kind.FLAKES }

    fun export(id: String) {
        val all = DeploysModel.ordered(DeploysModel.lines(ui.items, grouping, hostNote))
        val name = "c3-${ui.page.id}" + (ui.shelf?.let { "-${it.id}" } ?: "")
        if (root != null) {
            // #2466 the Map exports its legend rows: of the whole set for the files and Copy all, of the block on screen for Copy view
            val whole = listOf(DeployMapModel.tree(ui.items, grouping, metric))
            val path = DeployMapModel.walk(root, zoom)
            when (id) {
                "md" -> onExport(DeploysExport("$name-map-${metric.id}.md", "text/markdown", DeployMapModel.markdown(metric, ui.page, path, ui.asOf)))
                "csv" -> onExport(DeploysExport("$name-map-${metric.id}.csv", "text/csv", DeployMapModel.csv(metric, ui.page, path, ui.asOf)))
                "json" -> onExport(DeploysExport("$name-map-${metric.id}.json", "application/json", DeployMapModel.json(metric, ui.page, path, ui.asOf)))
                else -> {
                    val of = if (id == "view") path else whole
                    clipboard.setText(AnnotatedString(DeployMapModel.markdown(metric, ui.page, of, ui.asOf)))
                    copied = "Copied ${DeployMapModel.legend(of.last()).size} rows"
                }
            }
            return
        }
        when (id) {
            "md" -> onExport(DeploysExport("$name.md", "text/markdown", DeploysModel.markdown(ui.page, all, ui.asOf, ui.commit)))
            "csv" -> onExport(DeploysExport("$name.csv", "text/csv", DeploysModel.csv(ui.page, all, ui.asOf, ui.commit)))
            "json" -> onExport(DeploysExport("$name.json", "application/json", DeploysModel.json(ui.page, all, ui.asOf, ui.commit)))
            else -> {
                val rows = if (id == "view") DeploysModel.ordered(lines) else all
                clipboard.setText(AnnotatedString(DeploysModel.markdown(ui.page, rows, ui.asOf, ui.commit)))
                copied = "Copied ${rows.size} rows"
            }
        }
    }

    Column(Modifier.fillMaxSize().testTag(DeploysTags.ROOT)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ui.shelf == null) "${ui.page.title} $containers containers \u00B7 $vms VMs" else "${ui.shelf.title} ${if (ui.page == DeploysModel.Page.DECLARED) "Declared" else "Deployed"} ${ui.items.size}", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).testTag(DeploysTags.TITLE))
            DeployChip(if (ui.busy) "reading..." else if (ui.page == DeploysModel.Page.DEPLOYED) "Check now" else "Refresh", !ui.busy, DeploysTags.REFRESH, onRefresh)
        }
        Text("${ui.source} \u00B7 as of ${ui.asOf}" + (if (ui.commit.isBlank()) "" else " \u00B7 commit ${ui.commit}"), color = p.textSecondary, fontSize = KitStoreRow.caption,
            modifier = Modifier.padding(horizontal = KitStoreRow.padH).testTag(DeploysTags.ASOF))
        if (ui.note.isNotBlank()) Text(ui.note, color = p.warn, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH).testTag(DeploysTags.NOTE))
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            DeploysModel.VIEWS.forEach { (id, label) ->
                Text(label, color = if (grouping == id) p.tileInk else p.textSecondary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).background(if (grouping == id) p.accent else p.surface).clickable { onView(if (isMap) "$id|map" else id) }.padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(DeploysTags.view(id)))
            }
        }
        if (ui.shelf == null) Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
            listOf("table" to "Table", "map" to "Map").forEach { (id, word) -> DeployChip(word, isMap == (id == "map"), DeploysTags.present(id)) { onView(if (id == "map") "$grouping|map" else grouping) } }
            if (isMap) DeployMapModel.Metric.entries.forEach { m -> DeployChip(m.label, metric == m, DeploysTags.metric(m.id)) { metric = m } }
        }
        if (isMap) Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
            DeployMapModel.DEPTHS.forEach { (n, word) -> DeployChip(word, levels == n, DeploysTags.depth(n)) { levels = n } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            chips.forEach { (id, word) ->
                val n = if (id.isEmpty()) ui.items.size else ui.items.count { id in it.flags }
                DeployChip("$word $n", chip == id, DeploysTags.chip(id)) { chip = if (chip == id) "" else id }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            DeployChip("All VMs", host.isEmpty(), DeploysTags.host("")) { host = "" }
            hosts.forEach { h -> DeployChip(h, host == h, DeploysTags.host(h)) { host = if (host == h) "" else h } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
            listOf("md" to "Markdown", "csv" to "CSV", "json" to "JSON", "all" to "Copy all", "view" to "Copy view").forEach { (id, word) -> DeployChip(word, false, DeploysTags.export(id)) { export(id) } }
            if (copied.isNotBlank()) Text(copied, color = p.ok, fontSize = KitStoreRow.caption, modifier = Modifier.padding(vertical = KitStoreRow.tight))
        }
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.body), cursorBrush = SolidColor(p.accent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.tight).testTag(DeploysTags.SEARCH),
            decorationBox = { inner -> Box { if (query.isEmpty()) Text("Search name, image, volume, category...", color = p.textSecondary, fontSize = KitStoreRow.body); inner() } },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
            ui.summary.forEach { (label, value) ->
                Column(Modifier.weight(1f).padding(end = KitStoreRow.tight).background(p.surface, RoundedCornerShape(KitStoreRow.gap)).padding(KitStoreRow.tight)) {
                    Text(label, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
                    Text(value, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, maxLines = 2)
                }
            }
        }
        if (root != null) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(DeploysTags.LIST)) {
                item { DeployTreemap(root, metric, ui.page, zoom, { zoom = it }, { open = it }, levels) }
                val path = DeployMapModel.walk(root, zoom)
                items(DeployMapModel.legend(path.last(), levels)) { l ->
                    DeployTreemapLegend(l, root, DeployMapModel.valueText(metric, ui.page, l.value)) { if (l.node.kids.isNotEmpty()) zoom = path.drop(1).map { it.name } + l.path else open = l.node.key }
                }
            }
        } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            Text(if (ui.shelf == null) "Container" else "Name", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(start = 7.dp + KitStoreRow.tight).width(NAME_WIDTH))
            Row(Modifier.weight(1f).horizontalScroll(side)) {
                cols.forEach { c -> Text(c.label, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.width(c.width.dp).padding(end = KitStoreRow.tight)) }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(DeploysTags.LIST)) {
            items(lines) { l ->
                when (l) {
                    is DeploysModel.Line2.Head -> Row(Modifier.fillMaxWidth().background(p.surface).padding(start = KitStoreRow.padH + (l.level * 8).dp, end = KitStoreRow.padH, top = 3.dp, bottom = 3.dp).testTag(DeploysTags.head(l.id))) {
                        Text(l.label, color = p.accent, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(l.note, color = p.textSecondary, fontSize = KitStoreRow.caption)
                    }
                    is DeploysModel.Line2.Of -> TableRow(l.item, cols, side) { open = l.item.key }
                }
            }
            if (lines.isEmpty()) item { Text(if (ui.items.isEmpty()) "Nothing to list yet." else "No row matches.", color = p.textSecondary, fontSize = KitStoreRow.body, modifier = Modifier.padding(KitStoreRow.padH)) }
        }
        }
    }
    val item = open?.let { k -> ui.items.firstOrNull { it.key == k } }
    if (item != null) detailHost({ open = null }) {
        StoresDetailView(item.detail.copy(sections = detailSections(item) + item.detail.sections), {}, onLine, onOpenUrl, { open = null }, detailExtra)
    }
}
