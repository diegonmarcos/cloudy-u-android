@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.diegonmarcos.cloudcalc.sheet.A1
import com.diegonmarcos.cloudcalc.sheet.Area
import com.diegonmarcos.cloudcalc.sheet.Fmt
import com.diegonmarcos.cloudcalc.sheet.Format
import com.diegonmarcos.cloudcalc.sheet.Refs
import com.diegonmarcos.cloudcalc.sheet.Value
import com.diegonmarcos.cloudcalc.sheet.Stat
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.cloudcalc.sheetui.SheetClipboard
import com.diegonmarcos.cloudcalc.sheetui.SheetState
import com.diegonmarcos.fleet.platform.FleetDispatchers
import com.diegonmarcos.fleet.platform.fleetResources
import com.diegonmarcos.fleet.platform.fleetString
import kotlin.math.roundToInt

/** Test tags of the Sheet page. */
object SheetTags {
    const val ROOT = "sheet_root"
    const val GRID = "sheet_grid"
    const val NAME_BOX = "sheet_name_box"
    const val EDIT_BAR = "sheet_edit_bar"
    const val COMMIT = "sheet_commit"
    const val TABS = "sheet_tabs"
    const val ADD_TAB = "sheet_add_tab"
    const val UNDO = "sheet_undo"
    const val REDO = "sheet_redo"
    const val EXTEND = "sheet_extend"
    const val STATUS_BAR = "sheet_status_bar"
    const val CELL_MENU = "sheet_cell_menu"
    fun colHeader(c: Int) = "sheet_col_header_$c"
    fun rowHeader(r: Int) = "sheet_row_header_$r"
    fun headerMenu(id: String) = "sheet_header_menu_$id"
    fun cellMenu(id: String) = "sheet_cell_menu_$id"
    fun stat(id: String) = "sheet_stat_$id"
    fun handle(kind: String) = "sheet_handle_$kind"
    fun tab(name: String) = "sheet_tab_$name"
    fun cell(c: Int, r: Int) = "sheet_cell_${A1.cell(c, r)}"
    fun action(id: String) = "sheet_action_$id"
}

/** How the Sheet page hands files out and takes them in: the APK's system pickers, the browser's file input and download. */
interface SheetIo {
    /** A button action that asks for a file and hands its text to [onText]. */
    @Composable
    fun rememberImport(onText: (String) -> Unit): () -> Unit

    /** A button action that saves [text] under the given name. */
    @Composable
    fun rememberExport(mime: String, text: () -> String): (String) -> Unit
}

/** The Sheet page: tool row, name box + edit bar, the grid, and the sheet tabs. */
@Composable
fun SheetPage(st: SheetState, clipboard: SheetClipboard, io: SheetIo) {
    st.rev // subscribe: every change redraws the page
    // Autosave: a moment after the last change, off the main thread.
    LaunchedEffect(st.rev) {
        kotlinx.coroutines.delay(600)
        val json = st.wb.toJson(); val n = st.name
        kotlinx.coroutines.withContext(FleetDispatchers.io) { runCatching { st.files.write(n, json); st.files.lastName = n } }
    }
    Column(Modifier.fillMaxSize().probed(SheetTags.ROOT)) {
        SheetToolbar(st, clipboard, io)
        SheetEditBar(st)
        Box(Modifier.weight(1f).fillMaxWidth()) { SheetGrid(st, clipboard) }
        SheetTabs(st)
        // The status bar: stats of the selected numbers, while no formula is being edited.
        SheetStatusBar(st, clipboard)
    }
}

@Composable
private fun Tool(id: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.probed(SheetTags.action(id))) { Text(label, fontSize = 12.sp, maxLines = 1) }
}

@Composable
private fun SheetToolbar(st: SheetState, clipboard: SheetClipboard, io: SheetIo) {
    st.rev // read: Undo/Redo enablement follows every change
    val opened = fleetString("sheet_opened")
    val notWorkbook = fleetString("sheet_not_workbook")
    var fmtMenu by remember { mutableStateOf(false) }
    var fileMenu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }   // "saveas" | "open" | "new"
    val importCsv = io.rememberImport { st.importCsv(it) }
    val importJson = io.rememberImport { st.message = if (st.importJson(it)) opened else notWorkbook }
    val exportCsv = io.rememberExport("text/csv") { st.exportCsv() }
    val exportJson = io.rememberExport("application/json") { st.exportJson() }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { fileMenu = true }, modifier = Modifier.probed(SheetTags.action("file"))) { Text(fleetString("sheet_file"), fontSize = 12.sp) }
            DropdownMenu(expanded = fileMenu, onDismissRequest = { fileMenu = false }) {
                listOf(
                    "new" to "sheet_new", "open" to "sheet_open", "saveas" to "sheet_save_as",
                    "icsv" to "sheet_import_csv", "ecsv" to "sheet_export_csv",
                    "ijson" to "sheet_import_json", "ejson" to "sheet_export_json",
                ).forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(fleetString(label)) }, modifier = Modifier.testTag(SheetTags.action(id)), onClick = {
                        fileMenu = false
                        when (id) {
                            "new", "open", "saveas" -> dialog = id
                            "icsv" -> importCsv()
                            "ijson" -> importJson()
                            "ecsv" -> exportCsv(st.sheet + ".csv")
                            "ejson" -> exportJson(st.name + ".cloudsheet.json")
                        }
                    })
                }
            }
        }
        TextButton(onClick = { st.undo() }, enabled = st.wb.canUndo, modifier = Modifier.probed(SheetTags.UNDO)) { Text(fleetString("sheet_undo"), fontSize = 12.sp) }
        TextButton(onClick = { st.redo() }, enabled = st.wb.canRedo, modifier = Modifier.probed(SheetTags.REDO)) { Text(fleetString("sheet_redo"), fontSize = 12.sp) }
        Tool("cut", fleetString("sheet_cut")) { st.cut(clipboard) }
        Tool("copy", fleetString("sheet_copy")) { st.copy(clipboard) }
        Tool("paste", fleetString("sheet_paste")) { st.paste(clipboard) }
        Tool("clear", fleetString("sheet_clear")) { st.clearSelection() }
        Tool("insrow", fleetString("sheet_ins_row")) { st.insertRow() }
        Tool("delrow", fleetString("sheet_del_row")) { st.deleteRow() }
        Tool("inscol", fleetString("sheet_ins_col")) { st.insertCol() }
        Tool("delcol", fleetString("sheet_del_col")) { st.deleteCol() }
        TextButton(onClick = { st.extend = !st.extend }, modifier = Modifier.probed(SheetTags.EXTEND)) {
            Text(fleetString(if (st.extend) "sheet_range_on" else "sheet_range"), fontSize = 12.sp,
                color = if (st.extend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
        Box {
            TextButton(onClick = { fmtMenu = true }, modifier = Modifier.probed(SheetTags.action("format"))) { Text(fleetString("sheet_format"), fontSize = 12.sp) }
            DropdownMenu(expanded = fmtMenu, onDismissRequest = { fmtMenu = false }) {
                listOf(
                    "general" to ("sheet_fmt_general" to Format.GENERAL),
                    "n0" to ("sheet_fmt_number0" to Format.number(0)),
                    "n2" to ("sheet_fmt_number2" to Format.number(2)),
                    "pct" to ("sheet_fmt_percent" to Format.percent(0)),
                    "cur" to ("sheet_fmt_currency" to Format.currency("$", 2)),
                    "date" to ("sheet_fmt_date" to Format.DATE),
                ).forEach { (id, p) ->
                    DropdownMenuItem(text = { Text(fleetString(p.first)) }, modifier = Modifier.testTag(SheetTags.action("fmt_$id")), onClick = { fmtMenu = false; st.applyFormat(p.second) })
                }
            }
        }
    }
    if (st.message.isNotBlank()) Text(st.message, Modifier.padding(horizontal = CalcMetrics.gutter), style = MaterialTheme.typography.labelSmall)
    when (dialog) {
        "saveas", "new" -> NameDialog(
            title = fleetString(if (dialog == "new") "sheet_new" else "sheet_save_as"),
            initial = if (dialog == "new") "" else st.name, onDismiss = { dialog = "" },
        ) { n -> if (dialog == "new") st.newWorkbook(n) else st.saveAs(n); dialog = "" }
        "open" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text(fleetString("sheet_cancel")) } },
            title = { Text(fleetString("sheet_open")) },
            text = {
                Column {
                    val names = st.files.names()
                    if (names.isEmpty()) Text(fleetString("sheet_no_files"))
                    names.forEach { n ->
                        Text(n, Modifier.fillMaxWidth().clickable { st.open(n); dialog = "" }.padding(CalcMetrics.gap).testTag(SheetTags.action("file_$n")))
                    }
                }
            },
        )
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.testTag(SheetTags.action("name_field"))) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onOk(text) }, modifier = Modifier.testTag(SheetTags.action("name_ok"))) { Text(fleetString("sheet_ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(fleetString("sheet_cancel")) } },
    )
}

/** The colours of the references of a formula being edited: the n-th reference gets the n-th colour in the edit bar and in the grid. */
private val RefColors = listOf(
    Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFF34A853), Color(0xFFA142F4),
    Color(0xFFFF6D01), Color(0xFF00ACC1), Color(0xFFE91E63), Color(0xFF8D6E63),
)
private fun refColor(i: Int) = RefColors[i % RefColors.size]

/** The edit bar's text with each reference in its colour (the text itself is unchanged, so the caret maps one to one). */
private fun refTransform(tokens: List<Refs.Token>) = VisualTransformation { text ->
    val styled: AnnotatedString = buildAnnotatedString {
        append(text.text)
        tokens.forEachIndexed { i, t -> if (t.range.last < text.length) addStyle(SpanStyle(color = refColor(i)), t.range.first, t.range.last + 1) }
    }
    TransformedText(styled, OffsetMapping.Identity)
}

/** Name box (the selection; type A1:C5 to select a range) and the edit bar, which shows the RAW text: the formula. */
@Composable
private fun SheetEditBar(st: SheetState) {
    var box by remember { mutableStateOf("") }
    LaunchedEffect(st.anchorC, st.anchorR, st.endC, st.endR, st.rev, st.wb.active, st.editing) {
        box = st.area.let { if (it.cols > 1000 || it.rows > 1000) "${it.rows}×${it.cols}" else it.label() }
        st.syncDraft()
    }
    val transform = remember(st.draft.text) { refTransform(Refs.tokens(st.draft.text)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = CalcMetrics.small), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            box, { box = it }, Modifier.width(110.dp).probed(SheetTags.NAME_BOX), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { A1.parseArea(box)?.let { st.selectArea(it) } }),
        )
        OutlinedTextField(
            st.draft, { st.type(it) }, Modifier.weight(1f).probed(SheetTags.EDIT_BAR).onFocusChanged { if (it.isFocused) st.beginEdit() }, singleLine = true,
            placeholder = { Text(fleetString("sheet_edit_hint")) },
            visualTransformation = transform,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { st.commitEdit() }),
        )
        TextButton(onClick = { st.commitEdit() }, modifier = Modifier.probed(SheetTags.COMMIT)) { Text("✓") }
        TextButton(onClick = { st.cancelEdit() }) { Text("✗") }
    }
}

/**
 * The virtualised grid: rows are a LazyColumn (a million of them cost nothing), each row composes ONLY the
 * columns in view; the row-number column and the column-letter row are frozen by offsetting them against the
 * horizontal scroll. Column widths and row heights are the sheet's, in dp.
 */
@Composable
private fun SheetGrid(st: SheetState, clipboard: SheetClipboard) {
    val rev = st.rev
    val sheet = st.wb.current
    val sheetName = sheet.name
    val density = LocalDensity.current
    val defW = CalcMetrics.cellWidth.value.roundToInt()
    val defH = CalcMetrics.cellHeight.value.roundToInt()
    val headerPx = with(density) { CalcMetrics.headerWidth.roundToPx() }
    val hScroll = rememberScrollState()
    val listState = rememberLazyListState()
    var viewport by remember { mutableIntStateOf(0) }
    var nCols by remember { mutableIntStateOf(52) }
    val dp = density.density
    val xs = remember(rev, sheetName, nCols, dp) {
        val a = IntArray(nCols + 1)
        for (c in 0 until nCols) a[c + 1] = a[c] + ((sheet.colWidths[c] ?: defW) * dp).roundToInt()
        a
    }
    val totalPx = xs[nCols] + headerPx
    val first by remember(xs) { derivedStateOf { colAt(xs, hScroll.value) } }
    val last by remember(xs) { derivedStateOf { colAt(xs, hScroll.value + viewport).coerceAtMost(nCols - 1) } }
    LaunchedEffect(viewport, xs) {
        snapshotFlow { hScroll.value }.collect { x ->
            if (x + viewport > totalPx - 2 * xs[1] && nCols < A1.MAX_COLS - 26) nCols += 26
        }
    }
    val totalDp = with(density) { totalPx.toDp() }
    val sel = st.area
    // While a formula is edited, each of its references is outlined in its colour (the same as in the edit bar).
    val refBoxes: List<Pair<Area, Color>> = if (!st.formulaEditing) emptyList() else
        Refs.tokens(st.draft.text).mapIndexedNotNull { i, t ->
            if ((t.sheet ?: st.editingSheet).equals(sheetName, ignoreCase = true)) t.area to refColor(i) else null
        }
    // A pointer position inside cell (c, r), in px from its top-left, back to the cell it is over (a drag leaves its first cell).
    val locate: (Int, Int, Float, Float) -> Pair<Int, Int> = remember(xs, rev, sheetName, dp, nCols) {
        { c, r, dx, dy ->
            val cc = colAt(xs, (xs[c] + dx).toInt().coerceIn(0, xs[nCols] - 1))
            fun hpx(i: Int) = ((sheet.rowHeights[i] ?: defH) * dp).roundToInt().coerceAtLeast(1)
            var rr = r; var y = dy
            while (y >= hpx(rr) && rr < A1.MAX_ROWS - 1) { y -= hpx(rr); rr++ }
            while (y < 0 && rr > 0) { rr--; y += hpx(rr) }
            cc to rr
        }
    }
    Box(Modifier.fillMaxSize().onSizeChanged { viewport = it.width }.probed(SheetTags.GRID)) {
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            Column(Modifier.width(totalDp).fillMaxHeight()) {
                // frozen column letters
                Box(Modifier.width(totalDp).height(CalcMetrics.cellHeight).zIndex(2f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.offset { IntOffset(hScroll.value, 0) }.width(CalcMetrics.headerWidth).height(CalcMetrics.cellHeight)
                        .background(MaterialTheme.colorScheme.surfaceVariant).border(CalcMetrics.hairline, MaterialTheme.colorScheme.outline))
                    for (c in first..last) {
                        val w = with(density) { (xs[c + 1] - xs[c]).toDp() }
                        ColumnHeader(st, c, w, Modifier.offset { IntOffset(headerPx + xs[c], 0) })
                    }
                    Box(Modifier.offset { IntOffset(hScroll.value, 0) }.width(CalcMetrics.headerWidth).height(CalcMetrics.cellHeight)
                        .background(MaterialTheme.colorScheme.surfaceVariant).border(CalcMetrics.hairline, MaterialTheme.colorScheme.outline))
                }
                LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                    items(A1.MAX_ROWS) { r ->
                        val h = (sheet.rowHeights[r] ?: defH).dp
                        Box(Modifier.width(totalDp).height(h)) {
                            for (c in first..last) {
                                val w = with(density) { (xs[c + 1] - xs[c]).toDp() }
                                GridCell(st, clipboard, sheetName, c, r, w, h, sel, refBoxes.lastOrNull { it.first.contains(c, r) }?.second, locate, Modifier.offset { IntOffset(headerPx + xs[c], 0) })
                            }
                            RowHeader(st, r, h, Modifier.offset { IntOffset(hScroll.value, 0) }.zIndex(1f))
                        }
                    }
                }
            }
        }
    }
}

/** The last column whose left edge is at or before [x]. */
private fun colAt(xs: IntArray, x: Int): Int {
    var lo = 0; var hi = xs.size - 2
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (xs[mid] <= x) lo = mid else hi = mid - 1
    }
    return lo
}

@Composable
private fun ColumnHeader(st: SheetState, c: Int, w: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val density = LocalDensity.current
    val on = c in st.area.c1..st.area.c2
    Box(
        modifier.width(w).height(CalcMetrics.cellHeight)
            .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(CalcMetrics.hairline, MaterialTheme.colorScheme.outline)
            .combinedClickable(onClick = { if (!st.formulaEditing) st.selectCol(c) }, onLongClick = { st.longPressCol(c) })
            .testTag(SheetTags.colHeader(c)),
        contentAlignment = Alignment.Center,
    ) {
        Text(A1.colName(c), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        // Long press: insert / delete for ALL the selected cols (one undo step each); references shift, deleted ones become #REF!.
        if (st.headerMenu == "col" && c == st.area.c1) {
            DropdownMenu(expanded = true, onDismissRequest = { st.headerMenu = "" }, modifier = Modifier.testTag(SheetTags.headerMenu("col"))) {
                listOf("left" to "sheet_col_insert_left", "right" to "sheet_col_insert_right", "delete" to "sheet_col_delete").forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(fleetString(label)) }, modifier = Modifier.testTag(SheetTags.headerMenu("col_$id")), onClick = {
                        st.headerMenu = ""
                        when (id) { "left" -> st.insertColsLeft(); "right" -> st.insertColsRight(); else -> st.deleteCol() }
                    })
                }
            }
        }
        Box(
            Modifier.align(Alignment.CenterEnd).width(CalcMetrics.resizeHandle).fillMaxHeight().pointerInput(c) {
                var cur = w.value
                detectHorizontalDragGestures { change, dx ->
                    change.consume()
                    cur += dx / density.density
                    st.resizeCol(c, cur.roundToInt())
                }
            },
        )
    }
}

@Composable
private fun RowHeader(st: SheetState, r: Int, h: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val density = LocalDensity.current
    val on = r in st.area.r1..st.area.r2
    Box(
        modifier.width(CalcMetrics.headerWidth).height(h)
            .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(CalcMetrics.hairline, MaterialTheme.colorScheme.outline)
            .combinedClickable(onClick = { if (!st.formulaEditing) st.selectRow(r) }, onLongClick = { st.longPressRow(r) })
            .testTag(SheetTags.rowHeader(r)),
        contentAlignment = Alignment.Center,
    ) {
        Text((r + 1).toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        // Long press: insert / delete for ALL the selected rows (one undo step each); references shift, deleted ones become #REF!.
        if (st.headerMenu == "row" && r == st.area.r1) {
            DropdownMenu(expanded = true, onDismissRequest = { st.headerMenu = "" }, modifier = Modifier.testTag(SheetTags.headerMenu("row"))) {
                listOf("above" to "sheet_row_insert_above", "below" to "sheet_row_insert_below", "delete" to "sheet_row_delete").forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(fleetString(label)) }, modifier = Modifier.testTag(SheetTags.headerMenu("row_$id")), onClick = {
                        st.headerMenu = ""
                        when (id) { "above" -> st.insertRowsAbove(); "below" -> st.insertRowsBelow(); else -> st.deleteRow() }
                    })
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(CalcMetrics.resizeHandle / 2).pointerInput(r) {
                var cur = h.value
                detectVerticalDragGestures { change, dy ->
                    change.consume()
                    cur += dy / density.density
                    st.resizeRow(r, cur.roundToInt())
                }
            },
        )
    }
}

@Composable
private fun GridCell(
    st: SheetState, clipboard: SheetClipboard, sheet: String, c: Int, r: Int, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, sel: Area,
    refColor: Color?, locate: (Int, Int, Float, Float) -> Pair<Int, Int>, modifier: Modifier,
) {
    val v = st.wb.value(sheet, c, r)
    val text = st.wb.display(sheet, c, r)
    val inSel = sel.contains(c, r)
    val active = c == st.anchorC && r == st.anchorR
    val scheme = MaterialTheme.colorScheme
    val editingFormula = st.formulaEditing
    var startDrag by remember { mutableStateOf(false) }
    var endDrag by remember { mutableStateOf(false) }
    Box(
        modifier.width(w).height(h)
            .background(if (inSel) scheme.primary.copy(alpha = 0.18f) else Color.Transparent)
            .background(refColor?.copy(alpha = 0.14f) ?: Color.Transparent)
            .border(if (active || refColor != null) 2.dp else CalcMetrics.hairline, refColor ?: if (active) scheme.primary else scheme.outline.copy(alpha = 0.5f))
            .clickable { st.tapCell(c, r) }
            // Tap-and-hold, then drag: a range selection, or while a formula is edited a range reference (A1:B5).
            .pointerInput(c, r, locate) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { st.dragBegin(c, r) },
                    onDrag = { change, _ -> change.consume(); locate(c, r, change.position.x, change.position.y).let { (cc, rr) -> st.dragTo(cc, rr) } },
                    onDragEnd = { st.dragEnd() },
                    onDragCancel = { st.dragEnd() },
                )
            }
            .padding(horizontal = CalcMetrics.small)
            .testTag(SheetTags.cell(c, r)),
        contentAlignment = if (v is Value.Num) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(
            text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Clip,
            color = if (v is Value.Err) scheme.error else scheme.onSurface,
            textAlign = if (v is Value.Num) TextAlign.End else TextAlign.Start,
        )
        // The long-press menu on the selection: acts on the WHOLE range; each action is one undo step.
        if (active && st.cellMenu) {
            DropdownMenu(expanded = true, onDismissRequest = { st.cellMenu = false }, modifier = Modifier.testTag(SheetTags.CELL_MENU)) {
                listOf(
                    "copy" to "sheet_copy", "cut" to "sheet_cut", "paste" to "sheet_paste", "clear" to "sheet_clear",
                ).forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(fleetString(label)) }, modifier = Modifier.testTag(SheetTags.cellMenu(id)), onClick = {
                        st.cellMenu = false
                        when (id) { "copy" -> st.copy(clipboard); "cut" -> st.cut(clipboard); "paste" -> st.paste(clipboard); else -> st.clearSelection() }
                    })
                }
            }
        }
        // Selection handles (not while a formula is edited): drag one to grow or shrink the range. The cell a drag began in keeps its handle until release.
        if (!editingFormula) {
            if (active || startDrag) SelectionHandle(st, false, c, r, w, h, locate, Modifier.align(Alignment.TopStart)) { startDrag = it }
            if ((c == st.endC && r == st.endR) || endDrag) SelectionHandle(st, true, c, r, w, h, locate, Modifier.align(Alignment.BottomEnd)) { endDrag = it }
        }
    }
}

@Composable
private fun SelectionHandle(
    st: SheetState, end: Boolean, c: Int, r: Int, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp,
    locate: (Int, Int, Float, Float) -> Pair<Int, Int>, modifier: Modifier, dragging: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val size = CalcMetrics.resizeHandle
    // The handle sits at a corner of its cell: its own (0,0) is that far from the cell's top-left.
    val ox = if (end) with(density) { (w - size).toPx() } else 0f
    val oy = if (end) with(density) { (h - size).toPx() } else 0f
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
            .testTag(SheetTags.handle(if (end) "end" else "start"))
            .pointerInput(c, r, end, locate) {
                detectDragGestures(
                    onDragStart = { dragging(true) },
                    onDrag = { change, _ ->
                        change.consume()
                        locate(c, r, change.position.x + ox, change.position.y + oy).let { (cc, rr) -> st.handleTo(end, cc, rr) }
                    },
                    onDragEnd = { dragging(false); st.dragEnd() },
                    onDragCancel = { dragging(false); st.dragEnd() },
                )
            },
    )
}

/**
 * The status bar: for the selected NUMBERS (text, empty cells and booleans are ignored; errors are counted, not
 * summed) Sum, Avg, Median, Count (numeric cells, like COUNT), StDev (sample), Min, Max, the confidence intervals of the
 * mean at 67%, 97.5% and 99% as [low, high]. Every figure is rounded for display to at most 2 decimals. The intervals use Student's t below 30 values and the normal z from 30 up, and the
 * bar says which. Numbers are shown in the number format of the first selected number. A tap copies a figure.
 */
@Composable
private fun SheetStatusBar(st: SheetState, clipboard: SheetClipboard) {
    val s = st.selectionStats() ?: return
    val res = fleetResources()
    // the res/ strings this bar formats have one argument each, written %1$s or %1$d
    fun string(name: String) = requireNotNull(res.string(name)) { "res: no string $name" }
    fun string(name: String, arg: Any) = string(name).replace("%1\$", "%").fmt(arg)
    val spread = if (s.format.kind == Format.Kind.DATE) Format.GENERAL else s.format   // a sum or deviation of dates is a count of days
    fun fmt(x: Double, f: Format = s.format) = Fmt.stat(x, f)   // at most 2 decimals, trailing zeros dropped
    val pct = { level: Double -> Fmt.general(level * 100) }
    val items = buildList {
        add(Triple("sum", string("sheet_stat_sum"), fmt(s.sum, spread)))
        add(Triple("avg", string("sheet_stat_avg"), fmt(s.avg)))
        add(Triple("median", string("sheet_stat_median"), fmt(s.median)))
        add(Triple("count", string("sheet_stat_count"), s.n.toString()))   // numeric cells only, right before StDev
        s.stdev?.let { add(Triple("stdev", string("sheet_stat_stdev"), fmt(it, spread))) }
        add(Triple("min", string("sheet_stat_min"), fmt(s.min)))
        add(Triple("max", string("sheet_stat_max"), fmt(s.max)))
        s.ci.forEach { add(Triple("ci_${pct(it.level)}", string("sheet_stat_ci", pct(it.level)), "[" + fmt(it.low) + ", " + fmt(it.high) + "]")) }
        if (s.ci.isNotEmpty()) add(Triple("dist", string("sheet_stat_dist"),
            string(if (s.dist == "t") "sheet_stat_dist_t" else "sheet_stat_dist_z", s.n)))
        if (s.errors > 0) add(Triple("errors", string("sheet_stat_errors"), s.errors.toString()))
    }.let { all -> Stat.barIds(s).mapNotNull { id -> all.firstOrNull { it.first == id } } }   // the order Stat.barIds defines
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).horizontalScroll(rememberScrollState())
            .padding(horizontal = CalcMetrics.small).testTag(SheetTags.STATUS_BAR),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(CalcMetrics.gap),
    ) {
        items.forEach { (id, label, value) ->
            Column(
                Modifier.clickable {
                    clipboard.copyText(label, value)
                    st.message = string("sheet_stat_copied", value)
                }.padding(vertical = CalcMetrics.small).testTag(SheetTags.stat(id)),
            ) {
                Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(value, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

/** The sheet tabs at the bottom: one per sheet, + to add, the selected tab's menu renames, duplicates, deletes and moves it. */
@Composable
private fun SheetTabs(st: SheetState) {
    st.rev // read: the tabs follow add / rename / delete / reorder
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf("") }
    val names = st.wb.sheetNames()
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { st.addSheet() }, modifier = Modifier.probed(SheetTags.ADD_TAB)) { Text("＋") }
        LazyRow(Modifier.weight(1f).probed(SheetTags.TABS)) {
            itemsIndexed(names, key = { _, n -> n }) { i, n ->
                val on = i == st.wb.active
                Box {
                    Text(
                        n, maxLines = 1,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(CalcMetrics.small)
                            .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(CalcMetrics.gap))
                            .combinedClickable(onClick = { st.switchTo(i) }, onLongClick = { st.switchTo(i); menu = true })
                            .padding(horizontal = CalcMetrics.gutter, vertical = CalcMetrics.gap)
                            .testTag(SheetTags.tab(n)),
                    )
                }
            }
        }
        Box {
            TextButton(onClick = { menu = true }, modifier = Modifier.probed(SheetTags.action("tabmenu"))) { Text("⋮") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val cur = st.sheet
                listOf(
                    "rename" to "sheet_rename", "duplicate" to "sheet_duplicate", "delete" to "sheet_delete",
                    "left" to "sheet_move_left", "right" to "sheet_move_right",
                ).forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(fleetString(label)) }, modifier = Modifier.testTag(SheetTags.action("tab_$id")), onClick = {
                        menu = false
                        when (id) {
                            "rename" -> renaming = cur
                            "duplicate" -> st.duplicate(cur)
                            "delete" -> st.delete(cur)
                            "left" -> st.move(cur, -1)
                            "right" -> st.move(cur, 1)
                        }
                    })
                }
            }
        }
    }
    if (renaming.isNotEmpty()) {
        val old = renaming
        NameDialog(fleetString("sheet_rename"), old, { renaming = "" }) { n ->
            st.message = if (st.rename(old, n)) "" else st.wb.nameProblem(n, old).orEmpty()
            renaming = ""
        }
    }
}
