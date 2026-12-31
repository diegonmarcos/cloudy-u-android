package cld.camera.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.min

/**
 * Where one capture sits in its page: fitted and centred at scale 1, up to [MAX]. The content never leaves a gap it could fill, a drag
 * only moves an axis that overflows, and while the content still fits one axis a zoom grows from the middle instead of the fingers.
 */
class GalleryZoom(
    private val onZoomed: () -> Unit = {}, private val onUnzoomed: () -> Unit = {},
    /** A finger or a double tap moved the capture. */
    private val onMoved: (GalleryZoom) -> Unit = {},
) {
    var scale by mutableStateOf(1f)
        private set
    var x by mutableStateOf(0f)
        private set
    var y by mutableStateOf(0f)
        private set

    /** Pixels of the page per pixel of the picture at scale 1. */
    var fit by mutableStateOf(1f)
        private set

    private var viewWidth = 0f
    private var viewHeight = 0f
    private var width = 0f
    private var height = 0f
    private var zoomed = false

    /** The page or the picture changed size: at scale 1 the picture is fitted again, a zoomed one only stays in bounds. */
    fun layout(viewW: Float, viewH: Float, pictureW: Float, pictureH: Float) {
        if (viewW <= 0f || viewH <= 0f) return
        viewWidth = viewW
        viewHeight = viewH
        if (scale == 1f) {
            if (pictureW <= 0f || pictureH <= 0f) return
            fit = min(viewW / pictureW, viewH / pictureH)
            width = pictureW * fit
            height = pictureH * fit
            x = (viewW - width) / 2f
            y = (viewH - height) / 2f
        }
        bound()
    }

    fun scaleTo(pointX: Float, pointY: Float, target: Float) {
        var next = target.coerceIn(1f, MAX)
        if (abs(next - 1f) < 0.001f) next = 1f
        val factor = next / scale
        scale = next
        val fits = width * next <= viewWidth || height * next <= viewHeight
        val px = if (fits) viewWidth / 2f else pointX
        val py = if (fits) viewHeight / 2f else pointY
        x = px + (x - px) * factor
        y = py + (y - py) * factor
        bound()
        onMoved(this)
        if (next != 1f && !zoomed) {
            zoomed = true
            onZoomed()
        } else if (next == 1f && zoomed) {
            zoomed = false
            onUnzoomed()
        }
    }

    fun scaleBy(pointX: Float, pointY: Float, factor: Float) = scaleTo(pointX, pointY, scale * factor)

    fun drag(dx: Float, dy: Float) {
        if (width * scale > viewWidth) x += dx
        if (height * scale > viewHeight) y += dy
        bound()
        onMoved(this)
    }

    private fun bound() {
        x = bounded(x, viewWidth, width * scale)
        y = bounded(y, viewHeight, height * scale)
    }

    private fun bounded(at: Float, view: Float, content: Float): Float =
        if (content <= view) at.coerceIn(0f, view - content) else at.coerceIn(view - content, 0f)

    companion object {
        const val MAX = 3f
        const val DOUBLE_TAP = 1.75f
    }
}
