package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Test tags of the report actions (#2155 Health, #2167 VPN and Routing): one pair of buttons per report kind. */
object ReportTags {
    fun bar(kind: String) = "${kind}_report_bar"
    fun copy(kind: String) = "${kind}_report_copy"
    fun export(kind: String) = "${kind}_report_export"
    fun note(kind: String) = "${kind}_report_note"
}

/** What the two buttons do, on the phone: the clipboard, a file the user picks (SAF), the share sheet when no file picker exists. */
object ReportActions {
    /** Put [text] on the clipboard and say so. */
    fun copy(ctx: Context, kind: String, text: String): Boolean {
        val ok = runCatching { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("cloud-c3-$kind-report", text)) }.isSuccess
        runCatching { Toast.makeText(ctx, if (ok) "Report copied" else "Could not copy the report", Toast.LENGTH_SHORT).show() }
        return ok
    }

    /** Write [text] to the document the user picked, and say so. */
    fun save(ctx: Context, uri: Uri, text: String): Boolean {
        val ok = runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess
        runCatching { Toast.makeText(ctx, if (ok) "Report saved" else "Could not save the report", Toast.LENGTH_SHORT).show() }
        return ok
    }

    /** The share sheet, for a phone with no file picker: the report as the text of the message, named [name]. */
    fun share(ctx: Context, name: String, text: String): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType(ReportMd.MIME).putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, name)
        ctx.startActivity(Intent.createChooser(send, "Share $name").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/**
 * The two actions of one report. [build] loads what the page has not loaded yet (or keeps the cached copy, marked with its as-of) and returns the
 * Markdown; [copyText] and [saveText] are the phone's clipboard and file picker. [note] is what the last action did, printed beside the buttons.
 */
class ReportController(
    private val scope: CoroutineScope,
    val kind: String,
    private val build: suspend () -> String,
    private val copyText: (String) -> Boolean,
    private val saveText: (name: String, text: String) -> Unit,
    private val clock: () -> Long = com.diegonmarcos.cloudc3.cloud.C3Clock::nowMs,
) {
    var busy by mutableStateOf(false)
        private set
    var note by mutableStateOf("")
        private set

    private fun go(what: (String) -> String) {
        if (busy) return
        busy = true
        note = "preparing the report..."
        scope.launch {
            try {
                note = what(build())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "report failed: ${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}"
            } finally {
                busy = false
            }
        }
    }

    fun copy() = go { text -> if (copyText(text)) "report copied (${text.lines().size} lines)" else "the clipboard refused the report" }

    fun export() = go { text -> val name = ReportMd.fileName(kind, clock()); saveText(name, text); "choose where to save $name (${text.lines().size} lines)" }
}

/** The file picker of the report: SAF CreateDocument; with no picker on the phone the share sheet takes the report. */
@Composable
fun rememberReportSaver(): (String, String) -> Unit {
    val ctx = LocalContext.current.applicationContext
    var pending by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ReportMd.MIME)) { uri ->
        val text = pending
        pending = null
        if (uri != null && text != null) ReportActions.save(ctx, uri, text)
    }
    return remember(launcher) {
        val save: (String, String) -> Unit = { name, text ->
            pending = text
            runCatching { launcher.launch(name) }.onFailure { pending = null; ReportActions.share(ctx, name, text) }
        }
        save
    }
}

/** The controller of one report on the phone: its [build] is read afresh on every tap, so it follows what the page reads. */
@Composable
fun rememberReport(kind: String, build: suspend () -> String): ReportController {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val save = rememberReportSaver()
    val latest = rememberUpdatedState(build)
    val latestSave = rememberUpdatedState(save)
    return remember(kind) { ReportController(scope, kind, { latest.value() }, { ReportActions.copy(ctx, kind, it) }, { n, t -> latestSave.value(n, t) }) }
}

/** The pair of buttons of a report header: "Export .md" and "Copy", and what the last action did. */
@Composable
fun ReportBar(kind: String, busy: Boolean, note: String, onCopy: () -> Unit, onExport: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag(ReportTags.bar(kind))) {
        Row {
            RButton(if (busy) "Preparing..." else "Export .md", ReportTags.export(kind), enabled = !busy, onClick = onExport)
            RButton("Copy", ReportTags.copy(kind), enabled = !busy, onClick = onCopy)
        }
        if (note.isNotBlank()) RCap(note, tag = ReportTags.note(kind), pad = false)
    }
}

/** [ReportBar] of a [ReportController]. */
@Composable
fun ReportBar(report: ReportController, modifier: Modifier = Modifier) = ReportBar(report.kind, report.busy, report.note, report::copy, report::export, modifier)
