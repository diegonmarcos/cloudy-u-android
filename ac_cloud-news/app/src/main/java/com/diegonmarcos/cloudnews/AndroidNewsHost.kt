package com.diegonmarcos.cloudnews

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL

/** #2490 the phone's [NewsHost]: the engine calls go through [NewsBridge], the same door the page uses. */
class AndroidNewsHost(
    context: Context,
    private val bridge: NewsBridge,
    private val media: MediaBridge,
    private val player: () -> MediaPlayerOverlay?,
    private val onSavedChanged: () -> Unit,
) : MediaHost {
    private val handles = context.getSharedPreferences("media_handles", Context.MODE_PRIVATE)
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

    override suspend fun image(url: String, minSide: Int): ImageBitmap? = images.get(url) ?: withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection().apply { connectTimeout = 10_000; readTimeout = 10_000 }
        val bytes = connection.getInputStream().use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        // sample down: never hold a publisher's full-size photo
        val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / minSide) }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()?.also { images.put(url, it) }
    }

    override fun savedChanged() = onSavedChanged()

    override fun config(): String = media.config()

    override suspend fun fetch(url: String, force: Boolean): String = withContext(Dispatchers.IO) {
        val answer = media.fetchNow(url, if (force) "force" else "auto")
        check(answer.optBoolean("ok")) { answer.optString("error", "the fetch failed") }
        answer.getString("body")
    }

    override fun remembered(key: String): String? = handles.getString(key, null)

    override fun remember(key: String, value: String) { handles.edit().putString(key, value).apply() }

    override fun hasKey(): Boolean = JSONObject(media.hasKey()).optBoolean("has")

    override fun resumeSec(id: String): Int = player()?.resumeAt(id) ?: 0

    override fun play(url: String, slot: MediaSlot): Boolean {
        if (MediaPlayerOverlay.idOf(url) == null) return false
        val overlay = player() ?: return false
        overlay.play(url, slot.left, slot.top, slot.width, slot.height)
        return true
    }

    override fun playerMode(mini: Boolean, slot: MediaSlot) {
        player()?.setMode(if (mini) MediaPlayerOverlay.MODE_MINI else MediaPlayerOverlay.MODE_INLINE, slot.left, slot.top, slot.width, slot.height)
    }
}
