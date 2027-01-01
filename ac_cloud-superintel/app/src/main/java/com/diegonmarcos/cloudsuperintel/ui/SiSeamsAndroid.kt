package com.diegonmarcos.cloudsuperintel.ui

import android.content.Intent
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.OpenRouterModels
import com.diegonmarcos.cloudsuperintel.OpenRouterStore
import com.diegonmarcos.cloudsuperintel.OrSnapshot
import com.diegonmarcos.cloudsuperintel.RouterStatus
import com.diegonmarcos.cloudsuperintel.probe
import com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.superapp.ai.AiPublicFetch
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.flow.Flow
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

internal actual val siOpensApps: Boolean get() = true

internal actual fun siInstalled(ctx: AiCtx, app: String): Boolean = runCatching { ctx.packageManager.getPackageInfo(app, 0) }.isSuccess

internal actual fun openCodeLink(ctx: AiCtx, app: String, link: String): Boolean = app.isNotBlank() && runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

internal actual suspend fun siRouterStatus(ctx: AiCtx): RouterStatus =
    withContext(Dispatchers.IO) { RouterStatus.probe(DeviceSpecialists.gatewayDoors(ctx), DeviceSpecialists::httpGet) }

internal actual suspend fun siGateway(ctx: AiCtx, path: String): String? = withContext(Dispatchers.IO) {
    runCatching { com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore.getThrough(DeviceSpecialists.gatewayDoors(ctx), path, DeviceSpecialists::httpGet).body }.getOrNull()
}

internal actual suspend fun siPublicGet(ctx: AiCtx, url: String): String? = withContext(Dispatchers.IO) { runCatching { AiPublicFetch.get(url) }.getOrNull() }

internal actual suspend fun siMlCatalog(ctx: AiCtx): com.diegonmarcos.superapp.fleetdata.MlCatalog? = withContext(Dispatchers.IO) { com.diegonmarcos.cloudsuperintel.Specialists.catalog(ctx) }

@Composable
internal actual fun rememberOrList(): OrList {
    val ctx = LocalContext.current.applicationContext
    return remember(ctx) {
        val store = OpenRouterStore(File(ctx.filesDir, "openrouter"), { url -> AiPublicFetch.get(url) }, sources = OpenRouterModels.sources(BuildConfig.ML_ROUTING_URL))
        object : OrList {
            override suspend fun cached(): OrSnapshot? = withContext(Dispatchers.IO) { store.cached() }
            override suspend fun stale(): Boolean = withContext(Dispatchers.IO) { store.stale() }
            override suspend fun refresh(): OrSnapshot? = withContext(Dispatchers.IO) { store.refresh() }
        }
    }
}

internal actual fun siToolsModels(ctx: AiCtx): Flow<ModelsData?> = FleetData.observe(ctx, ModelsData.DATASET) { ModelsData(it) }

internal fun siToolsFleet(ctx: AiCtx): Flow<String?> = FleetData.observe(ctx, FLEET) { it }

private val STAMP_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", java.util.Locale.ROOT)

internal actual fun siStamp(atMs: Long): String = java.time.Instant.ofEpochMilli(atMs).atOffset(java.time.ZoneOffset.UTC).format(STAMP_FORMAT)
