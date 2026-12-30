package com.diegonmarcos.cloudcalc.sheetui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.diegonmarcos.cloudcalc.sheet.A1
import com.diegonmarcos.cloudcalc.sheet.Area
import com.diegonmarcos.cloudcalc.sheet.Clip
import com.diegonmarcos.cloudcalc.sheet.Format
import com.diegonmarcos.cloudcalc.sheet.Refs
import com.diegonmarcos.cloudcalc.sheet.Stat
import com.diegonmarcos.cloudcalc.sheet.Stats
import com.diegonmarcos.cloudcalc.sheet.Workbook
import com.diegonmarcos.fleet.platform.KvStore

/** Workbooks on the device, one JSON document per workbook. The APK: a file each in app-private storage; the browser: a key each. */
interface SheetFiles {
    fun names(): List<String>
    fun read(name: String): String?
    fun write(name: String, json: String)
    fun delete(name: String)
    var lastName: String

    companion object {
        const val EXT = ".cloudsheet.json"
        const val DEFAULT = "Workbook"
        const val LAST = "sheet_last"
        fun safe(n: String): String = n.trim().replace(Regex("[^A-Za-z0-9 _.()-]"), "_").ifBlank { DEFAULT }
    }
}

/** [SheetFiles] over a key/value store (the browser's localStorage): the same names and documents as the APK's files. */
class KvSheetFiles(private val kv: KvStore) : SheetFiles {
    private fun key(name: String) = SheetFiles.safe(name) + SheetFiles.EXT
    override fun names(): List<String> = kv.keys().filter { it.endsWith(SheetFiles.EXT) }.map { it.removeSuffix(SheetFiles.EXT) }.sorted()
    override fun read(name: String): String? = kv.getString(key(name))
    override fun write(name: String, json: String) = kv.putString(key(name), json)
    override fun delete(name: String) = kv.remove(key(name))
    override var lastName: String
        get() = kv.getString(SheetFiles.LAST) ?: SheetFiles.DEFAULT
        set(v) = kv.putString(SheetFiles.LAST, v)
}

/** The ClipData label of this app's copies: item 1 then holds the raw cells (formulas). */
const val CLIP_LABEL = "cloudcalc-sheet"

/** The device clipboard as the Sheet page uses it. */
interface SheetClipboard {
    /** A copy of cells: [tsv] the values, for other spreadsheets; [formulas] the raw cells, for this app where the clipboard carries both. */
    fun set(tsv: String, formulas: String)
    fun copyText(label: String, text: String)
    /** Hands [onResult] the clipboard's text and this app's own raw cells; null where there is none or it cannot be read. */
    fun read(onResult: (text: String?, ours: String?) -> Unit)
}

/** What the Sheet page and the AI tools share: the workbook, the selection, the clipboard and the files. */
class SheetState(val files: SheetFiles) {
    var wb = Workbook()
        private set
    /** Bumped on every change: composables read it so they redraw. */
    var rev by mutableIntStateOf(0)
        private set
    var name by mutableStateOf(files.lastName)
        private set
    var anchorC by mutableIntStateOf(0)
    var anchorR by mutableIntStateOf(0)
    var endC by mutableIntStateOf(0)
    var endR by mutableIntStateOf(0)
    /** While on, a tap extends the range instead of moving the cell. */
    var extend by mutableStateOf(false)
    var message by mutableStateOf("")
    private var clip: Clip? = null
    /** The long-press menu on the selection (Copy, Cut, Paste, Clear) is open. */
    var cellMenu by mutableStateOf(false)
    private var pressOnSel: Pair<Int, Int>? = null
    private var pressMoved = false
    private var clipTsv: String = ""

    init {
        files.read(name)?.let { wb.load(it) }
    }

    val sheet: String get() = wb.current.name
    val area: Area get() = Area(minOf(anchorC, endC), minOf(anchorR, endR), maxOf(anchorC, endC), maxOf(anchorR, endR))

    fun bump() { rev++ }

    fun select(c: Int, r: Int) {
        if (extend) { endC = c; endR = r } else { anchorC = c; anchorR = r; endC = c; endR = r }
        bump()
    }

    fun selectArea(a: Area) { anchorC = a.c1; anchorR = a.r1; endC = a.c2; endR = a.r2; bump() }
    fun selectRow(r: Int) = if (extend) { endR = r; endC = A1.MAX_COLS - 1; bump() } else selectArea(Area(0, r, A1.MAX_COLS - 1, r))
    fun selectCol(c: Int) = if (extend) { endC = c; endR = A1.MAX_ROWS - 1; bump() } else selectArea(Area(c, 0, c, A1.MAX_ROWS - 1))

    /** The edit bar's content for the active cell: the raw text, formulas included. */
    fun editText(): String = wb.raw(sheet, anchorC, anchorR)

    /** Enter [text] in the active cell and step down, as Enter does in a spreadsheet. */
    fun commit(text: String) {
        wb.set(sheet, anchorC, anchorR, text)
        anchorR = minOf(anchorR + 1, A1.MAX_ROWS - 1); endC = anchorC; endR = anchorR
        bump()
    }

    // ── the edit bar and point-and-click references ──────────────────────────────────────────

    /** The edit bar's text and caret. Outside an edit it mirrors [editText]; in one it is the user's. */
    var draft by mutableStateOf(TextFieldValue(""))
        private set
    /** True from the first keystroke (or focus) in the edit bar until Enter, the check mark, the cross or a tap that abandons it. */
    var editing by mutableStateOf(false)
        private set
    /** The cell being edited, fixed when the edit began: a tap on another cell or sheet is a reference, not a move. */
    private var editSheet = ""
    private var editC = 0
    private var editR = 0
    /** The span the last tap or drag step inserted (Refs.Edit.last); a plain field: only the next insertion reads it. */
    private var lastInsert: IntRange? = null
    private var pointStart: Pair<Int, Int>? = null

    /** A formula is being edited: taps on the grid point at cells; the status bar steps aside. */
    val formulaEditing: Boolean get() = editing && Refs.isFormula(draft.text)
    /** The sheet the formula being edited lives on (a reference to another sheet is written Sheet2!A1). */
    val editingSheet: String get() = editSheet

    /** Show the active cell's raw text in the edit bar (when not mid-edit). */
    fun syncDraft() { if (!editing) draft = TextFieldValue(editText()) }

    fun beginEdit() {
        if (editing) return
        editing = true; editSheet = sheet; editC = anchorC; editR = anchorR; lastInsert = null
    }

    /** The user typed or moved the caret in the edit bar. */
    fun type(v: TextFieldValue) {
        beginEdit()
        if (v.text != draft.text) lastInsert = null
        draft = v
    }

    private fun draftEdit() = Refs.Edit(draft.text, draft.selection.min, draft.selection.max, lastInsert)

    /** Insert [area]'s address at the caret (or in place of the last inserted one); false when a reference cannot stand there. */
    fun pointInsert(area: Area): Boolean {
        val e = draftEdit()
        if (!formulaEditing || !Refs.canInsert(e)) return false
        val n = Refs.insert(e, Refs.ref(area, if (sheet != editSheet) sheet else null))
        draft = TextFieldValue(n.text, TextRange(n.start))
        lastInsert = n.last
        return true
    }

    /**
     * A tap on cell (c, r). While a formula is edited it inserts the address; when no reference can stand at the
     * caret the formula is committed first (as Excel does) and the tap selects. Any other edit is abandoned (it is
     * discarded, as before), and the tap selects.
     */
    fun tapCell(c: Int, r: Int) {
        if (formulaEditing) {
            if (pointInsert(Area(c, r, c, r))) return
            commitEdit()
        } else if (editing) cancelEdit()
        select(c, r)
    }

    /** A long press on (c, r) starts a drag: it extends the selection, or while a formula is edited grows a range reference. */
    fun dragBegin(c: Int, r: Int) {
        if (formulaEditing) {
            pointStart = if (pointInsert(Area(c, r, c, r))) c to r else null
        } else {
            if (editing) cancelEdit()
            pointStart = null
            pressMoved = false
            // A long press INSIDE the selection keeps it: released without moving, it opens the selection menu.
            if (area.contains(c, r)) { pressOnSel = c to r; return }
            pressOnSel = null
            anchorC = c; anchorR = r; endC = c; endR = r
        }
    }

    fun dragTo(c: Int, r: Int) {
        val p = pointStart
        if (formulaEditing && p != null) pointInsert(Area(minOf(p.first, c), minOf(p.second, r), maxOf(p.first, c), maxOf(p.second, r)))
        else if (!formulaEditing) {
            val s = pressOnSel
            if (s != null && !pressMoved) {
                if (s == (c to r)) return
                pressMoved = true; anchorC = s.first; anchorR = s.second   // it moved: a new range drag from the pressed cell
            }
            endC = c; endR = r
        }
    }

    fun dragEnd() {
        if (pressOnSel != null && !pressMoved && !formulaEditing) cellMenu = true
        pressOnSel = null; pressMoved = false; pointStart = null; bump()
    }

    /** A selection handle moved to (c, r): the start handle moves the anchor, the end handle the other corner. */
    fun handleTo(end: Boolean, c: Int, r: Int) {
        if (end) { endC = c; endR = r } else { anchorC = c; anchorR = r }
    }

    private fun backToEditCell() {
        val i = wb.sheetNames().indexOf(editSheet)
        if (i >= 0 && wb.active != i) wb.select(i)
        anchorC = editC; anchorR = editR; endC = editC; endR = editR
    }

    /** Enter / the check mark: the draft goes to the cell the edit began on, wherever the user looked meanwhile. */
    fun commitEdit() {
        val text = draft.text
        if (editing) backToEditCell()
        editing = false; lastInsert = null; pointStart = null
        commit(text)
        draft = TextFieldValue(editText())
    }

    /** The cross: forget the draft and show the cell as it is. */
    fun cancelEdit() {
        if (editing) backToEditCell()
        editing = false; lastInsert = null; pointStart = null
        draft = TextFieldValue(editText())
        bump()
    }

    // ── the status bar ───────────────────────────────────────────────────────────────────────

    /** Stats of the selected numbers; null while a formula is edited or when the selection holds none. */
    fun selectionStats(): Stats? {
        rev
        return if (formulaEditing) null else Stat.ofArea(wb, sheet, area)
    }

    fun undo() { if (wb.undo()) bump() }
    fun redo() { if (wb.redo()) bump() }
    fun clearSelection() { wb.clear(sheet, area); bump() }
    fun applyFormat(f: Format) { wb.setFormat(sheet, area, f); bump() }

    fun insertRow() { wb.insertRows(sheet, area.r1, area.rows); bump() }
    fun deleteRow() { wb.deleteRows(sheet, area.r1, area.rows); bump() }
    fun insertCol() { wb.insertCols(sheet, area.c1, area.cols); bump() }
    fun deleteCol() { wb.deleteCols(sheet, area.c1, area.cols); bump() }

    /** The header long-press menu: "row" or "col" while open, "" closed. */
    var headerMenu by mutableStateOf("")
    /** A long press on row header [r]: keeps a multi-row selection that holds it, else selects the row; opens the row menu. */
    fun longPressRow(r: Int) {
        if (formulaEditing) return
        val a = area
        if (!(r in a.r1..a.r2 && a.c1 == 0 && a.c2 == A1.MAX_COLS - 1)) selectArea(Area(0, r, A1.MAX_COLS - 1, r))
        headerMenu = "row"
    }
    fun longPressCol(c: Int) {
        if (formulaEditing) return
        val a = area
        if (!(c in a.c1..a.c2 && a.r1 == 0 && a.r2 == A1.MAX_ROWS - 1)) selectArea(Area(c, 0, c, A1.MAX_ROWS - 1))
        headerMenu = "col"
    }
    /** Insert as many rows as are selected, above or below them; the selection follows the original rows. */
    fun insertRowsAbove() { val a = area; wb.insertRows(sheet, a.r1, a.rows); selectArea(Area(a.c1, a.r1 + a.rows, a.c2, a.r2 + a.rows)) }
    fun insertRowsBelow() { val a = area; wb.insertRows(sheet, a.r2 + 1, a.rows); bump() }
    fun insertColsLeft() { val a = area; wb.insertCols(sheet, a.c1, a.cols); selectArea(Area(a.c1 + a.cols, a.r1, a.c2 + a.cols, a.r2)) }
    fun insertColsRight() { val a = area; wb.insertCols(sheet, a.c2 + 1, a.cols); bump() }

    fun resizeCol(c: Int, dp: Int) { wb.setColWidth(sheet, c, dp); bump() }
    fun resizeRow(r: Int, dp: Int) { wb.setRowHeight(sheet, r, dp); bump() }

    // sheets
    fun switchTo(i: Int) { if (editing && !formulaEditing) editing = false; wb.select(i); anchorC = 0; anchorR = 0; endC = 0; endR = 0; bump() }
    fun addSheet() { wb.addSheet(); bump() }
    fun rename(old: String, new: String): Boolean = wb.renameSheet(old, new).also { bump() }
    fun duplicate(n: String) { wb.duplicateSheet(n); bump() }
    fun delete(n: String): Boolean = wb.deleteSheet(n).also { bump() }
    fun move(n: String, delta: Int) { val i = wb.sheetNames().indexOf(n); if (i >= 0) { wb.moveSheet(n, i + delta); bump() } }

    // clipboard
    fun copy(clipboard: SheetClipboard) {
        val a = area.let { Area(it.c1, it.r1, minOf(it.c2, usedCols()), minOf(it.r2, usedRows())) }
        clip = wb.copy(sheet, a)
        clipTsv = wb.toTsv(sheet, a)
        clipboard.set(clipTsv, wb.toTsv(sheet, a, formulas = true))
    }

    /** Copy, then clear the range at once (one undo step brings the cells back). */
    fun cut(clipboard: SheetClipboard) { copy(clipboard); clearSelection() }

    fun paste(clipboard: SheetClipboard) = clipboard.read { text, ours ->
        val c = clip
        val a = if (c != null && (text == null || text == clipTsv)) wb.paste(sheet, area.c1, area.r1, c)
        else if (ours != null && text == clipTsv) wb.pasteText(sheet, area.c1, area.r1, ours)
        else if (!text.isNullOrEmpty()) wb.pasteText(sheet, area.c1, area.r1, text) else return@read
        selectArea(a)
    }

    private fun usedCols() = maxOf(wb.extent(sheet).first, area.c1)
    private fun usedRows() = maxOf(wb.extent(sheet).second, area.r1)

    // files
    fun save() { files.write(name, wb.toJson()); files.lastName = name }
    fun saveAs(n: String) { name = SheetFiles.safe(n); save() }

    fun open(n: String): Boolean {
        val json = files.read(n) ?: return false
        val fresh = Workbook()
        if (!fresh.load(json)) return false
        save()
        wb = fresh; name = n; files.lastName = n; editing = false
        anchorC = 0; anchorR = 0; endC = 0; endR = 0
        bump(); return true
    }

    fun newWorkbook(n: String) {
        save()
        wb = Workbook(); name = SheetFiles.safe(n); files.lastName = name; editing = false
        anchorC = 0; anchorR = 0; endC = 0; endR = 0
        save(); bump()
    }

    fun exportCsv(): String = wb.exportCsv(sheet)
    fun importCsv(text: String) { wb.importCsv(sheet, text); bump() }
    fun exportJson(): String = wb.toJson()
    fun importJson(text: String): Boolean = wb.load(text).also { if (it) bump() }
}
