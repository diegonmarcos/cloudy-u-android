package cld.camera

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.runtime.mutableStateListOf
import cld.camera.capturer.getVideoThumbnail
import cld.camera.shared.GallerySlideItem
import cld.camera.ui.activities.InAppGallery
import cld.camera.ui.activities.VideoPlayer
import cld.camera.util.executeIfAlive
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.max

/** #2490 the captures behind the shared GalleryScreen's pages. */
class GallerySliderAdapter(
    private val gActivity: InAppGallery,
    captured: List<CapturedItem>
) {

    val items = mutableStateListOf<CapturedItem>().apply { addAll(captured) }

    /** One page per item; a capture listed twice still gets a key of its own. */
    fun slides(): List<GallerySlideItem> {
        val seen = HashMap<String, Int>()
        return items.map { item ->
            val uri = item.uri.toString()
            val again = seen.merge(uri, 1, Int::plus)!! - 1
            val resId = if (item.type == ITEM_TYPE_IMAGE) {
                R.string.inaccessible_image
            } else { R.string.inaccessible_video }
            GallerySlideItem(
                key = if (again == 0) uri else "$uri#$again",
                video = item.type == ITEM_TYPE_VIDEO,
                unreadable = gActivity.getString(resId, item.dateString),
            )
        }
    }

    /** The picture of the page under [key], a video's first frame; null when it cannot be read. */
    suspend fun load(key: String): Bitmap? {
        val index = slides().indexOfFirst { it.key == key }
        val item = items.getOrNull(index) ?: return null
        return suspendCoroutine { waiting ->
            gActivity.asyncImageLoader.executeIfAlive {
                val bitmap: Bitmap? = try {
                    if (item.type == ITEM_TYPE_VIDEO) {
                        getVideoThumbnail(gActivity, item.uri)
                    } else {
                        val source = ImageDecoder.createSource(gActivity.contentResolver, item.uri)
                        ImageDecoder.decodeBitmap(source, ImageDownscaler)
                    }
                } catch (e: Exception) { null }
                waiting.resume(bitmap)
            }
        }
    }

    /** Opens the player for the video on [page]. */
    fun play(page: Int) {
        val curItem = items.getOrNull(page) ?: return
        if (curItem.type == ITEM_TYPE_VIDEO) {
            val intent = Intent(gActivity, VideoPlayer::class.java)
            intent.putExtra(VideoPlayer.VIDEO_URI, curItem.uri)
            intent.putExtra(VideoPlayer.IN_SECURE_MODE, gActivity.isSecureMode)

            gActivity.startActivity(intent)
        }
    }

    fun removeItem(item: CapturedItem) {
        removeChildAt(items.indexOf(item))
    }

    private fun removeChildAt(index: Int) {
        items.removeAt(index)

        // Close gallery if no files are present
        if (items.isEmpty()) {
            gActivity.showMessage(
                gActivity.getString(R.string.existing_no_image)
            )
            gActivity.finish()
        }
    }

    fun getCurrentItem(): CapturedItem? {
        return items.getOrNull(gActivity.screen.current.coerceAtMost(items.size - 1))
    }
}

object ImageDownscaler : ImageDecoder.OnHeaderDecodedListener {
    override fun onHeaderDecoded(decoder: ImageDecoder,
        info: ImageDecoder.ImageInfo, source: ImageDecoder.Source) {
        val size = info.size
        val w = size.width
        val h = size.height
        // limit the max size of the bitmap to avoid bumping into bitmap size limit
        // (100 MB)
        val largerSide = max(w, h)
        val maxSide = 4500

        if (largerSide > maxSide) {
            val ratio = maxSide.toDouble() / largerSide
            decoder.setTargetSize((ratio * w).toInt(), (ratio * h).toInt())
        }
    }
}
