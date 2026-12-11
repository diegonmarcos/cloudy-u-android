package com.diegonmarcos.cloudme

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.devtools.FleetIpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** #2058 what one source of a Data subpage answered: its rows, or the reason there are none (never an empty page). */
sealed class DataResult {
    abstract val route: String
    data class Rows(val rows: List<DataRow>, override val route: String) : DataResult()
    data class Reason(val text: String, override val route: String, val action: DataAction = DataAction.NONE) : DataResult()
}

/** The one step a reason offers: grant all files access, or choose Cloud Drive's folder in the system picker. */
enum class DataAction { NONE, ALL_FILES, PICK_DRIVE }

/**
 * #2058 the Android half of the Data page: each source read through the app's OWN route, read-only (DataModel.kt documents the
 * routes). Blocking: call off the main thread. Every failure is a [DataResult.Reason] naming the app and the route.
 */
object DataRead {
    private const val TAG = "CloudMeData"
    private const val PREFS = "data_pages"
    const val KEY_DRIVE_TREE = "drive_tree"

    fun pkgOf(app: String): String? = ExternalApps.packageFor("extapp:$app")
    fun labelOf(app: String): String = ExternalApps.labelFor("extapp:$app").ifBlank { app }

    private fun installed(ctx: Context, pkg: String): Boolean = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    fun load(ctx: Context, page: DataDecl.Page, s: DataDecl.Source): DataResult {
        val app = s.app.ifBlank { page.app }
        val label = labelOf(app)
        val pkg = pkgOf(app)
        val route = route(s, pkg)
        val r = try {
            when (s.via) {
                "ipc" -> ipc(ctx, s, label, pkg, route)
                "provider" -> provider(ctx, s, label, pkg, route)
                "engine" -> engine(ctx, s, route)
                "mediastore" -> media(ctx, s, route)
                "downloads" -> downloads(ctx, s, route)
                "drive_tree" -> driveTree(ctx, s, route)
                else -> DataResult.Reason(ctx.getString(R.string.data_reason_unknown_via, s.via), route)
            }
        } catch (e: SecurityException) {
            DataResult.Reason(ctx.getString(R.string.data_reason_refused, label, e.message.orEmpty()), route)
        } catch (e: Exception) {
            DataResult.Reason(ctx.getString(R.string.data_reason_failed, route, e.message ?: e.javaClass.simpleName), route)
        }
        Log.i(TAG, "DATA_SOURCE page=${page.title} source=${s.label} via=${s.via} " +
            (if (r is DataResult.Rows) "rows=${r.rows.size}" else "reason=${(r as DataResult.Reason).text.take(120)}"))
        return r
    }

    fun route(s: DataDecl.Source, pkg: String?): String = when (s.via) {
        "ipc" -> "fleet IPC ${s.op} @ ${pkg.orEmpty()}"
        "provider" -> "content://${pkg.orEmpty()}.${s.authority}/${s.op}"
        "engine" -> "cal engine ${s.op.substringAfter('/')}"
        "mediastore" -> "MediaStore images + videos"
        "downloads" -> "Downloads (all files access)"
        "drive_tree" -> "${pkg.orEmpty()}.documents (system picker)"
        else -> s.via
    }

    private fun ipc(ctx: Context, s: DataDecl.Source, label: String, pkg: String?, route: String): DataResult {
        if (pkg == null) return DataResult.Reason(ctx.getString(R.string.data_reason_undeclared, label), route)
        if (!installed(ctx, pkg)) return DataResult.Reason(ctx.getString(R.string.data_reason_not_installed, label), route)
        if (!FleetIpc.hasDoor(ctx, pkg)) return DataResult.Reason(ctx.getString(R.string.data_reason_no_door, label), route)
        val reply = FleetIpc.call(ctx, pkg, s.op, s.query, httpFallback = false)
        if (!reply.ok) return DataResult.Reason(ctx.getString(R.string.data_reason_status, label, s.op, reply.status,
            reply.body.lineSequence().firstOrNull().orEmpty().take(200)), route)
        return DataResult.Rows(DataRows.rows(reply.body, s), route)
    }

    private fun provider(ctx: Context, s: DataDecl.Source, label: String, pkg: String?, route: String): DataResult {
        if (pkg == null) return DataResult.Reason(ctx.getString(R.string.data_reason_undeclared, label), route)
        if (!installed(ctx, pkg)) return DataResult.Reason(ctx.getString(R.string.data_reason_not_installed, label), route)
        val authority = "$pkg.${s.authority}"
        if (ctx.packageManager.resolveContentProvider(authority, 0) == null) return DataResult.Reason(ctx.getString(R.string.data_reason_no_provider, label, authority), route)
        val uri = Uri.parse("content://$authority/${s.op}").buildUpon().apply { s.query.forEach { (k, v) -> appendQueryParameter(k, v) } }.build()
        val arr = ctx.contentResolver.query(uri, null, null, null, null)?.use { cursorJson(it) }
            ?: return DataResult.Reason(ctx.getString(R.string.data_reason_no_provider, label, authority), route)
        return DataResult.Rows(DataRows.fromArray(arr, s), route)
    }

    private fun cursorJson(c: Cursor): JSONArray {
        val arr = JSONArray()
        while (c.moveToNext()) {
            val o = JSONObject()
            for (i in 0 until c.columnCount) when (c.getType(i)) {
                Cursor.FIELD_TYPE_INTEGER -> o.put(c.getColumnName(i), c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> o.put(c.getColumnName(i), c.getDouble(i))
                Cursor.FIELD_TYPE_STRING -> o.put(c.getColumnName(i), c.getString(i))
                else -> {}
            }
            arr.put(o)
        }
        return arr
    }

    private fun engine(ctx: Context, s: DataDecl.Source, route: String): DataResult {
        val eng = CalEngineClient(ctx)
        return when (val w = eng.check()) {
            is CalEngineClient.Check.NotInstalled -> DataResult.Reason(ctx.getString(R.string.data_reason_engine_missing, w.pkg), route)
            is CalEngineClient.Check.TooOld -> DataResult.Reason(ctx.getString(R.string.data_reason_engine_old, w.pkg, w.found, w.needed), route)
            CalEngineClient.Check.Ready -> DataResult.Rows(DataRows.fromArray(eng.todos(), s), route)
        }
    }

    /** All files access, the one storage grant this app declares (ui.permissions all_files). */
    fun allFiles(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)   // an unreadable state is "not granted"

    private fun media(ctx: Context, s: DataDecl.Source, route: String): DataResult {
        if (!allFiles()) return DataResult.Reason(ctx.getString(R.string.data_reason_all_files), route, DataAction.ALL_FILES)
        val files = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns.MEDIA_TYPE)
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"
        val arr = JSONArray()
        val limit = s.limit()
        ctx.contentResolver.query(files, proj, sel, null, "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext() && arr.length() < limit) {
                val id = c.getLong(0)
                val video = c.getInt(5) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                arr.put(JSONObject().put("name", c.getString(1).orEmpty()).put("mime", c.getString(2).orEmpty())
                    .put("size", DataRows.size(c.getLong(3))).put("time", c.getLong(4) * 1000L)
                    .put("uri", ContentUris.withAppendedId(base, id).toString()))
            }
        } ?: return DataResult.Reason(ctx.getString(R.string.data_reason_failed, route, "no cursor"), route)
        return DataResult.Rows(DataRows.fromArray(arr, s), route)
    }

    private fun downloads(ctx: Context, s: DataDecl.Source, route: String): DataResult {
        if (!allFiles()) return DataResult.Reason(ctx.getString(R.string.data_reason_all_files), route, DataAction.ALL_FILES)
        @Suppress("DEPRECATION") val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val arr = JSONArray()
        walk(root, root, s.depth(), s, arr)
        return DataResult.Rows(DataRows.fromArray(arr, s).sortedByDescending { it.time }, route)
    }

    private fun walk(root: File, dir: File, depth: Int, s: DataDecl.Source, out: JSONArray) {
        for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
            if (out.length() >= s.limit()) return
            if (f.isDirectory) { if (depth > 0) walk(root, f, depth - 1, s, out); continue }
            if (s.ext.isNotEmpty() && !DataRows.matches(f.name, s.ext)) continue
            out.put(JSONObject().put("name", f.name).put("path", f.parentFile?.relativeTo(root)?.path.orEmpty().ifBlank { "Download" })
                .put("size", DataRows.size(f.length())).put("time", f.lastModified()).put("uri", Uri.fromFile(f).toString()))
        }
    }

    fun driveTree(ctx: Context): Uri? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DRIVE_TREE, null)?.let(Uri::parse)
        ?.takeIf { u -> ctx.contentResolver.persistedUriPermissions.any { it.uri == u && it.isReadPermission } }

    fun keepDriveTree(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DRIVE_TREE, uri.toString()).apply()
    }

    /** Where the picker opens: Cloud Drive's `drive` root (DriveDocumentsProvider: document id `drive:`). */
    fun driveInitial(): Uri? = pkgOf("cloud-drive")?.let { DocumentsContract.buildDocumentUri("$it.documents", "drive:") }

    private fun driveTree(ctx: Context, s: DataDecl.Source, route: String): DataResult {
        val tree = driveTree(ctx) ?: return DataResult.Reason(ctx.getString(R.string.data_reason_drive_pick), route, DataAction.PICK_DRIVE)
        val arr = JSONArray()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        fun visit(docId: String, path: String, depth: Int) {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val dirs = ArrayList<Pair<String, String>>()
            ctx.contentResolver.query(kids, cols, null, null, null)?.use { c ->
                while (c.moveToNext() && arr.length() < s.limit()) {
                    val id = c.getString(0); val name = c.getString(1).orEmpty()
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += id to (if (path.isEmpty()) name else "$path/$name"); continue }
                    if (s.ext.isNotEmpty() && !DataRows.matches(name, s.ext)) continue
                    arr.put(JSONObject().put("name", name).put("path", path.ifEmpty { "/" }).put("size", DataRows.size(if (c.isNull(3)) 0 else c.getLong(3)))
                        .put("time", if (c.isNull(4)) 0L else c.getLong(4)).put("uri", DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()))
                }
            }
            if (depth > 0) for ((id, p) in dirs) { if (arr.length() >= s.limit()) return; visit(id, p, depth - 1) }
        }
        visit(rootId, "", s.depth())
        return DataResult.Rows(DataRows.fromArray(arr, s).sortedByDescending { it.time }, "$route · ${tree.lastPathSegment.orEmpty()}")
    }

    /** What a tap on [row] opens, per the source's `open`; null = nothing to open. */
    fun intent(ctx: Context, page: DataDecl.Page, s: DataDecl.Source, row: DataRow): Intent? {
        val pkg = pkgOf(s.app.ifBlank { page.app })
        val launch = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
        return when (s.open) {
            "url" -> if (row.link.isBlank()) launch else Intent(Intent.ACTION_VIEW, Uri.parse(row.link)).apply {
                if (pkg != null && installed(ctx, pkg)) setPackage(pkg)
            }
            "content" -> if (row.link.isBlank()) launch else Intent(Intent.ACTION_VIEW, Uri.parse(row.link)).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val typed = runCatching { ctx.contentResolver.getType(Uri.parse(row.link)) }.getOrNull()
                if (typed != null) setDataAndType(Uri.parse(row.link), typed)
                if (pkg != null && installed(ctx, pkg) && ctx.packageManager.queryIntentActivities(Intent(this).setPackage(pkg), 0).isNotEmpty()) setPackage(pkg)
            }
            "downloads" -> Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
            else -> launch
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * #1477 (perms guard P7, #1515 one place): the all files grant is a row of Configs > Perms (catalogue id all_files, declared
     * in build.json ui.permissions), so the Data page's Grant button opens that page instead of the system settings itself.
     */
    const val ALL_FILES_PERMS_TARGET = "page:configs/perms"
}

/**
 * #2058 a Data subpage (Text > Browser, Nav, Tasks, Mail, Notes; Media > Gallery; Bin > Drive, Installers): the source app with
 * Open in <app>, the routes that do not exist yet, then every source with its route, its rows (newest first where the route
 * has a time) or the reason it has none, and a filter over all rows. A tap opens the row in its app.
 */
@Composable
fun DataPageScreen(block: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val onTarget = LocalMeTarget.current
    val page = remember(block) { DataDecl.parse(block) }
    var reload by remember { mutableIntStateOf(0) }
    var results by remember(page) { mutableStateOf<List<DataResult?>>(page.sources.map { null }) }
    var query by remember { mutableStateOf("") }
    // #2085 the reads run on IO and every write of [results] runs on the main thread, whatever dispatcher the effect itself runs on. The LazyColumn
    // below reads [results] in its item content, which is measured on the main thread; a write from a worker thread at the same moment could be
    // lost (the page stayed on "Reading…" with every source read: DataPage2058Test under the Compose test dispatcher, which resumes an effect on
    // the thread that finished its withContext). In the app the effect already runs on the main thread, so this changes nothing there.
    LaunchedEffect(page, reload) {
        withContext(Dispatchers.Main.immediate) {
            results = page.sources.map { null }
            val out = ArrayList<DataResult?>()
            for (s in page.sources) {
                out += withContext(Dispatchers.IO) { DataRead.load(ctx, page, s) }
                results = out + List(page.sources.size - out.size) { null }
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) { DataRead.keepDriveTree(ctx, uri); reload++ }
    }
    val text = colorResource(R.color.me_text); val dim = colorResource(R.color.me_text_dim); val primary = colorResource(R.color.me_primary)
    val card = colorResource(R.color.me_surface)
    val appLabel = DataRead.labelOf(page.app)
    fun start(i: Intent?) { if (i != null) runCatching { ctx.startActivity(i) }.onFailure { android.widget.Toast.makeText(ctx, ctx.getString(R.string.data_open_failed, it.message.orEmpty()), android.widget.Toast.LENGTH_LONG).show() } }

    LazyColumn(modifier.fillMaxSize().testTag("me:data:page"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(page.title, color = text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.data_read_only, appLabel), color = dim, fontSize = 12.sp)
                    }
                    TextButton(onClick = { start(DataRead.pkgOf(page.app)?.let { ctx.packageManager.getLaunchIntentForPackage(it)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        ?: run { ExternalApps.launch(ctx, "extapp:${page.app}"); null }) }, modifier = Modifier.testTag("me:data:open-app")) {
                        Text(stringResource(R.string.data_open_in_app, appLabel), color = primary, fontSize = 13.sp)
                    }
                    TextButton(onClick = { reload++ }, modifier = Modifier.testTag("me:data:refresh")) { Text(stringResource(R.string.data_refresh), color = primary, fontSize = 13.sp) }
                }
                if (page.sources.isNotEmpty()) OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text(stringResource(R.string.data_filter)) }, modifier = Modifier.fillMaxWidth().testTag("me:data:filter"))
            }
        }
        if (page.missing.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(card, RoundedCornerShape(10.dp)).padding(10.dp).testTag("me:data:missing")) {
                Text(stringResource(R.string.data_missing_title), color = text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                for (m in page.missing) {
                    @Suppress("DiscouragedApi") val id = ctx.resources.getIdentifier(m, "string", ctx.packageName)
                    Text("• " + (if (id != 0) ctx.getString(id) else m), color = dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        page.sources.forEachIndexed { i, s ->
            val r = results.getOrNull(i)
            val shown = (r as? DataResult.Rows)?.rows?.let { DataRows.filter(it, query) }
            item(key = "head-$i") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("me:data:source:$i")) {
                    Text(s.label + (shown?.let { "  " + ctx.getString(R.string.data_rows, it.size) } ?: ""), color = text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.data_route, r?.route ?: DataRead.route(s, DataRead.pkgOf(s.app.ifBlank { page.app }))), color = dim, fontSize = 11.sp)
                    when (r) {
                        null -> Text(stringResource(R.string.data_loading), color = dim, fontSize = 13.sp)
                        is DataResult.Reason -> {
                            Text(r.text, color = text, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp).testTag("me:data:reason:$i"))
                            when (r.action) {
                                DataAction.ALL_FILES -> TextButton(onClick = { onTarget(DataRead.ALL_FILES_PERMS_TARGET) }) { Text(stringResource(R.string.data_grant_all_files), color = primary) }
                                DataAction.PICK_DRIVE -> TextButton(onClick = { runCatching { pick.launch(DataRead.driveInitial()) } }) { Text(stringResource(R.string.data_pick_drive), color = primary) }
                                DataAction.NONE -> {}
                            }
                        }
                        is DataResult.Rows -> {
                            if (r.rows.isEmpty()) Text(stringResource(R.string.data_empty), color = dim, fontSize = 13.sp, modifier = Modifier.testTag("me:data:empty:$i"))
                            else if (s.via == "drive_tree") TextButton(onClick = { runCatching { pick.launch(DataRead.driveInitial()) } }) { Text(stringResource(R.string.data_change_drive), color = primary, fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (shown != null) items(shown.take(MAX_ROWS)) { row ->
                Column(Modifier.fillMaxWidth().clickable { start(DataRead.intent(ctx, page, s, row)) }.padding(horizontal = 16.dp, vertical = 5.dp)) {
                    Text(row.title, color = text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(row.subtitle.takeIf { it.isNotBlank() }, row.time.takeIf { it > 0 }?.let { DATE.format(java.util.Date(it)) }).joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, color = dim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (shown != null && shown.size > MAX_ROWS) item(key = "more-$i") {
                Text(stringResource(R.string.data_more, shown.size - MAX_ROWS), color = dim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

private const val MAX_ROWS = 400
private val DATE = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
