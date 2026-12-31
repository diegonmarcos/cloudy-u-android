package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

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
actual fun rememberReport(kind: String, build: suspend () -> String): ReportController {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val save = rememberReportSaver()
    val latest = rememberUpdatedState(build)
    val latestSave = rememberUpdatedState(save)
    return remember(kind) { ReportController(scope, kind, { latest.value() }, { ReportActions.copy(ctx, kind, it) }, { n, t -> latestSave.value(n, t) }) }
}

