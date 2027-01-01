package com.diegonmarcos.cloudsuperintel.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudsuperintel.FleetRank
import com.diegonmarcos.cloudsuperintel.Notebook
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.NotebookStore
import com.diegonmarcos.cloudsuperintel.Ranker
import com.diegonmarcos.cloudsuperintel.Source
import com.diegonmarcos.superapp.ai.AiCtx
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun siContext(): AiCtx = LocalContext.current.applicationContext

internal actual fun siNotebookStore(ctx: AiCtx): NotebookStore = NotebookStore(File(ctx.applicationContext.filesDir, "notebooks.json"))

internal actual fun siRanker(cfg: NotebookConfig): Ranker? = FleetRank.shared(cfg)

internal actual val siFetchHeaders: Map<String, String> get() = mapOf("User-Agent" to "Mozilla/5.0 (Android) CloudSuperIntel")

@Composable
internal actual fun rememberDocPicker(cfg: NotebookConfig, onPicked: (Source?) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { onPicked(withContext(Dispatchers.IO) { runCatching { readDocument(ctx, uri, cfg) }.getOrNull() }) }
    }
    return { picker.launch(arrayOf("*/*")) }
}

/**
 * A document the user picked (any provider, Drive included, through the system picker); null when it is not readable text.
 * A PDF goes to the fleet extractor ([FleetRank.pdfText], mesh only): null when that does not answer.
 */
private fun readDocument(ctx: Context, uri: Uri, cfg: NotebookConfig): Source? {
    val r = ctx.contentResolver
    val mime = r.getType(uri).orEmpty()
    val name = r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment.orEmpty()
    if (mime == "application/pdf" || (mime.isEmpty() && name.endsWith(".pdf", ignoreCase = true))) {
        val bytes = r.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val pdf = FleetRank.shared(cfg)?.pdfText(bytes)?.take(cfg.urlMaxChars) ?: return null
        return Source(UUID.randomUUID().toString(), name, "doc", pdf, uri.toString())
    }
    if (!(mime.startsWith("text/") || mime in cfg.docMime)) return null
    val raw = r.openInputStream(uri)?.bufferedReader()?.use { it.readText() }?.take(cfg.urlMaxChars) ?: return null
    val text = if (mime == "text/html") Notebook.htmlText(raw) else raw
    return if (text.isBlank()) null else Source(UUID.randomUUID().toString(), name, "doc", text, uri.toString())
}
