package com.diegonmarcos.superapp.wallet

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2489 the wallet's plain images (assets/wallet/<name>.webp): decoded downsampled to the width they are drawn at, cached. */
object WalletImages {
    private const val CACHE_KB = 6 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 2 / 1024
    }

    fun path(name: String) = "wallet/$name.webp"

    /** The power of two that keeps the decoded width at or above [target]. */
    fun sample(width: Int, target: Int): Int {
        var size = 1
        while (target > 0 && width / (size * 2) >= target) size *= 2
        return size
    }

    fun load(ctx: Context, name: String, targetWidth: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.assets.open(path(name)).use { BitmapFactory.decodeStream(it, null, bounds) }
        val size = sample(bounds.outWidth, targetWidth)
        val key = "$name/$size"
        cache.get(key) ?: ctx.assets.open(path(name)).use { stream ->
            val options = BitmapFactory.Options().apply {
                inSampleSize = size
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()?.also { cache.put(key, it) }
        }
    }.getOrNull()
}

/** One asset image filling [modifier], loaded off the main thread. */
@Composable
internal fun AssetImage(name: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val ctx = LocalContext.current
    BoxWithConstraints(modifier) {
        val target = with(LocalDensity.current) { if (maxWidth.value.isFinite()) maxWidth.roundToPx() else 0 }
        val bitmap by produceState<ImageBitmap?>(null, name, target) {
            value = withContext(Dispatchers.IO) { WalletImages.load(ctx, name, target) }
        }
        bitmap?.let { Image(it, contentDescription = name, contentScale = scale, modifier = Modifier.fillMaxSize()) }
    }
}

/** #2489 one side of an ID document: its specimen image with the mock fields drawn over it, marked MOCK. */
@Composable
internal fun DocumentFace(card: WalletStore.Card, back: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val specimens = remember(ctx) { Specimens.load(ctx) }
    val face = remember(card.kind, back) { specimens.face(card.kind, back) }
    val values = remember(card.id, card.number) {
        MockDocument.fields(card.kind, card.id, specimens.holder) + ("number" to card.number)
    }
    val ratio = remember(face.image) {
        WalletImages.load(ctx, face.image, 1)?.let { it.width.toFloat() / it.height } ?: 1.586f
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.aspectRatio(ratio)) {
            AssetImage(face.image, Modifier.fillMaxSize(), ContentScale.FillBounds)
            if (face.image.startsWith("plain_")) PlainFields(card, back, values)
            face.fields.forEach { field ->
                val h = maxHeight * field.h
                val box = Modifier.offset(maxWidth * field.x, maxHeight * field.y).size(maxWidth * field.w, h)
                    .background(parseColor(field.bg))
                val fit = maxWidth * field.w / (values[field.key].orEmpty().length.coerceAtLeast(1) * GLYPH_EM)
                val size = with(LocalDensity.current) { minOf(h * 0.78f, fit).toSp() }
                Box(box, contentAlignment = Alignment.CenterStart) {
                    when (field.key) {
                        "photo" -> Text("👤", fontSize = with(LocalDensity.current) { (h * 0.6f).toSp() },
                            modifier = Modifier.align(Alignment.Center))
                        "signature" -> Text(values.getValue(field.key), color = Ink, fontSize = size, maxLines = 1,
                            fontStyle = FontStyle.Italic, fontFamily = FontFamily.Cursive)
                        else -> Text(values[field.key].orEmpty(), color = Ink, fontSize = size, lineHeight = size,
                            maxLines = 1, softWrap = false, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text("MOCK", color = Color(0x55D00000), fontSize = 40.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.Center).rotate(-24f))
        }
    }
}

/** A document with no public specimen: its fields listed on the plain template. */
@Composable
private fun PlainFields(card: WalletStore.Card, back: Boolean, values: Map<String, String>) {
    val front = listOf("surnames", "given", "number", "birth", "expiry")
    val keys = if (back) front + listOf("address", "authority", "mrz1") else front
    androidx.compose.foundation.layout.Column(Modifier.offset(16.dp, 36.dp)) {
        Text(card.brand, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        keys.forEach { Text("${it.uppercase()}  ${values[it].orEmpty()}", color = Color.White, fontSize = 10.sp, maxLines = 1) }
    }
}

private const val GLYPH_EM = 0.62f
private val Ink = Color(0xFF14142B)

private fun parseColor(hex: String): Color =
    if (hex.isEmpty()) Color.Transparent else Color(android.graphics.Color.parseColor(hex))
