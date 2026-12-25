package com.diegonmarcos.testshots

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import java.io.File

/**
 * #2445 THE screenshot helper of every app's JVM suite (added to its test sources by the app's build file). A screenshot that did not happen fails
 * the test: the PNG must be on disk, non-empty and decode to the size that was drawn. Never call it inside runCatching.
 */
object Shots {
    /** [view] (a window's decorView) drawn into a software bitmap: captureToImage waits for a hardware redraw Robolectric never delivers. UI thread only. */
    fun window(view: View): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    /** Writes [bmp] to [file] as a PNG and reads it back. */
    fun save(bmp: Bitmap, file: File): File {
        file.absoluteFile.parentFile?.mkdirs()
        file.outputStream().use { if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) throw AssertionError("${file.name}: the PNG was not encoded") }
        verify(file, bmp.width, bmp.height)
        return file
    }

    /** The PNG at [file], which must exist, be non-empty and decode to [width] x [height]. */
    fun verify(file: File, width: Int, height: Int): Bitmap {
        if (file.length() == 0L) throw AssertionError("${file.path}: the screenshot is missing or empty")
        val got = BitmapFactory.decodeFile(file.path) ?: throw AssertionError("${file.path}: the screenshot does not decode (${file.length()} bytes)")
        if (width <= 1 || height <= 1 || got.width != width || got.height != height)
            throw AssertionError("${file.path}: decodes to ${got.width}x${got.height}, expected ${width}x$height")
        return got
    }
}
