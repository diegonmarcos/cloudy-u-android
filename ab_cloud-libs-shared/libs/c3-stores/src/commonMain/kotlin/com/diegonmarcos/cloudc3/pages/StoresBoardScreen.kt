package com.diegonmarcos.cloudc3.pages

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** Test tags of the Stores pages (#2168): one screen draws all of them. */
object StoresBoardTags {
    const val ROOT = "stores_board"
    const val HEADLINE = "stores_headline"
    const val STAMP = "stores_stamp"
    const val SOURCES = "stores_sources"
    const val ERRORS = "stores_errors"
    const val NOTE = "stores_note"
    const val ACTION_NOTE = "stores_action_note"
    const val REFRESH = "stores_refresh"
    const val LIST = "stores_list"
    const val EMPTY = "stores_empty"
    const val MORE = "stores_more"
    const val DETAIL = "stores_detail"
    const val DETAIL_ACTION = "stores_detail_action"
    const val DETAIL_OPEN = "stores_detail_open"
    const val DETAIL_CLOSE = "stores_detail_close"
    fun filter(state: String?) = "stores_filter_${state ?: "all"}"
    fun view(id: String) = "stores_view_$id"
    fun chip(id: String?) = "stores_chip_${id ?: "all"}"
    fun flag(id: String) = "stores_flag_$id"
    fun pick(key: String, id: String) = "stores_pick_${key}_$id"
    fun switch(row: String) = "stores_switch_$row"
    fun bar(row: String) = "stores_bar_$row"
    fun tile(key: String, id: String) = "stores_tile_${key}_$id"
    const val SEARCH = "stores_search"
    const val BUTTON = "stores_button"
    fun row(id: String) = "stores_row_$id"
    fun nest(id: String) = "stores_nest_$id"
    fun dot(id: String) = "stores_dot_$id"
    fun group(name: String) = "stores_group_$name"
    fun fact(key: String) = "stores_fact_$key"
    fun line(n: Int) = "stores_line_$n"
}

/** Everything one Stores page draws: the built board, the clock its ages are told against, the refresh in flight and the last action's answer. */
data class StoresUi(val board: StoresBoard.Board, val now: Long, val busy: Boolean = false, val note: String = "")

/** Where a row's detail is drawn: the bottom sheet on the phone, inline in a render test. */
typealias StoresDetailHost = @Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit

private val DOT = 10.dp

@Composable
private fun ink(t: StoresBoard.Tone): Color {
    val p = LocalKitPalette.current
    return when (t) { StoresBoard.Tone.BAD -> p.bad; StoresBoard.Tone.WARN -> p.warn; StoresBoard.Tone.OK -> p.ok; StoresBoard.Tone.NONE -> p.textSecondary }
}

/** The status dot: filled in the state's colour, a hollow ring when the row has no verdict. */
@Composable
private fun StateDot(t: StoresBoard.Tone, word: String, tag: String? = null) {
    val c = ink(t)
    Box(
        Modifier.padding(end = KitStoreRow.gap).size(DOT).clip(CircleShape)
            .then(if (t == StoresBoard.Tone.NONE) Modifier.border(1.5.dp, c, CircleShape) else Modifier.background(c))
            .semantics { contentDescription = word }
            .then(if (tag == null) Modifier else Modifier.testTag(tag)),
    )
}

/** A count that is also the state filter: lit when it is the chosen state. */
@Composable
private fun CountPill(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(
        label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .clickable(onClick = onClick).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag),
    )
}

@Composable
private fun Caption(text: String, color: Color = LocalKitPalette.current.textSecondary, tag: String? = null) {
    Text(text, color = color, fontSize = KitStoreRow.caption, modifier = Modifier.padding(top = 2.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

private const val MAX_ERRORS = 3

/** The ONE header of every Stores page: headline, as-of stamp, the real refresh errors, the counts (the state filter), Refresh. */
@Composable
private fun BoardHeader(ui: StoresUi, filter: String?, onFilter: (String?) -> Unit, onRefresh: () -> Unit, onButton: () -> Unit, chip: String? = null, onChip: (String?) -> Unit = {}, view: String? = null, onView: (String) -> Unit = {}, query: String = "", onQuery: (String) -> Unit = {}, flag: String? = null, onFlag: (String?) -> Unit = {}, picked: Map<String, String> = emptyMap(), onPick: (Map<String, String>) -> Unit = {}) {
    val p = LocalKitPalette.current
    val b = ui.board
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.headline, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.weight(1f).testTag(StoresBoardTags.HEADLINE))
            Text(if (ui.busy) "Refreshing..." else "Refresh", color = p.tileInk, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(if (ui.busy) p.textSecondary else p.accent, shape).clickable(enabled = !ui.busy, onClick = onRefresh)
                    .padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.REFRESH))
        }
        Caption(StoresBoard.stampText(b.stamp, ui.now), tag = StoresBoardTags.STAMP)
        if (b.sources.isNotEmpty()) Column(Modifier.testTag(StoresBoardTags.SOURCES)) {
            b.sources.forEach { Caption(it, if (it.startsWith("source: ")) p.textSecondary else p.warn) }
        }
        if (b.note.isNotBlank()) Caption(b.note, p.warn, StoresBoardTags.NOTE)
        if (b.button.isNotBlank()) Text(b.button, color = p.tileInk, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = KitStoreRow.tight).background(p.accent, shape).clickable(onClick = onButton).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.BUTTON))
        if (b.status.isNotEmpty()) SourceLines(b.status, ui.now / 1000)
        else if (b.stamp.errors.isNotEmpty()) Column(Modifier.testTag(StoresBoardTags.ERRORS)) {
            b.stamp.errors.take(MAX_ERRORS).forEach { Caption("refresh failed, $it", p.warn) }
            if (b.stamp.errors.size > MAX_ERRORS) Caption("and ${b.stamp.errors.size - MAX_ERRORS} more sources failed", p.warn)
        }
        if (ui.note.isNotBlank()) Caption(ui.note, p.warn, StoresBoardTags.ACTION_NOTE)
        if (b.tiles.isEmpty() && !b.split) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.gap)) {
            CountPill("All ${b.states.sumOf { b.count(it.first) }}", filter == null, StoresBoardTags.filter(null)) { onFilter(null) }
            b.states.forEach { (id, word) -> CountPill("$word ${b.count(id)}", filter == id, StoresBoardTags.filter(id)) { onFilter(if (filter == id) null else id) } }
        }
        // #2210 the view modes (All | By repo)
        if (b.views.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
            b.views.forEach { (id, word) -> CountPill(word, (view ?: b.view.ifBlank { b.views.first().first }) == id, StoresBoardTags.view(id)) { onView(id) } }
        }
        // #2210 the group chips (Pipeline, Tests, Guards, ...) under the state chips
        if (b.chips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
            CountPill("All groups", chip == null, StoresBoardTags.chip(null)) { onChip(null) }
            b.chips.forEach { (id, word) -> CountPill("$word ${b.chipCount(id)}", chip == id, StoresBoardTags.chip(id)) { onChip(if (chip == id) null else id) } }
        }
        if (b.flags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
            b.flags.forEach { (id, word) -> CountPill("$word ${b.flagCount(id)}", flag == id, StoresBoardTags.flag(id)) { onFlag(if (flag == id) null else id) } }
        }
        b.filters.forEach { (key, words) ->
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.tight)) {
                // #2509 the stage sub-tabs and the ticket lists start with All
                if (key == "stage" || key == "page") CountPill("All ${b.all.size}", picked[key] == null, StoresBoardTags.pick(key, "all")) { onPick(picked - key) }
                words.forEach { (id, word) ->
                    CountPill("$word ${b.all.count { id in it.meta["f_$key"].orEmpty().split(' ') }}", picked[key] == id, StoresBoardTags.pick(key, id)) { onPick(if (picked[key] == id) picked - key else picked + (key to id)) }
                }
            }
        }
        // #2219 the search box (Tickets, Agents): every word must be in the row
        if (b.searchable) Box(Modifier.fillMaxWidth().padding(top = KitStoreRow.tight).border(1.dp, p.hairline, shape).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight)) {
            if (query.isEmpty()) Text("Search", color = p.textSecondary, fontSize = KitStoreRow.caption)
            BasicTextField(value = query, onValueChange = onQuery, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.caption),
                cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth().testTag(StoresBoardTags.SEARCH))
        }
    }
}

@Composable
private fun GroupHeader(group: String, rows: List<StoresBoard.Row>, states: List<Pair<String, String>>, fold: Boolean = false, folded: Boolean = false, total: Boolean = false, onToggle: () -> Unit = {}) {
    val p = LocalKitPalette.current
    val counts = states.mapNotNull { (id, word) -> rows.flatMap { listOf(it) + it.children }.count { it.state == id }.takeIf { it > 0 }?.let { "$it ${word.lowercase()}" } }.joinToString("  ")
    Row(Modifier.fillMaxWidth().background(p.surfaceSelected).then(if (fold) Modifier.clickable(onClick = onToggle) else Modifier).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.group(group)), verticalAlignment = Alignment.CenterVertically) {
        Text((if (fold) (if (folded) "+ " else "- ") else "") + group + (if (total) " (${rows.size})" else ""), color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(counts, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
    }
}

/** The ONE row of every Stores page: status dot, title, one-line reason, right-aligned time or metric, chevron. */
@Composable
fun StoresRowView(r: StoresBoard.Row, onChoose: (String) -> Unit = {}, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val loud = r.tone == StoresBoard.Tone.BAD || r.tone == StoresBoard.Tone.WARN
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(StoresBoardTags.row(r.id))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV), verticalAlignment = Alignment.CenterVertically) {
            StateDot(r.tone, r.state, StoresBoardTags.dot(r.id))
            Column(Modifier.weight(1f)) {
                Text(r.title, color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.reason, color = if (loud) ink(r.tone) else p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (r.bar.isNotEmpty()) StageBar(r.bar, StoresBoardTags.bar(r.id))
                if (r.badges.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    // #2509 STAGE is the switcher itself when the row has one
                    r.badges.filterNot { r.choices.isNotEmpty() && it.startsWith("STAGE ") }.forEach { badge ->
                        Text(badge, color = when { badge.startsWith("STATE ") -> ink(r.tone); badge.startsWith("STAGE ") || badge == "STATUS on_hold" -> p.accent; else -> p.textSecondary }, fontSize = KitStoreRow.caption, maxLines = 1,
                            modifier = Modifier.padding(end = KitStoreRow.tight).border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.gap)).padding(horizontal = KitStoreRow.tight))
                    }
                    if (r.choices.isNotEmpty()) Box {
                        var menu by remember { mutableStateOf(false) }
                        Text("STAGE " + r.choices.firstOrNull { it.first == r.choice }?.second.orEmpty() + " \u25BE", color = p.accent, fontSize = KitStoreRow.caption, maxLines = 1,
                            modifier = Modifier.border(1.dp, p.accent, RoundedCornerShape(KitStoreRow.gap)).clickable { menu = true }.padding(horizontal = KitStoreRow.tight).testTag(StoresBoardTags.switch(r.id)))
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            r.choices.forEach { (id, word) -> DropdownMenuItem(text = { Text(word) }, onClick = { menu = false; if (id != r.choice) onChoose(id) }) }
                        }
                    }
                }
            }
            if (r.metric.isNotBlank()) Text(r.metric, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.padding(start = KitStoreRow.gap))
            Text("\u203A", color = p.textSecondary, fontSize = KitStoreRow.title, modifier = Modifier.padding(start = KitStoreRow.gap))
        }
        Box(Modifier.fillMaxWidth().padding(start = KitStoreRow.padH).height(1.dp).background(p.hairline))
    }
}

@Composable
private fun StageBar(bar: List<Pair<String, Int>>, tag: String) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).testTag(tag)) {
        bar.filter { it.second > 0 }.forEach { (kind, n) ->
            Box(Modifier.weight(n.toFloat()).height(8.dp).background(when (kind) { "done" -> p.ok; "doing" -> p.accent; "hold" -> p.warn; else -> p.textSecondary }))
        }
    }
}

/** #2509 one section of the summary: a title, what it counts, and three tappable counts to a line. */
@Composable
private fun TileSection(g: StoresBoard.TileGroup, on: String?, onPick: (String) -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
        Text(g.title, color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold)
        Caption(g.note)
        g.tiles.chunked(3).forEach { line ->
            Row(Modifier.fillMaxWidth().padding(top = KitStoreRow.tight)) {
                line.forEach { t ->
                    Column(Modifier.weight(1f).padding(end = KitStoreRow.tight).background(if (on == t.id) p.surfaceSelected else p.surface, shape)
                        .border(1.dp, if (on == t.id) p.accent else p.hairline, shape).clickable { onPick(t.id) }.padding(KitStoreRow.gap).testTag(StoresBoardTags.tile(g.key, t.id))) {
                        Text(t.count.toString(), color = if (t.tone == StoresBoard.Tone.NONE) p.textPrimary else ink(t.tone), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(t.label, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - line.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** #2330 the rows nested under one: the count line that folds them, then each child indented under its parent. */
@Composable
private fun NestedRows(parent: StoresBoard.Row, shown: Boolean, onToggle: () -> Unit, onClick: (StoresBoard.Row) -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(start = KitStoreRow.padH)) {
        Text((if (shown) "- " else "+ ") + "${parent.children.size} nested", color = p.accent, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.nest(parent.id)))
        if (shown) parent.children.forEach { c -> StoresRowView(c) { onClick(c) } }
    }
}

/** The ONE detail of every row: state, the whole reason, every fact, every section (recent runs, history, files, assets), the row's action and link. */
@Composable
fun StoresDetailView(
    r: StoresBoard.Row, onAction: () -> Unit, onLine: (String) -> Unit, onOpenUrl: (String) -> Unit, onClose: () -> Unit, extra: @Composable (StoresBoard.Row) -> Unit = {},
) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag(StoresBoardTags.DETAIL)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(r.tone, r.state)
            Text(r.title, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Close", color = p.accent, fontSize = KitStoreRow.body, modifier = Modifier.clickable(onClick = onClose).padding(KitStoreRow.tight).testTag(StoresBoardTags.DETAIL_CLOSE))
        }
        Caption(listOf(r.state, r.group, r.metric).filter { it.isNotBlank() }.distinct().joinToString(" \u00B7 "), ink(r.tone))
        Text(r.reason, color = p.textPrimary, fontSize = KitStoreRow.body, modifier = Modifier.padding(top = KitStoreRow.tight, bottom = KitStoreRow.gap))
        if (r.chips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = KitStoreRow.gap)) {
            r.chips.forEach { c ->
                Text(c, color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
                    modifier = Modifier.padding(end = KitStoreRow.tight).border(1.dp, p.hairline, shape).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight))
            }
        }
        r.facts.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag(StoresBoardTags.fact(f.key))) {
                Text(f.key, color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.width(120.dp).padding(end = KitStoreRow.gap))
                Text(f.value, color = p.textPrimary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
        }
        r.sections.filter { it.lines.isNotEmpty() }.forEach { s ->
            Text(s.title, color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = KitStoreRow.padV, bottom = 2.dp))
            s.lines.forEachIndexed { n, l ->
                val tap: (() -> Unit)? = when { l.act.isNotBlank() -> ({ onLine(l.act) }); l.url.isNotBlank() -> ({ onOpenUrl(l.url) }); else -> null }
                Text(l.text, color = if (tap != null) p.accent else ink(l.tone).takeIf { l.tone != StoresBoard.Tone.NONE } ?: p.textPrimary, fontSize = KitStoreRow.caption,
                    modifier = Modifier.fillMaxWidth().then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier).padding(vertical = 3.dp).testTag(StoresBoardTags.line(n)))
            }
        }
        extra(r)
        Row(Modifier.padding(top = KitStoreRow.padV, bottom = 24.dp)) {
            if (r.action.isNotBlank()) Text(r.action, color = p.tileInk, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = KitStoreRow.gap).background(p.accent, shape).clickable(onClick = onAction).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.DETAIL_ACTION))
            if (r.url.isNotBlank()) Text("Open", color = p.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.border(1.dp, p.accent, shape).clickable { onOpenUrl(r.url) }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.DETAIL_OPEN))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoresSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface, contentColor = p.textPrimary) { content() }
}

/**
 * One Stores page (#2168): the header (counts are the state filter), the rows by group, "Load more" when the board offers it, and the detail sheet of the tapped row.
 * Navigation between pages is the shared navbar's (they are declared pages); this screen holds only the state filter and the open row.
 */
@Composable
fun StoresBoardScreen(
    ui: StoresUi,
    onRefresh: () -> Unit,
    onMore: () -> Unit = {},
    onOpenRow: (StoresBoard.Row) -> Unit = {},
    onAction: (StoresBoard.Row) -> Unit = {},
    onLine: (String) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    extra: @Composable (StoresBoard.Row) -> Unit = {},
    detailHost: StoresDetailHost = { onDismiss, content -> StoresSheet(onDismiss, content) },
    onQuery: (String) -> Unit = {},
    /** #2464 drawn above the page (Pipeline > Actions: the build watcher). */
    top: @Composable () -> Unit = {},
    /** #2480 a row's switcher was used: (row, chosen id). */
    onChoose: (StoresBoard.Row, String) -> Unit = { _, _ -> },
) {
    val b = ui.board
    var filter by remember(b.page) { mutableStateOf<String?>(null) }
    var open by remember(b.page) { mutableStateOf<String?>(null) }
    var chip by remember(b.page) { mutableStateOf<String?>(null) }
    var folded by remember(b.page) { mutableStateOf(setOf<String>()) }
    var expanded by remember(b.page) { mutableStateOf(setOf<String>()) }
    var view by remember(b.page) { mutableStateOf<String?>(null) }
    var query by remember(b.page) { mutableStateOf("") }
    var flag by remember(b.page) { mutableStateOf<String?>(null) }
    var picked by remember(b.page) { mutableStateOf(mapOf<String, String>()) }
    // #2330 nested rows are shown; a tap on a parent's count line folds them
    var closed by remember(b.page) { mutableStateOf(setOf<String>()) }
    // the first view is the rows as given; every other one regroups by its meta key, in the order of meta["ord_<view>"] when the rows carry it
    val regroup = view != null && view != b.views.firstOrNull()?.first
    val groupKey = view ?: b.views.firstOrNull()?.first
    // #2509 the view of a split board picks its rows; a tiles board lists nothing until a count is picked or a search typed
    val part = view ?: b.view.ifBlank { b.views.firstOrNull()?.first.orEmpty() }
    val unpicked = b.tiles.isNotEmpty() && picked.isEmpty() && query.isBlank()
    val shown = remember(b.rows, filter, chip, flag, picked, regroup, groupKey, query, part) {
        val from = if (groupKey in b.flatViews) b.all.map { it.copy(children = emptyList()) } else b.rows
        val kept = if (unpicked) emptyList() else StoresBoard.nested(from, filter, query) { (chip == null || it.meta["chip"] == chip) && (flag == null || flag in it.meta["flags"].orEmpty().split(' ')) && picked.all { (k, v) -> v in it.meta["f_$k"].orEmpty().split(' ') } && (!b.split || b.views.isEmpty() || it.meta["v"] == part) }
        if (b.split) return@remember StoresBoard.grouped(kept)
        val moved = kept.map { if (regroup) it.copy(group = it.meta[groupKey] ?: it.state) else it }
        val groups = StoresBoard.grouped(if (regroup) moved.sortedBy { it.meta["ord_$groupKey"].orEmpty() } else moved)
        if (regroup) groups else StoresBoard.sectioned(b.sections, groups)
    }
    Column(Modifier.fillMaxSize().testTag(StoresBoardTags.ROOT)) {
        BoardHeader(ui, filter, { filter = it }, onRefresh, { onLine("button") }, chip, { chip = it }, view, { view = it }, query, { query = it; onQuery(it) }, flag, { flag = it }, picked, { picked = it })
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(StoresBoardTags.LIST)) {
            item { top() }
            b.tiles.forEach { g ->
                item { TileSection(g, picked[g.key]) { id -> picked = if (picked[g.key] == id) emptyMap() else mapOf(g.key to id) } }
            }
            shown.forEach { (group, rows) ->
                if (group.isNotBlank()) item { GroupHeader(group, rows, b.states, b.foldable, group in folded, !regroup && b.sections.isNotEmpty()) { folded = if (group in folded) folded - group else folded + group } }
                val hidden = b.foldable && group in folded
                val cap = if (b.foldable && group !in expanded) StoresBoard.FOLD_LIMIT else rows.size
                if (!hidden) items(minOf(cap, rows.size)) { n ->
                    val r = rows[n]
                    StoresRowView(r, { onChoose(r, it) }) { open = r.id; onOpenRow(r) }
                    if (r.children.isNotEmpty()) NestedRows(r, r.id !in closed, { closed = if (r.id in closed) closed - r.id else closed + r.id }) { c -> open = c.id; onOpenRow(c) }
                }
                if (!hidden && rows.size > cap) item {
                    Text("+ ${rows.size - cap} more", color = LocalKitPalette.current.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth().clickable { expanded = expanded + group }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(StoresBoardTags.group(group) + ":more"))
                }
            }
            if (!unpicked && shown.all { it.second.isEmpty() }) item {
                Text(if (b.rows.isEmpty()) b.empty.ifBlank { "Nothing to list yet." } else "No row is in this state.", color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.body,
                    modifier = Modifier.padding(KitStoreRow.padH).testTag(StoresBoardTags.EMPTY))
            }
            if (b.more) item {
                Text("Load more", color = LocalKitPalette.current.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onMore).padding(KitStoreRow.padH).testTag(StoresBoardTags.MORE))
            }
        }
    }
    val row = open?.let { id -> b.all.firstOrNull { it.id == id } ?: b.linked.firstOrNull { it.id == id } }
    // #2274 a "row:<id>" line opens that row here; every other line is the page's
    val line: (String) -> Unit = { act ->
        if (act.startsWith("row:")) { val id = act.removePrefix("row:"); (b.all + b.linked).firstOrNull { it.id == id }?.let { open = id; onOpenRow(it) } } else onLine(act)
    }
    if (row != null) detailHost({ open = null }) { StoresDetailView(row, { onAction(row) }, line, onOpenUrl, { open = null }, extra) }
}
