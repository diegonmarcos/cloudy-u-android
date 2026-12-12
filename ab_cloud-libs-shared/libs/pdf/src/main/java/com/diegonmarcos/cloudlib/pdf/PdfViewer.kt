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
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.foundation.horizontalScroll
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
    const val SIGN_IMAGE = "pdf_sign_image"
    const val DIGITAL = "pdf_digital"
    const val DIGITAL_PASSWORD = "pdf_digital_password"
    const val DIGITAL_OK = "pdf_digital_ok"
    const val DIGITAL_VISIBLE = "pdf_digital_visible"
    const val DIGITAL_TIMESTAMP = "pdf_digital_timestamp"
    fun select(page: Int) = "pdf_select_$page"
    const val VERIFY = "pdf_verify"
    const val VERIFY_LIST = "pdf_verify_list"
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
    val signImage: String = "Signature image…",
    val signImageFailed: String = "Cannot read that image",
    val digital: String = "Digital ID…",
    val digitalTitle: String = "Sign with a digital ID",
    val digitalPassword: String = "Password of the digital ID file (.p12 or .pfx)",
    val digitalNote: String = "The file is signed as it is now; editing it afterwards breaks the signature, so sign last.",
    val digitalDone: String = "Digitally signed by %1\$s",
    val digitalFailed: String = "Cannot sign with the digital ID: %1\$s",
    val verify: String = "Signatures…",
    val verifyTitle: String = "Digital signatures in this PDF",
    val verifyNone: String = "This PDF has no digital signatures",
    val verifyIntact: String = "Valid: the signed content is unchanged",
    val verifyBroken: String = "INVALID: the content was changed after signing",
    val verifyAppended: String = "Changes were added after this signature",
    val verifyExpired: String = "The certificate was out of date when signed",
    val verifySelf: String = "Self-signed: no authority vouches for this signer",
    val verifyUnreadable: String = "Cannot be checked: %1\$s",
    val verifySignedAt: String = "Signed %1\$s",
    val verifyTrusted: String = "Chains to a root certificate this phone trusts (revocation is not checked)",
    val verifyNotTrusted: String = "Not trusted: the certificate does not chain to a root this phone trusts",
    val verifyTimestamped: String = "Timestamped by %1\$s: %2\$s",
    val verifyTimestampBad: String = "The timestamp cannot be accepted: %1\$s",
    val digitalVisible: String = "Show the signature on the first page",
    val digitalTimestamp: String = "Timestamp it with the authority at %1\$s",
    val digitalSignedBy: String = "Digitally signed by",
    val select: String = "Select text",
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
    signImage = stringResource(R.string.pdf_sign_image),
    signImageFailed = stringResource(R.string.pdf_sign_image_failed),
    digital = stringResource(R.string.pdf_digital),
    digitalTitle = stringResource(R.string.pdf_digital_title),
    digitalPassword = stringResource(R.string.pdf_digital_password),
    digitalNote = stringResource(R.string.pdf_digital_note),
    digitalDone = stringResource(R.string.pdf_digital_done),
    digitalFailed = stringResource(R.string.pdf_digital_failed),
    verify = stringResource(R.string.pdf_verify),
    verifyTitle = stringResource(R.string.pdf_verify_title),
    verifyNone = stringResource(R.string.pdf_verify_none),
    verifyIntact = stringResource(R.string.pdf_verify_intact),
    verifyBroken = stringResource(R.string.pdf_verify_broken),
    verifyAppended = stringResource(R.string.pdf_verify_appended),
    verifyExpired = stringResource(R.string.pdf_verify_expired),
    verifySelf = stringResource(R.string.pdf_verify_self),
    verifyUnreadable = stringResource(R.string.pdf_verify_unreadable),
    verifySignedAt = stringResource(R.string.pdf_verify_signed_at),
    verifyTrusted = stringResource(R.string.pdf_verify_trusted),
    verifyNotTrusted = stringResource(R.string.pdf_verify_not_trusted),
    verifyTimestamped = stringResource(R.string.pdf_verify_timestamped),
    verifyTimestampBad = stringResource(R.string.pdf_verify_timestamp_bad),
    digitalVisible = stringResource(R.string.pdf_digital_visible),
    digitalTimestamp = stringResource(R.string.pdf_digital_timestamp),
    digitalSignedBy = stringResource(R.string.pdf_digital_signed_by),
    select = stringResource(R.string.pdf_tool_select),
)

private enum class Tap { None, Note, Text }

/**
 * Shows [file] page by page with the platform PdfRenderer. With [editing] on, every page gets its tools: draw (ink), note and text
 * (tap the page, type), rotate, move and delete, and the Form button fills the text fields. Each edit is applied to the file with
 * PdfBox-Android and the pages are reloaded, so what is on screen is what is on disk.
 */
@Composable
fun PdfViewer(file: File, editing: Boolean, modifier: Modifier = Modifier, labels: PdfLabels = rememberPdfLabels(), tsaUrl: String = BuildConfig.PDF_TSA_URL) {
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

    // #2059 the page's text for the selection handles: its glyphs in reading order and the page box, read off the main thread by the page.
    fun loadGlyphs(index: Int): Pair<PdfPageSize, List<PdfGlyph>>? =
        runCatching { PdfEditSession.open(file).use { s -> s.pageSize(index) to PdfSelection.reading(s.glyphs(index)) } }.getOrNull()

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
    // #2059 an imported signature image is placed the same way (tap the page), at the image's own proportions.
    var signatureImage by remember(file) { mutableStateOf<android.graphics.Bitmap?>(null) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult say(labels.cancelled)
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()
            }
            if (bitmap == null) say(labels.signImageFailed) else { signature = null; signatureImage = bitmap; say(labels.signPlace) }
        }
    }
    val placing = signature != null || signatureImage != null
    fun place(index: Int, at: Offset) {
        val image = signatureImage
        val drawn = signature
        if (image == null && drawn == null) return say(labels.signEmpty)
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    var placed = false
                    PdfEditSession.edit(file) { s ->
                        val ps = s.pageSize(index)
                        val c = PdfGeometry.toPdf(at.x, at.y, ps)
                        if (image != null) {
                            val box = PdfSignature.placement(c.x, c.y, ps.width, image.width.toFloat(), image.height.toFloat())
                            placed = s.addSignatureImage(index, image, box[0], box[1], box[2], box[3])
                        } else if (drawn != null) {
                            val (strokes, pad) = drawn
                            val box = PdfSignature.placement(c.x, c.y, ps.width, pad.width.toFloat(), pad.height.toFloat())
                            placed = s.addSignature(index, strokes, box[0], box[1], box[2], box[3])
                        }
                    }
                    placed
                }
            }
            outcome.onSuccess { placed -> if (placed) { signature = null; signatureImage = null; revision++; say(labels.signed) } else say(labels.signEmpty) }
                .onFailure { say(String.format(labels.signFailed, it.message ?: it.javaClass.simpleName)) }
        }
    }

    // #2059 digital ID: pick a .p12 / .pfx, type its password, and the file is signed in place (CAdES, incremental update). The
    // signature check lists every signature the file carries with what could be proven. Both run off the main thread.
    var p12 by remember(file) { mutableStateOf<ByteArray?>(null) }
    val pickId = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult say(labels.cancelled)
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
            if (bytes == null) say(labels.unreadable) else p12 = bytes
        }
    }
    fun signDigitally(id: ByteArray, password: CharArray, visible: Boolean, stamp: Boolean) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val identity = PdfDigitalSignature.loadIdentity(id, password)
                    val box = if (visible) PdfEditSession.open(file).use { PdfSignatureAppearance.defaultBox(0, it.pageSize(0)) } else null
                    val tsa = if (stamp && tsaUrl.isNotBlank()) PdfHttpTimestampAuthority(tsaUrl) else null
                    file.writeBytes(PdfDigitalSignature.sign(file.readBytes(), identity, visible = box, tsa = tsa, signedByLabel = labels.digitalSignedBy))
                    identity.signer
                }
            }
            outcome.onSuccess { revision++; say(String.format(labels.digitalDone, it)) }
                .onFailure { say(String.format(labels.digitalFailed, it.message ?: it.javaClass.simpleName)) }
        }
    }
    var checks by remember(file) { mutableStateOf<List<PdfSignatureInfo>?>(null) }
    fun verifySignatures() {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { PdfDigitalSignature.verify(file.readBytes(), PdfTrusts.systemRoots()) } }
            outcome.onSuccess { checks = it }.onFailure { say(String.format(labels.unreadable)) }
        }
    }

    if (pages == null) {
        Text(labels.cannotOpen, modifier.padding(KitDensity.large).testTag(PdfViewerTags.ERROR), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(modifier.fillMaxSize()) {
        if (editing) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitDensity.rowPadH, vertical = KitDensity.rowPadV / 2), horizontalArrangement = Arrangement.End) {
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
                    if (placing) labels.signPlace else labels.sign,
                    Modifier.testTag(PdfViewerTags.SIGN).clip(RoundedCornerShape(KitDensity.small))
                        .background(if (placing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { if (placing) { signature = null; signatureImage = null; say(labels.cancelled) } else signOpen = true }
                        .padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = if (placing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    labels.signImage,
                    Modifier.testTag(PdfViewerTags.SIGN_IMAGE).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { pickImage.launch(arrayOf("image/*")) }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    labels.digital,
                    Modifier.testTag(PdfViewerTags.DIGITAL).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { pickId.launch(arrayOf("*/*")) }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(KitDensity.rowPadH / 2))
                Text(
                    labels.verify,
                    Modifier.testTag(PdfViewerTags.VERIFY).clip(RoundedCornerShape(KitDensity.small)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { verifySignatures() }.padding(horizontal = KitDensity.medium, vertical = KitDensity.rowPadV / 2),
                    fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
            LazyColumn(Modifier.fillMaxSize().testTag(PdfViewerTags.LIST), verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                itemsIndexed(List(pages.count) { it }, key = { _, i -> "$revision-$i" }) { _, i ->
                    PdfPageItem(pages, i, widthPx, editing, labels, count = pages.count, onEdit = ::edit, onMark = ::mark, signing = placing, onPlace = ::place, loadGlyphs = ::loadGlyphs)
                }
            }
        }
    }
    p12?.let { id -> DigitalIdDialog(labels, tsaUrl, onDismiss = { p12 = null }) { password, visible, stamp -> p12 = null; signDigitally(id, password, visible, stamp) } }
    checks?.let { SignatureChecksDialog(it, labels) { checks = null } }
    if (signOpen) SignaturePad(labels, onDismiss = { signOpen = false }, onEmpty = { say(labels.signEmpty) }) { strokes, pad ->
        signOpen = false
        signatureImage = null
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
    loadGlyphs: (Int) -> Pair<PdfPageSize, List<PdfGlyph>>? = { null },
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
    // #2059 selection with handles: the page's glyphs once the tool is on, the two handle positions as glyph indexes (null: nothing selected).
    var selecting by remember(index) { mutableStateOf(false) }
    var selPage by remember(index) { mutableStateOf<PdfPageSize?>(null) }
    var selGlyphs by remember(index) { mutableStateOf<List<PdfGlyph>>(emptyList()) }
    var selA by remember(index) { mutableStateOf<Int?>(null) }
    var selB by remember(index) { mutableStateOf<Int?>(null) }
    fun toggleMark(kind: PdfMarkupKind) { marking = if (marking == kind) null else kind; inking = false; tap = Tap.None; selecting = false }
    LaunchedEffect(selecting, pages) {
        if (selecting && selPage == null) withContext(Dispatchers.IO) { loadGlyphs(index) }?.let { (p, g) -> selPage = p; selGlyphs = g }
    }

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
                PageTool("select", index, Icons.Filled.SelectAll, labels.select, selecting) { selecting = !selecting; selA = null; selB = null; inking = false; tap = Tap.None; marking = null }
                PageTool("rotate", index, Icons.Filled.RotateRight, labels.rotate, false) { onEdit { it.rotatePage(index) } }
                PageTool("up", index, Icons.Filled.ArrowUpward, labels.up, false) { if (index > 0) onEdit { it.movePage(index, index - 1) } }
                PageTool("down", index, Icons.Filled.ArrowDownward, labels.down, false) { if (index < count - 1) onEdit { it.movePage(index, index + 1) } }
                PageTool("delete", index, Icons.Filled.Delete, labels.delete, false) { if (count > 1) onEdit { it.deletePage(index) } }
            }
        }
        if (editing && selecting && selA != null) {
            // #2059 what to do with the selected text: the three markups, or drop the selection.
            Row(Modifier.padding(horizontal = KitDensity.rowPadH), horizontalArrangement = Arrangement.spacedBy(KitDensity.rowPadH / 2), verticalAlignment = Alignment.CenterVertically) {
                for ((id, kind, icon, label) in listOf(
                    Quad("sel-highlight", PdfMarkupKind.Highlight, Icons.Filled.BorderColor, labels.highlight),
                    Quad("sel-underline", PdfMarkupKind.Underline, Icons.Filled.FormatUnderlined, labels.underline),
                    Quad("sel-strike", PdfMarkupKind.StrikeOut, Icons.Filled.FormatStrikethrough, labels.strikeOut),
                )) PageTool(id, index, icon, label, false) {
                    val a = selA
                    val lines = if (a == null) emptyList() else PdfMarkup.lines(PdfSelection.range(selGlyphs, a, selB ?: a))
                    selA = null; selB = null
                    if (lines.isNotEmpty()) onEdit { s -> s.addMarkup(index, kind, lines) }
                }
                PageTool("sel-cancel", index, Icons.Filled.Close, labels.cancel, false) { selA = null; selB = null }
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
                val ps = selPage
                if (editing && selecting && ps != null && selGlyphs.isNotEmpty()) {
                    // #2059 drag across the text to select it, then drag either handle to widen or narrow the selection.
                    val chosen = selA?.let { a -> PdfSelection.range(selGlyphs, a, selB ?: a) }.orEmpty()
                    val handles = PdfSelection.handles(chosen)
                    fun px(p: PdfPoint, w: Float, h: Float): Offset { val (u, v) = PdfGeometry.toDisplay(p, ps); return Offset(u * w, v * h) }
                    fun glyphAt(o: Offset, w: Float, h: Float): Int = PdfSelection.nearest(selGlyphs, PdfGeometry.toPdf(o.x / w, o.y / h, ps))
                    Canvas(
                        Modifier.matchParentSize().testTag(PdfViewerTags.select(index)).pointerInput(index, selGlyphs) {
                            var grab = 0
                            detectDragGestures(
                                onDragStart = { at ->
                                    val w = size.width.toFloat(); val h = size.height.toFloat()
                                    val a = selA; val b = selB
                                    val hs = if (a != null) PdfSelection.handles(PdfSelection.range(selGlyphs, a, b ?: a)) else null
                                    val reach = KitDensity.glyph.toPx() * 1.5f
                                    val startAt = hs?.let { px(it.first, w, h) }; val endAt = hs?.let { px(it.second, w, h) }
                                    when {
                                        endAt != null && (endAt - at).getDistance() <= reach -> { selA = minOf(a!!, b ?: a); selB = maxOf(a, b ?: a); grab = 2 }
                                        startAt != null && (startAt - at).getDistance() <= reach -> { selA = minOf(a!!, b ?: a); selB = maxOf(a, b ?: a); grab = 1 }
                                        else -> { val i = glyphAt(at, w, h); selA = i; selB = i; grab = 2 }
                                    }
                                },
                                onDrag = { change, _ ->
                                    val i = glyphAt(change.position, size.width.toFloat(), size.height.toFloat())
                                    if (grab == 1) selA = i else selB = i
                                },
                            )
                        },
                    ) {
                        for (g in chosen) {
                            val p0 = px(PdfPoint(g.x0, g.y0), size.width, size.height); val p1 = px(PdfPoint(g.x1, g.y1), size.width, size.height)
                            drawRect(MARK_PREVIEW, topLeft = Offset(minOf(p0.x, p1.x), minOf(p0.y, p1.y)), size = Size(kotlin.math.abs(p1.x - p0.x), kotlin.math.abs(p1.y - p0.y)))
                        }
                        if (handles != null) {
                            val r = KitDensity.small.toPx()
                            drawCircle(HANDLE, r, px(handles.first, size.width, size.height))
                            drawCircle(HANDLE, r, px(handles.second, size.width, size.height))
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
private val HANDLE = Color(0xFF3F51B5)

private data class Quad(val id: String, val kind: PdfMarkupKind, val icon: ImageVector, val label: String)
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

/** #2059 the digital ID's password, asked once per signing and never kept; the field hides what is typed. */
@Composable
private fun DigitalIdDialog(labels: PdfLabels, tsaUrl: String, onDismiss: () -> Unit, onSign: (CharArray, Boolean, Boolean) -> Unit) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var stamp by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(labels.digitalTitle, fontSize = KitDensity.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                Text(labels.digitalPassword, fontSize = KitDensity.body)
                androidx.compose.foundation.text.BasicTextField(
                    value = password, onValueChange = { password = it }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    textStyle = TextStyle(fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth().testTag(PdfViewerTags.DIGITAL_PASSWORD).background(MaterialTheme.colorScheme.surfaceVariant).padding(KitDensity.medium),
                )
                Row(Modifier.fillMaxWidth().clickable { visible = !visible }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(visible, { visible = it }, Modifier.testTag(PdfViewerTags.DIGITAL_VISIBLE))
                    Text(labels.digitalVisible, fontSize = KitDensity.body)
                }
                if (tsaUrl.isNotBlank()) Row(Modifier.fillMaxWidth().clickable { stamp = !stamp }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(stamp, { stamp = it }, Modifier.testTag(PdfViewerTags.DIGITAL_TIMESTAMP))
                    Text(String.format(labels.digitalTimestamp, java.net.URI(tsaUrl).host ?: tsaUrl), fontSize = KitDensity.body)
                }
                Text(labels.digitalNote, fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Text(labels.ok, Modifier.testTag(PdfViewerTags.DIGITAL_OK).clickable { onSign(password.toCharArray(), visible, stamp && tsaUrl.isNotBlank()) }.padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary) },
        dismissButton = { Text(labels.cancel, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

/** #2059 every signature of the file with what was proven: intact or broken, appended-after, certificate dates, self-signed. */
@Composable
private fun SignatureChecksDialog(checks: List<PdfSignatureInfo>, labels: PdfLabels, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(labels.verifyTitle, fontSize = KitDensity.title) },
        text = {
            if (checks.isEmpty()) Text(labels.verifyNone, fontSize = KitDensity.body)
            else Column(Modifier.testTag(PdfViewerTags.VERIFY_LIST).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(KitDensity.rowPadV)) {
                checks.forEach { c ->
                    Column {
                        Text(c.signer.ifBlank { c.subFilter }, fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurface)
                        c.signedAt?.let { Text(String.format(labels.verifySignedAt, java.text.DateFormat.getDateTimeInstance().format(it)), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        PdfSignatureChecks.lines(c).forEach { line ->
                            val text = when (line) {
                                PdfSignatureChecks.Line.Intact -> labels.verifyIntact
                                PdfSignatureChecks.Line.Broken -> labels.verifyBroken
                                PdfSignatureChecks.Line.Appended -> labels.verifyAppended
                                PdfSignatureChecks.Line.Expired -> labels.verifyExpired
                                PdfSignatureChecks.Line.SelfSigned -> labels.verifySelf
                                PdfSignatureChecks.Line.Unreadable -> String.format(labels.verifyUnreadable, c.problem.orEmpty())
                                PdfSignatureChecks.Line.Trusted -> labels.verifyTrusted
                                PdfSignatureChecks.Line.NotTrusted -> labels.verifyNotTrusted
                                PdfSignatureChecks.Line.Timestamped -> String.format(labels.verifyTimestamped, c.timestamp?.authority.orEmpty(), c.timestamp?.at?.let { java.text.DateFormat.getDateTimeInstance().format(it) }.orEmpty())
                                PdfSignatureChecks.Line.TimestampBad -> String.format(labels.verifyTimestampBad, c.timestamp?.problem.orEmpty())
                            }
                            Text(text, fontSize = KitDensity.body, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { Text(labels.ok, Modifier.clickable(onClick = onDismiss).padding(KitDensity.medium), fontSize = KitDensity.body, color = MaterialTheme.colorScheme.primary) },
    )
}
