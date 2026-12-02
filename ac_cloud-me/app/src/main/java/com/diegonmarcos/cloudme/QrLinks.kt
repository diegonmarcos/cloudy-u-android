package com.diegonmarcos.cloudme

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
    /** One card: [id] is the me-links entry id; [url] is blank when the page names an entry the table does not hold (drawn as such, never guessed). */
    data class Item(val id: String, val label: String, val url: String)

    fun items(block: JSONObject, links: List<MeLinks.Entry>): List<Item> {
        val a = block.optJSONArray("items") ?: return emptyList()
        val byId = links.associateBy { it.id }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("link").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val e = byId[id]
            Item(id, o.optString("label").ifBlank { e?.label ?: id }, e?.url.orEmpty())
        }
    }

    /** The modules of the code of [text], row by row (true = dark), without the quiet zone. */
    fun matrix(text: String): Array<BooleanArray> {
        val m = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
        return Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } }
    }

    const val QUIET = 4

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

/** The `qr_links` block: one card per declared item. [links] is the me-links table (the asset; a test hands its own). */
@Composable
internal fun QrLinksBlock(o: JSONObject, links: List<MeLinks.Entry>? = null) {
    val ctx = LocalContext.current
    val items = remember(o, links) { QrLinks.items(o, links ?: MeLinks.load(ctx)) }
    Column(Modifier.fillMaxWidth().testTag("me:qr:list")) { for (item in items) QrLinkCard(item) }
}

@Composable
private fun QrLinkCard(item: QrLinks.Item) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(16.dp)
    var note by remember(item.id) { mutableStateOf<String?>(null) }
    val code = remember(item.url) { if (item.url.isBlank()) null else runCatching { QrLinks.bitmap(item.url, 720).asImageBitmap() }.getOrNull() }
    val copied = stringResource(R.string.qr_copied)
    val noApp = stringResource(R.string.ext_link_no_app)
    val failed = stringResource(R.string.qr_save_failed)
    val savedFmt = stringResource(R.string.qr_saved, "%s")
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(shape).background(colorResource(R.color.me_surface)).border(1.dp, colorResource(R.color.me_outline), shape)
            .padding(16.dp).testTag("me:qr:${item.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(item.label, color = colorResource(R.color.me_text), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (code == null) {
            Text(stringResource(R.string.qr_no_link), color = colorResource(R.color.me_text_dim), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        } else {
            Image(
                code, contentDescription = stringResource(R.string.qr_code_of, item.label), filterQuality = FilterQuality.None,
                modifier = Modifier.padding(top = 12.dp).size(224.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).testTag("me:qr:${item.id}:code"),
            )
            Text(
                item.url, color = colorResource(R.color.me_text_dim), fontSize = 13.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp).testTag("me:qr:${item.id}:url"),
            )
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pad = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                Button(
                    onClick = { note = if (QrLinks.open(ctx, item.url)) null else noApp }, contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:open"),
                    colors = ButtonDefaults.buttonColors(containerColor = colorResource(R.color.me_primary), contentColor = colorResource(R.color.me_on_primary)),
                ) { Text(stringResource(R.string.qr_open), fontSize = 13.sp, maxLines = 1) }
                OutlinedButton(onClick = { if (ExternalLinks.copy(ctx, item.url)) note = copied }, contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:copy")) {
                    Text(stringResource(R.string.qr_copy), color = colorResource(R.color.me_primary), fontSize = 13.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val where = withContext(Dispatchers.IO) { runCatching { QrLinks.save(ctx, QrLinks.fileName(item.label), QrLinks.png(item.url)) }.getOrNull() }
                            note = if (where == null) failed else savedFmt.format(where)
                        }
                    },
                    contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:download"),
                ) { Text(stringResource(R.string.qr_download), color = colorResource(R.color.me_primary), fontSize = 13.sp, maxLines = 1) }
            }
        }
        note?.let { Text(it, color = colorResource(R.color.me_text_dim), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).testTag("me:qr:${item.id}:note")) }
    }
}
