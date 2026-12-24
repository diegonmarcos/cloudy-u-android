package com.diegonmarcos.superapp.screen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * #2300 a picture of the app's own visible windows (PixelCopy), composed at their screen positions. Never another app, never the system
 * bars' content, and never a FLAG_SECURE window (the app declared that one unphotographable).
 */
internal object ScreenCapture {
    /** A provider reply is one binder transaction (1 MB shared, UTF-16 strings): a picture past this is shrunk until it fits. */
    const val MAX_BASE64 = 380_000

    private val thread by lazy { HandlerThread("screen-capture").apply { start() } }

    class Shot(val data: String, val mime: String, val width: Int, val height: Int, val imageWidth: Int, val imageHeight: Int, val quality: Int)

    private class Window(val view: View, val at: Rect, val dim: Float)

    /** Call off the UI thread; [onMain] runs a block on it and waits. Null = no window could be copied. */
    fun take(scale: Double, quality: Int, png: Boolean, onMain: (() -> Unit) -> Unit): Shot? {
        var windows = emptyList<Window>()
        var activityWindow: android.view.Window? = null
        onMain {
            activityWindow = ScreenWindows.activity()?.window
            windows = ScreenWindows.visibleRoots().map { v ->
                val lp = v.layoutParams as? WindowManager.LayoutParams
                val dim = if (lp != null && lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) lp.dimAmount else 0f
                Window(v, ScreenWindows.bounds(v), dim)
            }
        }
        if (windows.isEmpty()) return null
        val width = windows.maxOf { it.at.right }
        val height = windows.maxOf { it.at.bottom }
        if (width <= 0 || height <= 0) return null
        val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(full)
        var drawn = 0
        for ((i, w) in windows.withIndex()) {
            if (i > 0 && w.dim > 0f) canvas.drawColor(Color.argb((w.dim * 255).toInt(), 0, 0, 0))
            val copy = copyOf(w, activityWindow)
            if (copy != null) {
                canvas.drawBitmap(copy, null, w.at, null); copy.recycle(); drawn++
            } else onMain {
                runCatching {
                    canvas.save(); canvas.translate(w.at.left.toFloat(), w.at.top.toFloat()); w.view.draw(canvas); canvas.restore(); drawn++
                }
            }
        }
        if (drawn == 0) return null
        var s = scale
        var q = quality
        while (true) {
            val scaled = Bitmap.createScaledBitmap(full, (width * s).toInt().coerceAtLeast(1), (height * s).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream()
            scaled.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, q, out)
            val data = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            if (data.length <= MAX_BASE64 || s < 0.15) {
                return Shot(data, if (png) "image/png" else "image/jpeg", width, height, scaled.width, scaled.height, q)
            }
            if (!png && q > 40) q -= 15 else s *= 0.75
        }
    }

    private fun copyOf(w: Window, activityWindow: android.view.Window?): Bitmap? = runCatching {
        val done = CountDownLatch(1)
        var result: Bitmap? = null
        val handler = Handler(thread.looper)
        if (Build.VERSION.SDK_INT >= 34) {
            val request = PixelCopy.Request.Builder.ofWindow(w.view).setSourceRect(Rect(0, 0, w.at.width(), w.at.height())).build()
            PixelCopy.request(request, { handler.post(it) }) { r ->
                if (r.status == PixelCopy.SUCCESS) result = r.bitmap
                done.countDown()
            }
        } else {
            val window = activityWindow?.takeIf { it.decorView === w.view } ?: error("only the activity window can be copied before Android 14")
            val bitmap = Bitmap.createBitmap(w.at.width(), w.at.height(), Bitmap.Config.ARGB_8888)
            PixelCopy.request(window, bitmap, { status ->
                if (status == PixelCopy.SUCCESS) result = bitmap
                done.countDown()
            }, handler)
        }
        done.await(3, TimeUnit.SECONDS)
        result
    }.getOrNull()
}
