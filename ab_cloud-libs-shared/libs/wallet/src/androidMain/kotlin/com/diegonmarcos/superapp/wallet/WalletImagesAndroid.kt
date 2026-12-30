package com.diegonmarcos.superapp.wallet

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** #2489 the wallet's plain images (assets/wallet/<name>.webp): decoded downsampled to the width they are drawn at, cached. */
object WalletImages {
    // #2489 RAM: what is on screen is held by the screen itself; this only spares a re-decode, and 6 MB of it filled up over the tabs
    private const val CACHE_KB = 2 * 1024
    private val cache = object : LruCache<String, ImageBitmap>(CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 2 / 1024
    }

    fun path(name: String) = walletImagePath(name)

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
