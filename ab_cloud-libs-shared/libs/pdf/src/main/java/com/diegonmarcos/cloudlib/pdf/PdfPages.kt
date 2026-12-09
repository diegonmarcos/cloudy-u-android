package com.diegonmarcos.cloudlib.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * The pages of one file: page count, page sizes and page bitmaps. Access is serialised.
 *
 * #2059 given a [context], pages are drawn by the reader's pdfium engine (PdfEngine, annotations on), so a highlight, ink, stamp,
 * signature or filled field shows in the editor exactly as it is saved. Without a context, or when pdfium cannot open the file, the
 * platform PdfRenderer draws them as before (page content only, no annotations).
 */
class PdfPages(file: File, context: Context? = null) : AutoCloseable {
    private val engine: PdfEngine? = context?.let { c -> runCatching { PdfEngine.open(c, Uri.fromFile(file), null) }.getOrNull() }
    private val pfd: ParcelFileDescriptor? = if (engine == null) ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) else null
    private val renderer: PdfRenderer? = pfd?.let { PdfRenderer(it) }

    /** True when pages are drawn with their annotations (pdfium). */
    val drawsAnnotations: Boolean get() = engine != null

    val count: Int get() = engine?.pageCount ?: renderer?.pageCount ?: 0

    /** The page's size in points (rotation already applied); 0 x 0 when the page will not load. */
    @Synchronized
    fun size(index: Int): Pair<Int, Int> {
        engine?.pageSize(index)?.let { return it[0].toInt() to it[1].toInt() }
        return renderer?.openPage(index)?.use { it.width to it.height } ?: (0 to 0)
    }

    /** The page drawn on white, [widthPx] wide (a blank page-sized bitmap when the page will not load). */
    @Synchronized
    fun render(index: Int, widthPx: Int): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val e = engine
        if (e != null) {
            val s = e.pageSize(index)
            val h = if (s != null && s[0] > 0f) (s[1] * w / s[0]).toInt().coerceAtLeast(1) else w
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            if (s != null) e.render(index, bmp, 0, 0, w, h)
            return bmp
        }
        val r = renderer ?: return Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE) }
        return r.openPage(index).use { page ->
            val h = (page.height.toFloat() * w / page.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    override fun close() {
        runCatching { engine?.close() }
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
    }
}
