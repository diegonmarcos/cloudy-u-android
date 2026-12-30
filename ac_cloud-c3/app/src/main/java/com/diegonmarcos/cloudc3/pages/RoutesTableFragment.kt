package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.cloudc3.cloud.ContainerSheet
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.launch

/** SharedPreferences-backed store; every access is guarded, a failure is the default state. */
class PrefsRoutesStateStore(context: Context) : RoutesStateStore {
    private val prefs = context.applicationContext.getSharedPreferences("c3_routes_table", Context.MODE_PRIVATE)
    override fun load() = RoutesTableModel.decode(runCatching { prefs.getString(KEY, null) }.getOrNull())
    override fun save(state: RoutesTableModel.State) {
        runCatching { prefs.edit().putString(KEY, RoutesTableModel.encode(state)).apply() }
    }
    private companion object { const val KEY = "state" }
}

/** The Android [RoutesTableIo]: the system clipboard and share sheet, the Storage Access Framework document picker, the system Back. */
@Composable
actual fun platformRoutesTableIo(): RoutesTableIo {
    val ctx = LocalContext.current
    var csv by remember { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) saveAndShareCsv(ctx, uri, csv)
    }
    return object : RoutesTableIo {
        override fun copy(text: String, toast: String) = copyToClipboard(ctx, text, toast)
        override fun share(text: String, mime: String) = shareText(ctx, text, mime)
        override fun saveCsv(name: String, content: String) { csv = content; runCatching { saver.launch(name) } }
        @Composable
        override fun Back(onBack: () -> Unit) = BackHandler(onBack = onBack)
    }
}

/** Copy [text] to the system clipboard and say so. */
private fun copyToClipboard(ctx: Context, text: String, toast: String = "Copied") {
    runCatching {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("c3", text))
        Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show()
    }
}

/** Share [text] through the system share sheet. */
private fun shareText(ctx: Context, text: String, mime: String) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, "Containers table")
        ctx.startActivity(Intent.createChooser(send, "Share table").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Write [csv] to the document the user picked, say so, and offer the share sheet for it. */
private fun saveAndShareCsv(ctx: Context, uri: Uri, csv: String) {
    val ok = runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(csv.toByteArray(Charsets.UTF_8)) } }.isSuccess
    Toast.makeText(ctx, if (ok) "CSV saved" else "Could not save CSV", Toast.LENGTH_SHORT).show()
    if (!ok) return
    runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share CSV").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Free-text search under the filters: live (debounced), with a clear button. [onQuery] gets the settled text. */
/** The Table page as a tab fragment: rows from the baked slice, state in SharedPreferences, a public URL opens in the browser. */
class RoutesTableFragment : KitComposeFragment() {

    /** The Containers sub-page's project (ContainerProjects); an id the declaration does not know is All. */
    private val project: String? get() = arguments?.getString(ARG_PROJECT)?.takeIf { Declarations.containerProjects.scopeKnown(it) }

    /** #2012 the Network and Services tabs show the Table over the container names a declaration lists (nav_views); null = every row of the scope. */
    private val only: Set<String>? get() = arguments?.getStringArrayList(ARG_ONLY)?.toSet()

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        var container by remember { mutableStateOf<String?>(null) }
        fun url(u: String) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(u) }
        RoutesTablePage(
            project, only, remember { ApiFleetLive(ctx.applicationContext) }, remember { PrefsRoutesStateStore(ctx) }, remember { NetProber(ctx) },
            onOpenUrl = ::url,
            onContainer = { container = it },
            onMachines = { (activity as? C3StackFragment.TargetListener)?.onTargetClicked("page:c3/${InfraSections.MACHINES}") },
        )
        container?.let { name ->
            ContainerSheet.Sheet(
                target = ContainerSheet.Target(name, name, ""),
                onOpenUrl = { url -> (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) },
                onDismiss = { container = null },
            )
        }
    }

    companion object {
        private const val ARG_PROJECT = "project"
        private const val ARG_ONLY = "only"
        fun newInstance(project: String? = null, only: Set<String>? = null) = RoutesTableFragment().apply {
            arguments = Bundle().apply {
                project?.let { putString(ARG_PROJECT, it) }
                only?.let { putStringArrayList(ARG_ONLY, ArrayList(it)) }
            }
        }
    }
}
