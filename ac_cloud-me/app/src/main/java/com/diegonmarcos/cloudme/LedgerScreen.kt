package com.diegonmarcos.cloudme

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.json.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The page's declaration and the stored text are read by commonMain (LedgerJson.kt); this is the org.json caller's door to it. */
fun LedgerDef.Companion.parse(o: JSONObject): LedgerDef = parse(parseJson(o.toString()) as JsonObject)

/**
 * The phone's `ledger` block: the shared [LedgerView] over this app's [LedgerStore], its inventory pages' assets and its
 * photo files.
 */
@Composable
fun LedgerBlock(o: JSONObject) {
    // Experiences: the same ledger drawn as Done | Planned (ExperiencesBlock); Buro, LLC and Inventory keep this view.
    if (o.optString("view") == "done_plan") { ExperiencesBlock(o); return }
    val ctx = LocalContext.current
    val store = o.getString("store")
    val block = remember(o) { parseJson(o.toString()) as JsonObject }
    val host = remember(store) {
        LedgerPageHost(
            LedgerHost({ LedgerStore.load(ctx, it) }, { s, d -> LedgerStore.save(ctx, s, d) }),
            { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) },
            if (store == LedgerStore.INV) InventoryViewsData.defs(ctx) else emptyList(),
            PhonePhotos(ctx),
        )
    }
    LedgerView(block, host)
}

/** #1861 Where the inventory pages come from (the declared ledgers of every inventory page) and where photos live. */
object InventoryViewsData {
    /** Every inventory page's ledger definitions, read from the bundled the inventory page files in data/ui. */
    fun defs(ctx: Context): List<LedgerDef> = runCatching {
        (ctx.assets.list("inventory") ?: emptyArray()).filter { it.endsWith(".json") }.sorted().flatMap { f ->
            val a = JSONArray(ctx.assets.open("inventory/$f").bufferedReader().use { it.readText() })
            (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("kind") == "ledger" }.flatMap { blk ->
                val l = blk.optJSONArray("ledgers") ?: JSONArray()
                (0 until l.length()).map { LedgerDef.parse(l.getJSONObject(it)) }
            }
        }
    }.getOrDefault(emptyList())

    /** Copies the picked image into the app's own files dir and returns its path, or null when it cannot be read. */
    fun copyPhoto(ctx: Context, uri: Uri): String? = runCatching {
        val dir = File(ctx.filesDir, "inventory_photos").apply { mkdirs() }
        val out = File(dir, "p${System.currentTimeMillis()}.img")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        out.absolutePath
    }.getOrNull()
}

/** The item photos of the phone: decoded small from the app's files, picked with the system's file picker. */
private class PhonePhotos(private val ctx: Context) : LedgerPhotos {
    override fun load(path: String): ImageBitmap? =
        runCatching { BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() }.getOrNull()

    @Composable override fun picker(onPicked: (String) -> Unit): (() -> Unit) {
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { InventoryViewsData.copyPhoto(ctx, it) }?.let(onPicked)
        }
        return { pick.launch(arrayOf("image/*")) }
    }
}
