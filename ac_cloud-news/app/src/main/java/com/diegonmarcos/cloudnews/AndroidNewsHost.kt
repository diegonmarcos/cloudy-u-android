package com.diegonmarcos.cloudnews

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

/** #2490 the phone's [NewsHost]: the engine calls go through [NewsBridge], the same door the page uses. */
class AndroidNewsHost(private val bridge: NewsBridge, private val onSavedChanged: () -> Unit) : NewsHost {
    private val images = LruCache<String, ImageBitmap>(64)

    override suspend fun call(method: String, vararg args: String): String = withContext(Dispatchers.IO) {
        when (method) {
            "sources" -> bridge.sources()
            "activeSource" -> bridge.activeSource()
            "saved" -> bridge.saved()
            "savedEvents" -> bridge.savedEvents()
            "toggleSaved" -> bridge.toggleSaved(args[0])
            else -> error("unknown method $method")
        }
    }

    override fun openExternal(url: String) { bridge.openExternal(url) }

    override fun now(): Long = System.currentTimeMillis()

    override suspend fun image(url: String): ImageBitmap? = images.get(url) ?: withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection().apply { connectTimeout = 10_000; readTimeout = 10_000 }
        val bytes = connection.getInputStream().use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        // a thumbnail box: sample down, never hold a publisher's full-size photo
        val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 200) }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()?.also { images.put(url, it) }
    }

    override fun savedChanged() = onSavedChanged()
}
