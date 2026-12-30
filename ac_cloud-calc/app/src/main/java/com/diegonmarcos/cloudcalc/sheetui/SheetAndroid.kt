package com.diegonmarcos.cloudcalc.sheetui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.CountDownLatch

/** Workbooks on disk: app-private storage, one JSON file per workbook. */
class DirSheetFiles(private val dir: File, private val prefs: android.content.SharedPreferences?) : SheetFiles {
    init { dir.mkdirs() }

    override fun names(): List<String> = (dir.listFiles { f -> f.name.endsWith(SheetFiles.EXT) }?.map { it.name.removeSuffix(SheetFiles.EXT) } ?: emptyList()).sorted()
    override fun read(name: String): String? = File(dir, SheetFiles.safe(name) + SheetFiles.EXT).takeIf { it.isFile }?.readText()
    override fun write(name: String, json: String) { File(dir, SheetFiles.safe(name) + SheetFiles.EXT).writeText(json) }
    override fun delete(name: String) { File(dir, SheetFiles.safe(name) + SheetFiles.EXT).delete() }
    override var lastName: String
        get() = prefs?.getString(SheetFiles.LAST, null) ?: SheetFiles.DEFAULT
        set(v) { prefs?.edit()?.putString(SheetFiles.LAST, v)?.apply() }
}

/** The system clipboard: item 0 the values as TSV, for other spreadsheets; item 1 the raw cells (formulas kept), for this app. */
class AndroidSheetClipboard(private val ctx: Context) : SheetClipboard {
    private val sys get() = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    override fun set(tsv: String, formulas: String) {
        runCatching { sys.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, tsv).apply { addItem(ClipData.Item(formulas)) }) }
    }

    override fun copyText(label: String, text: String) = sys.setPrimaryClip(ClipData.newPlainText(label, text))

    override fun read(onResult: (String?, String?) -> Unit) {
        val text = runCatching { sys.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()
        val ours = runCatching { sys.primaryClip?.takeIf { it.description?.label == CLIP_LABEL && it.itemCount > 1 }?.getItemAt(1)?.text?.toString() }.getOrNull()
        onResult(text, ours)
    }
}

/** Run [block] on the main thread and wait for it (the AI tools call from a worker thread). */
fun <T> SheetState.onMain(block: () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) return block()
    var out: Result<T>? = null
    val latch = CountDownLatch(1)
    Handler(Looper.getMainLooper()).post { out = runCatching(block); latch.countDown() }
    latch.await()
    return out!!.getOrThrow()
}

/** The one SheetState of the process, so the Sheet page and the AI tools see the same workbook. */
object SheetHub {
    @Volatile private var state: SheetState? = null

    fun get(ctx: Context): SheetState = state ?: synchronized(this) {
        state ?: run {
            val app = ctx.applicationContext
            SheetState(DirSheetFiles(File(app.filesDir, "sheets"), app.getSharedPreferences("cloud_calc", Context.MODE_PRIVATE))).also { state = it }
        }
    }

    /** For tests: forget the process-wide state. */
    fun reset() { state = null }
}
