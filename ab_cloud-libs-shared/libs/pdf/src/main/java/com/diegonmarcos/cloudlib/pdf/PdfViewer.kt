package com.diegonmarcos.cloudlib.pdf

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import com.diegonmarcos.superapp.uikit.KitDensity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import android.widget.Toast
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object PdfViewerTags {
    const val LIST = "pdf_list"
    fun page(i: Int) = "pdf_page_$i"
    fun tool(id: String, page: Int) = "pdf_tool_${id}_$page"
    const val FORM = "pdf_form"
    fun mark(page: Int) = "pdf_mark_$page"
    const val FORM_LIST = "pdf_form_list"
    const val MERGE = "pdf_merge"
    const val SPLIT = "pdf_split"
    const val SPLIT_RANGES = "pdf_split_ranges"
    const val SPLIT_ONE = "pdf_split_one"
    const val SPLIT_EACH = "pdf_split_each"
    const val SPLIT_EVERY = "pdf_split_every"
    const val SIGN = "pdf_sign"
    const val SIGN_PAD = "pdf_sign_pad"
    const val SIGN_CLEAR = "pdf_sign_clear"
    const val SIGN_OK = "pdf_sign_ok"
    const val FORM_APPLY = "pdf_form_apply"
    fun field(name: String) = "pdf_field_$name"
    const val ERROR = "pdf_error"
}

/** The words of the viewer; the host passes its translation. */
data class PdfLabels(
    val cannotOpen: String = "Cannot open this PDF",
    val ink: String = "Draw",
    val inkDone: String = "Done",
    val note: String = "Note",
    val text: String = "Text",
    val delete: String = "Delete page",
    val up: String = "Move up",
    val down: String = "Move down",
    val rotate: String = "Rotate",
    val form: String = "Fill form",
    val ok: String = "OK",
    val cancel: String = "Cancel",
    val pageOf: String = "Page %1\$d of %2\$d",
    val noForm: String = "This PDF has no form fields",
    val highlight: String = "Highlight",
    val underline: String = "Underline",
    val strikeOut: String = "Strikethrough",
    val markNone: String = "No text there: drag across the words to mark",
    val markFailed: String = "Cannot mark this text",
    val formRequired: String = "Fill the required fields: %1\$s",
    val formFilled: String = "Fields filled: %1\$d",
    val formUnchanged: String = "Nothing changed",
    val choose: String = "Choose…",
    val merge: String = "Merge…",
    val split: String = "Split or extract…",
    val splitTitle: String = "Pages to take",
    val splitHint: String = "Pages 1 to %1\$d, for example 1-3, 5, 8-",
    val splitOne: String = "One file",
    val splitEach: String = "One file per range",
    val splitEvery: String = "Every page on its own",
    val rangesBad: String = "Use page numbers from 1 to %1\$d, like 1-3, 5",
    val merged: String = "Pages added: %1\$d",
    val mergeFailed: String = "Cannot merge: %1\$s",
    val splitSaved: String = "Files saved: %1\$d",
    val splitFailed: String = "Cannot save the pages: %1\$s",
    val cancelled: String = "Cancelled",
    val unreadable: String = "the file cannot be read",
    val unwritable: String = "the place cannot be written",
    val sign: String = "Sign…",
    val signTitle: String = "Draw your signature",
    val signClear: String = "Clear",
    val signPlace: String = "Tap where the signature goes",
    val signEmpty: String = "Draw your signature first",
    val signed: String = "Signature added",
    val signFailed: String = "Cannot sign: %1\$s",
)

/** #2059 the viewer's words from libs:pdf's own resources (values/ and values-es/), so a host gets them translated without passing any. */
@Composable
fun rememberPdfLabels(): PdfLabels = PdfLabels(
    cannotOpen = stringResource(R.string.pdf_cannot_open),
    ink = stringResource(R.string.pdf_tool_ink),
    inkDone = stringResource(R.string.pdf_tool_ink_done),
    note = stringResource(R.string.pdf_tool_note),
    text = stringResource(R.string.pdf_tool_text),
    delete = stringResource(R.string.pdf_tool_delete),
    up = stringResource(R.string.pdf_tool_up),
    down = stringResource(R.string.pdf_tool_down),
    rotate = stringResource(R.string.pdf_tool_rotate),
    form = stringResource(R.string.pdf_form),
    ok = stringResource(R.string.pdf_ok),
    cancel = stringResource(R.string.pdf_cancel),
    pageOf = stringResource(R.string.pdf_page_of),
    noForm = stringResource(R.string.pdf_no_form),
    highlight = stringResource(R.string.pdf_tool_highlight),
    underline = stringResource(R.string.pdf_tool_underline),
    strikeOut = stringResource(R.string.pdf_tool_strike),
    markNone = stringResource(R.string.pdf_mark_none),
    markFailed = stringResource(R.string.pdf_mark_failed),
    formRequired = stringResource(R.string.pdf_form_required),
    formFilled = stringResource(R.string.pdf_form_filled),
    formUnchanged = stringResource(R.string.pdf_form_unchanged),
    choose = stringResource(R.string.pdf_choose),
    merge = stringResource(R.string.pdf_merge),
    split = stringResource(R.string.pdf_split),
    splitTitle = stringResource(R.string.pdf_split_title),
    splitHint = stringResource(R.string.pdf_split_hint),
    splitOne = stringResource(R.string.pdf_split_one),
    splitEach = stringResource(R.string.pdf_split_each),
    splitEvery = stringResource(R.string.pdf_split_every),
    rangesBad = stringResource(R.string.pdf_ranges_bad),
    merged = stringResource(R.string.pdf_merged),
    mergeFailed = stringResource(R.string.pdf_merge_failed),
    splitSaved = stringResource(R.string.pdf_split_saved),
    splitFailed = stringResource(R.string.pdf_split_failed),
    cancelled = stringResource(R.string.pdf_cancelled),
    unreadable = stringResource(R.string.pdf_unreadable),
    unwritable = stringResource(R.string.pdf_unwritable),
    sign = stringResource(R.string.pdf_sign),
    signTitle = stringResource(R.string.pdf_sign_title),
    signClear = stringResource(R.string.pdf_sign_clear),
    signPlace = stringResource(R.string.pdf_sign_place),
    signEmpty = stringResource(R.string.pdf_sign_empty),
    signed = stringResource(R.string.pdf_signed),
    signFailed = stringResource(R.string.pdf_sign_failed),
)

private enum class Tap { None, Note, Text }

/**
 * Shows [file] page by page with the platform PdfRenderer. With [editing] on, every page gets its tools: draw (ink), note and text
 * (tap the page, type), rotate, move and delete, and the Form button fills the text fields. Each edit is applied to the file with
 * PdfBox-Android and the pages are reloaded, so what is on screen is what is on disk.
 */
@Composable
fun PdfViewer(file: File, editing: Boolean, modifier: Modifier = Modifier, labels: PdfLabels = rememberPdfLabels()) {
    val context = LocalContext.current
    var revision by remember(file) { mutableIntStateOf(0) }
    val pages = remember(file, revision) { runCatching { PdfPages(file, context.applicationContext) }.getOrNull() }  // #2059 pdfium: annotations show
    DisposableEffect(pages) { onDispose { pages?.close() } }
    LaunchedEffect(Unit) { runCatching { PDFBoxResourceLoader.init(context.applicationContext) } }
    var formOpen by remember(file) { mutableStateOf(false) }

    fun edit(block: (PdfEditSession) -> Unit) {
        runCatching { PdfEditSession.edit(file, block) }
        revision++
    }

    // #2059 text markup: the drag's corners (fractions of the shown page) become PDF points; the text under them is marked off the
    // main thread. Nothing under the drag, or a failed write, says so instead of doing nothing.
    val scope = rememberCoroutineScope()
    fun mark(index: Int, kind: PdfMarkupKind, a: Offset, b: Offset) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    var marked: String? = null
                    PdfEditSession.edit(file) { s ->
                        val ps = s.pageSize(index)
                        marked = s.markSelection(index, kind, PdfGeometry.toPdf(a.x, a.y, ps), PdfGeometry.toPdf(b.x, b.y, ps))
                    }
                    marked
                }
            }
            outcome.onSuccess { marked ->
                if (marked == null) Toast.makeText(context, labels.markNone, Toast.LENGTH_SHORT).show() else revision++
            }.onFailure { Toast.makeText(context, labels.markFailed, Toast.LENGTH_SHORT).show() }
        }
    }

    // #2059 merge, split and extract. Merge appends a PDF the person picks; split and extract write new files where they choose
    // (one file, or one per range into a folder). Every outcome is said: pages added, files saved, or why not.
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val merge = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult say(labels.cancelled)
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException(labels.unreadable)
                    var added = 0
                    PdfEditSession.open(file).use { s -> added = s.append(bytes); file.writeBytes(s.save()) }
                    added
                }
            }
            outcome.onSuccess { revision++; say(String.format(labels.merged, it)) }
                .onFailure { say(String.format(labels.mergeFailed, it.message ?: it.javaClass.simpleName)) }
        }
    }
    var splitOpen by remember(file) { mutableStateOf(false) }
    var pendingRanges by remember(file) { mutableStateOf<List<IntRange>>(emptyList()) }
    fun writeParts(produce: () -> List<Pair<String, ByteArray>>, open: (String) -> java.io.OutputStream?) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { val parts = produce(); parts.forEach { (name, bytes) -> (open(name) ?: throw java.io.IOException(labels.unwritable)).use { it.write(bytes) } }; parts.size }
            }
            outcome.onSuccess { say(String.format(labels.splitSaved, it)) }
                .onFailure { say(String.format(labels.splitFailed, it.message ?: it.javaClass.simpleName)) }
        }
    }
    val saveOne = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult say(labels.cancelled)
        val ranges = pendingRanges
        writeParts({ listOf("" to PdfEditSession.open(file).use { s -> s.extract(ranges.flatMap { it.toList() }) }) }) { context.contentResolver.openOutputStream(uri, "wt") }
    }
    val saveEach = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@rememberLauncherForActivityResult say(labels.cancelled)
        val ranges = pendingRanges
        val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        writeParts({ PdfEditSession.open(file).use { s -> s.split(ranges) }.mapIndexed { i, bytes -> PdfRanges.partName(file.name, i, ranges[i]) to bytes } }) { name ->
            android.provider.DocumentsContract.createDocument(context.contentResolver, dir, "application/pdf", name)?.let { context.contentResolver.openOutputStream(it) }
        }
    }

    // #2059 sign: draw on a pad, then tap the page where it goes. The pad strokes (pad pixels, y down) are fitted into a box 30% of
    // the page wide at the tap and saved as a printable stamp.
    var signOpen by remember(file) { mutableStateOf(false) }
    var signature by remember(file) { mutableStateOf<Pair<List<List<PdfPoint>>, IntSize>?>(null) }
    fun place(index: Int, at: Offset) {
        val (strokes, pad) = signature ?: return say(labels.signEmpty)
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    var placed = false
                    PdfEditSession.edit(file) { s ->
                        val ps = s.pageSize(index)
                        val c = PdfGeometry.toPdf(at.x, at.y, ps)
                        val box = PdfSignature.placement(c.x, c.y, ps.width, pad.width.toFloat(), pad.height.toFloat())
                        placed = s.addSignature(index, strokes, box[0], box[1], box[2], box[3])
                    }
                    placed
                }
            }
            outcome.onSuccess { placed -> if (placed) { signature = null; revision++; say(labels.signed) } else say(labels.signEmpty) }
                .onFailure { say(String.format(labels.signFailed, it.message ?: it.javaClass.simpleName)) }
        }
    }

    if (pages == null) {
        Text(labels.cannotOpen, modifier.padding(KitDensity.large).testTag(PdfViewerTags.ERROR), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(modifier.fillMaxSize()) {
        if (editing) {
            Row(Modifier.fillMaxWidth().padding(horizontal = KitDensity.rowPadH, vertical = KitDensity.rowPadV / 2), horizontalArrangement = Arrangement.End) {
                Text(
                    labels.form,
                    Modifier.testTag(PdfViewerTags.FORM).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { formOpen = true }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    labels.merge,
                    Modifier.testTag(PdfViewerTags.MERGE).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { merge.launch(arrayOf("application/pdf")) }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    labels.split,
                    Modifier.testTag(PdfViewerTags.SPLIT).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { splitOpen = true }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    if (signature != null) labels.signPlace else labels.sign,
                    Modifier.testTag(PdfViewerTags.SIGN).clip(RoundedCornerShape(KitDensity.small))
                        .background(if (signature != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { if (signature != null) { signature = null; say(labels.cancelled) } else signOpen = true }
                        .padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = if (signature != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
            LazyColumn(Modifier.fillMaxSize().testTag(PdfViewerTags.LIST), verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                itemsIndexed(List(pages.count) { it }, key = { _, i -> "$revision-$i" }) { _, i ->
                    PdfPageItem(pages, i, widthPx, editing, labels, count = pages.count, onEdit = ::edit, onMark = ::mark, signing = signature != null, onPlace = ::place)
                }
            }
        }
    }
    if (signOpen) SignaturePad(labels, onDismiss = { signOpen = false }, onEmpty = { say(labels.signEmpty) }) { strokes, pad ->
        signOpen = false
        signature = strokes to pad
        say(labels.signPlace)
    }
    if (splitOpen) SplitDialog(pages.count, labels, onDismiss = { splitOpen = false }) { ranges, each ->
        splitOpen = false
        pendingRanges = ranges
        if (each) saveEach.launch(null) else saveOne.launch(file.name.removeSuffix(".pdf") + "-pages.pdf")
    }
    if (formOpen) FormDialog(file, labels, onDismiss = { formOpen = false }, onApply = { values ->
        formOpen = false
        // #2059 say what happened: nothing changed, or how many fields were written.
        if (values.isEmpty()) Toast.makeText(context, labels.formUnchanged, Toast.LENGTH_SHORT).show()
        else {
            var filled = 0
            edit { filled = it.fillForm(values).size }
            Toast.makeText(context, String.format(labels.formFilled, filled), Toast.LENGTH_SHORT).show()
        }
    })
}

@Composable
private fun PdfPageItem(
    pages: PdfPages, index: Int, widthPx: Int, editing: Boolean, labels: PdfLabels, count: Int,
    onEdit: ((PdfEditSession) -> Unit) -> Unit, onMark: (Int, PdfMarkupKind, Offset, Offset) -> Unit,
    signing: Boolean = false, onPlace: (Int, Offset) -> Unit = { _, _ -> },
) {
    var bitmap by remember(pages, index, widthPx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pages, index, widthPx) { bitmap = withContext(Dispatchers.IO) { runCatching { pages.render(index, widthPx) }.getOrNull() } }
    var inking by remember(index) { mutableStateOf(false) }
    var tap by remember(index) { mutableStateOf(Tap.None) }
    var pending by remember(index) { mutableStateOf<Offset?>(null) }
    val strokes = remember(index) { mutableStateListOf<List<Offset>>() }
    var shown by remember(index) { mutableStateOf(IntSize.Zero) }
    var marking by remember(index) { mutableStateOf<PdfMarkupKind?>(null) }
    var dragFrom by remember(index) { mutableStateOf<Offset?>(null) }
    var dragTo by remember(index) { mutableStateOf<Offset?>(null) }
    fun toggleMark(kind: PdfMarkupKind) { marking = if (marking == kind) null else kind; inking = false; tap = Tap.None }

    Column(Modifier.fillMaxWidth()) {
        Text(String.format(labels.pageOf, index + 1, count), Modifier.padding(horizontal = KitDensity.rowPadH), fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (editing) {
            Row(Modifier.padding(horizontal = KitDensity.rowPadH), horizontalArrangement = Arrangement.spacedBy(KitDensity.rowPadH / 2), verticalAlignment = Alignment.CenterVertically) {
                PageTool("ink", index, Icons.Filled.Draw, labels.ink, inking) {
                    if (inking && strokes.isNotEmpty() && shown.width > 0) {
                        val drawn = strokes.map { s -> s.map { o -> o.x / shown.width to o.y / shown.height } }
                        strokes.clear()
                        onEdit { s -> val ps = s.pageSize(index); s.addInk(index, drawn.map { st -> st.map { (u, v) -> PdfGeometry.toPdf(u, v, ps) } }) }
                    }
                    inking = !inking
                    tap = Tap.None
                    marking = null
                }
                PageTool("note", index, Icons.Filled.StickyNote2, labels.note, tap == Tap.Note) { tap = if (tap == Tap.Note) Tap.None else Tap.Note; inking = false; marking = null }
                PageTool("text", index, Icons.Filled.TextFields, labels.text, tap == Tap.Text) { tap = if (tap == Tap.Text) Tap.None else Tap.Text; inking = false; marking = null }
                PageTool("highlight", index, Icons.Filled.BorderColor, labels.highlight, marking == PdfMarkupKind.Highlight) { toggleMark(PdfMarkupKind.Highlight) }
                PageTool("underline", index, Icons.Filled.FormatUnderlined, labels.underline, marking == PdfMarkupKind.Underline) { toggleMark(PdfMarkupKind.Underline) }
                PageTool("strike", index, Icons.Filled.FormatStrikethrough, labels.strikeOut, marking == PdfMarkupKind.StrikeOut) { toggleMark(PdfMarkupKind.StrikeOut) }
                PageTool("rotate", index, Icons.Filled.RotateRight, labels.rotate, false) { onEdit { it.rotatePage(index) } }
                PageTool("up", index, Icons.Filled.ArrowUpward, labels.up, false) { if (index > 0) onEdit { it.movePage(index, index - 1) } }
                PageTool("down", index, Icons.Filled.ArrowDownward, labels.down, false) { if (index < count - 1) onEdit { it.movePage(index, index + 1) } }
                PageTool("delete", index, Icons.Filled.Delete, labels.delete, false) { if (count > 1) onEdit { it.deletePage(index) } }
            }
        }
        val bmp = bitmap
        if (bmp != null) {
            Box(Modifier.fillMaxWidth().testTag(PdfViewerTags.page(index))) {
                Image(
                    bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().pointerInput(index, tap, signing) {
                        if (signing) detectTapGestures { onPlace(index, Offset(it.x / size.width, it.y / size.height)) }
                        else if (tap != Tap.None) detectTapGestures { pending = it }
                    },
                )
                if (editing && inking) {
                    Canvas(
                        Modifier.matchParentSize().pointerInput(index) {
                            var current = ArrayList<Offset>()
                            detectDragGestures(
                                onDragStart = { current = arrayListOf(it); strokes.add(current.toList()) },
                                onDrag = { change, _ ->
                                    current.add(change.position)
                                    strokes[strokes.size - 1] = current.toList()
                                },
                            )
                        },
                    ) {
                        for (s in strokes) {
                            val path = Path()
                            s.forEachIndexed { k, o -> if (k == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                            drawPath(path, SolidColor(INK_PREVIEW), style = Stroke(width = KitDensity.rule.toPx() * 2, cap = StrokeCap.Round))
                        }
                    }
                }
                val kind = marking
                if (editing && kind != null) {
                    // #2059 drag across the words: the rectangle is previewed, and on release its text is marked.
                    Canvas(
                        Modifier.matchParentSize().testTag(PdfViewerTags.mark(index)).pointerInput(index, kind) {
                            detectDragGestures(
                                onDragStart = { dragFrom = it; dragTo = it },
                                onDrag = { change, _ -> dragTo = change.position },
                                onDragEnd = {
                                    val a = dragFrom; val b = dragTo
                                    dragFrom = null; dragTo = null
                                    if (a != null && b != null && size.width > 0 && size.height > 0) {
                                        onMark(index, kind, Offset(a.x / size.width, a.y / size.height), Offset(b.x / size.width, b.y / size.height))
                                    }
                                },
                                onDragCancel = { dragFrom = null; dragTo = null },
                            )
                        },
                    ) {
                        val a = dragFrom; val b = dragTo
                        if (a != null && b != null) {
                            drawRect(MARK_PREVIEW, topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)), size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)))
                        }
                    }
                }
            }
            LaunchedEffect(bmp) { shown = IntSize(bmp.width, bmp.height) }
        } else {
            Box(Modifier.fillMaxWidth().height(KitDensity.avatar * 4))
        }
    }
    val at = pending
    if (at != null && tap != Tap.None && shown.width > 0) {
        TextDialog(if (tap == Tap.Note) labels.note else labels.text, labels, onDismiss = { pending = null }) { text ->
            val kind = tap
            pending = null
            onEdit { s ->
                val p = PdfGeometry.toPdf(at.x / shown.width, at.y / shown.height, s.pageSize(index))
                if (kind == Tap.Note) s.addNote(index, p.x, p.y, text) else s.addText(index, p.x, p.y, text)
            }
        }
    }
}

private val INK_PREVIEW = Color(0xFF000000.toInt() or PdfEditSession.DEFAULT_INK)
private val MARK_PREVIEW = Color(0x553F51B5)
private val SIGN_PREVIEW = Color(0xFF000000.toInt() or PdfSignature.DEFAULT_RGB)

@Composable
private fun PageTool(id: String, page: Int, icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.testTag(PdfViewerTags.tool(id, page)).clip(RoundedCornerShape(KitDensity.small))
            .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick).padding(KitDensity.rowPadV),
    ) {
        Icon(icon, contentDescription = label, Modifier.size(KitDensity.glyph - KitDensity.small), tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TextDialog(title: String, labels: PdfLabels, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = KitDensity.title) },
        text = { BasicTextField(text, { text = it }, Modifier.fillMaxWidth(), textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = KitDensity.body), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)) },
        confirmButton = { Text(labels.ok, Modifier.clickable { if (text.isNotBlank()) onOk(text) }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary) },
        dismissButton = { Text(labels.cancel, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

/** #2059 the signature pad: draw with a finger, Clear starts again, OK hands the strokes (pad pixels) and the pad's size back. */
@Composable
private fun SignaturePad(labels: PdfLabels, onDismiss: () -> Unit, onEmpty: () -> Unit, onDone: (List<List<PdfPoint>>, IntSize) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var pad by remember { mutableStateOf(IntSize.Zero) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(labels.signTitle, fontSize = KitDensity.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                Canvas(
                    Modifier.fillMaxWidth().height(KitDensity.avatar * 4).testTag(PdfViewerTags.SIGN_PAD)
                        .background(Color.White).onSizeChanged { pad = it }
                        .pointerInput(Unit) {
                            var current = ArrayList<Offset>()
                            detectDragGestures(
                                onDragStart = { current = arrayListOf(it); strokes.add(current.toList()) },
                                onDrag = { change, _ -> current.add(change.position); strokes[strokes.size - 1] = current.toList() },
                            )
                        },
                ) {
                    for (st in strokes) {
                        val path = Path()
                        st.forEachIndexed { k, o -> if (k == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                        drawPath(path, SolidColor(SIGN_PREVIEW), style = Stroke(width = KitDensity.rule.toPx() * 2, cap = StrokeCap.Round))
                    }
                }
                Text(labels.signClear, Modifier.testTag(PdfViewerTags.SIGN_CLEAR).clickable { strokes.clear() }.padding(vertical = KitDensity.rowPadV / 2), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            Text(labels.ok, Modifier.testTag(PdfViewerTags.SIGN_OK).clickable {
                if (strokes.isEmpty() || pad.width == 0) onEmpty() else onDone(strokes.map { st -> st.map { PdfPoint(it.x, it.y) } }, pad)
            }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
        },
        dismissButton = { Text(labels.cancel, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

/** #2059 which pages to take ("1-3, 5, 8-"), then one file or one file per range; "every page" fills in a split into single pages. */
@Composable
private fun SplitDialog(count: Int, labels: PdfLabels, onDismiss: () -> Unit, onSave: (List<IntRange>, Boolean) -> Unit) {
    var text by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    fun go(each: Boolean) {
        val ranges = PdfRanges.parse(text, count)
        if (ranges == null) bad = true else onSave(ranges, each)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(labels.splitTitle, fontSize = KitDensity.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                Text(String.format(labels.splitHint, count), fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(text, { text = it; bad = false }, Modifier.fillMaxWidth().testTag(PdfViewerTags.SPLIT_RANGES), singleLine = true, textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = KitDensity.body), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                if (bad) Text(String.format(labels.rangesBad, count), fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.error)
                Text(labels.splitEvery, Modifier.testTag(PdfViewerTags.SPLIT_EVERY).clickable { onSave(PdfRanges.everyPage(count), true) }.padding(vertical = KitDensity.rowPadV / 2), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            Row {
                Text(labels.splitOne, Modifier.testTag(PdfViewerTags.SPLIT_ONE).clickable { go(false) }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
                Text(labels.splitEach, Modifier.testTag(PdfViewerTags.SPLIT_EACH).clickable { go(true) }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { Text(labels.cancel, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

/**
 * #2059 the form screen: every fillable field by its author's label (a star marks a required one), drawn as what it is: a text
 * box (several lines when the field allows it), a checkbox, a radio group or a drop-down of the choices. Read-only fields and push
 * buttons are listed nowhere. Apply writes only the fields that changed, and refuses while a required field is still empty.
 */
@Composable
private fun FormDialog(file: File, labels: PdfLabels, onDismiss: () -> Unit, onApply: (Map<String, String>) -> Unit) {
    var fields by remember(file) { mutableStateOf<List<PdfFormField>?>(null) }
    LaunchedEffect(file) { fields = withContext(Dispatchers.IO) { runCatching { PdfEditSession.open(file).use { it.formFields() } }.getOrDefault(emptyList()) } }
    val values = remember(file) { mutableStateMapOf<String, String>() }
    LaunchedEffect(fields) { values.clear(); fields?.forEach { values[it.name] = it.value } }
    var missing by remember(file) { mutableStateOf<List<String>>(emptyList()) }
    val shown = fields.orEmpty().filter { PdfForms.editable(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(labels.form, fontSize = KitDensity.title) },
        text = {
            Column(Modifier.testTag(PdfViewerTags.FORM_LIST).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                if (fields != null && shown.isEmpty()) Text(labels.noForm, fontSize = KitDensity.body)
                if (missing.isNotEmpty()) Text(String.format(labels.formRequired, missing.joinToString(", ")), fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.error)
                shown.forEach { f -> FormFieldRow(f, values[f.name] ?: f.value, labels) { values[f.name] = it; missing = emptyList() } }
            }
        },
        confirmButton = {
            Text(labels.ok, Modifier.testTag(PdfViewerTags.FORM_APPLY).clickable {
                val all = fields.orEmpty()
                missing = PdfForms.missingRequired(all, values)
                if (missing.isEmpty()) onApply(PdfForms.changes(all, values))
            }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary)
        },
        dismissButton = { Text(labels.cancel, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

@Composable
private fun FormFieldRow(f: PdfFormField, value: String, labels: PdfLabels, onChange: (String) -> Unit) {
    val title = if (f.required) f.title + " *" else f.title
    Column(Modifier.fillMaxWidth().testTag(PdfViewerTags.field(f.name))) {
        when (f.kind) {
            PdfFormField.Kind.Checkbox -> Row(Modifier.fillMaxWidth().clickable { onChange(PdfForms.checkbox(!PdfForms.isOn(value))) }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(PdfForms.isOn(value), { onChange(PdfForms.checkbox(it)) })
                Text(title, fontSize = KitDensity.body)
            }
            PdfFormField.Kind.Radio -> {
                Text(title, fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                f.options.forEach { option ->
                    Row(Modifier.fillMaxWidth().clickable { onChange(option) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = value == option, onClick = { onChange(option) })
                        Text(option, fontSize = KitDensity.body)
                    }
                }
            }
            PdfFormField.Kind.Choice -> {
                Text(title, fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                var open by remember(f.name) { mutableStateOf(false) }
                Box {
                    Text(
                        value.ifEmpty { labels.choose },
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { open = true }.padding(KitDensity.medium),
                        fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DropdownMenu(open, { open = false }) {
                        f.options.forEach { option -> DropdownMenuItem(text = { Text(option) }, onClick = { open = false; onChange(option) }) }
                    }
                }
            }
            else -> {
                Text(title, fontSize = KitDensity.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value, onChange, Modifier.fillMaxWidth(), singleLine = !f.multiline, minLines = if (f.multiline) 3 else 1,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = KitDensity.body), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}
