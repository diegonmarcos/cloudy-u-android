package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.QrCode
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * #2035 the Websites pages (Pers > Connect > Websites, Prof > Contact > Websites): a `qr_links` block draws one card per site with its QR
 * code, its address and Open, Copy, Download.
 *
 * Nothing is typed in the page file but the id of a data/web/me-links.json entry (`link`) and the card's label: the address is that entry's,
 * and the code is generated HERE from it (zxing, error correction M, plain black on white with the standard four-module quiet zone). No image
 * ships with the app, so a code can never disagree with its address. Download writes the same code as a PNG into the phone's Downloads.
 */
object QrLinks {
    fun items(block: JSONObject, links: List<MeLinks.Entry>): List<QrItem> {
        val a = block.optJSONArray("items") ?: return emptyList()
        val byId = links.associateBy { it.id }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("link").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val e = byId[id]
            QrItem(id, o.optString("label").ifBlank { e?.label ?: id }, e?.url.orEmpty())
        }
    }

    /** The modules of the code of [text], row by row (true = dark), without the quiet zone: the one encoder of both targets ([QrCode]). */
    fun matrix(text: String): Array<BooleanArray> = QrCode.matrix(text)

    const val QUIET = QR_QUIET

    /** A square picture of the code: [size] pixels a side, [argb] row by row; every module is [scale] pixels and the quiet zone is [QUIET] modules. */
    class Raster(val size: Int, val scale: Int, val argb: IntArray)

    /** The code of [text] drawn at the largest whole module size that fits [targetPx] (at least one pixel a module). */
    fun raster(text: String, targetPx: Int): Raster {
        val m = matrix(text)
        val n = m.size + 2 * QUIET
        val scale = (targetPx / n).coerceAtLeast(1)
        val size = n * scale
        val px = IntArray(size * size) { 0xFFFFFFFF.toInt() }
        for (y in m.indices) for (x in m[y].indices) if (m[y][x]) {
            val x0 = (x + QUIET) * scale
            for (dy in 0 until scale) { val row = ((y + QUIET) * scale + dy) * size; java.util.Arrays.fill(px, row + x0, row + x0 + scale, 0xFF000000.toInt()) }
        }
        return Raster(size, scale, px)
    }

    fun bitmap(text: String, targetPx: Int): Bitmap = raster(text, targetPx).let { Bitmap.createBitmap(it.argb, it.size, it.size, Bitmap.Config.ARGB_8888) }

    /** The code of [text] as a PNG file (about [targetPx] pixels a side). */
    fun png(text: String, targetPx: Int = 1024): ByteArray = ByteArrayOutputStream().also { bitmap(text, targetPx).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    /** `qr-<label>.png`, the label reduced to lower-case letters, digits and dashes. */
    fun fileName(label: String): String =
        "qr-" + label.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").replace(Regex("-+"), "-").trim('-').ifBlank { "code" } + ".png"

    /** Writes [bytes] as [name] into Downloads (MediaStore from Android 10; the app's own Downloads folder before it). The place it went, or null. */
    fun save(ctx: Context, name: String, bytes: ByteArray): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            (ctx.contentResolver.openOutputStream(uri) ?: return@runCatching null).use { it.write(bytes) }
            name
        } else {
            val f = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return@runCatching null, name)
            f.writeBytes(bytes)
            f.absolutePath
        }
    }.getOrNull()

    /** Opens [url] with whatever the phone opens it with (the browser, or the app that owns the address). */
    fun open(ctx: Context, url: String): Boolean =
        ExternalLinks.starter(ctx)(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The `qr_links` block: the shared cards ([QrCards]) with this phone's Open, Copy and Download. [links] is the me-links table (the asset; a test hands its own). */
@Composable
internal fun QrLinksBlock(o: JSONObject, links: List<MeLinks.Entry>? = null) {
    val ctx = LocalContext.current
    val items = remember(o, links) { QrLinks.items(o, links ?: MeLinks.load(ctx)) }
    val copied = stringResource(R.string.qr_copied)
    val noApp = stringResource(R.string.ext_link_no_app)
    val failed = stringResource(R.string.qr_save_failed)
    val savedFmt = stringResource(R.string.qr_saved, "%s")
    QrCards(
        items,
        QrActions(
            open = { if (QrLinks.open(ctx, it.url)) null else noApp },
            copy = { if (ExternalLinks.copy(ctx, it.url)) copied else null },
            save = { item ->
                val where = withContext(Dispatchers.IO) { runCatching { QrLinks.save(ctx, QrLinks.fileName(item.label), QrLinks.png(item.url)) }.getOrNull() }
                if (where == null) failed else savedFmt.format(where)
            },
        ),
    )
}
