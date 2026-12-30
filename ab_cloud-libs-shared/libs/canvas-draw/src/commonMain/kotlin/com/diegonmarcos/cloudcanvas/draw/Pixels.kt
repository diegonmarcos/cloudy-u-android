package com.diegonmarcos.cloudcanvas.draw

import kotlin.math.abs

/** Pixels are non-premultiplied ARGB ints, the layout of Bitmap.getPixels. Pure Kotlin, so the JVM suite runs every function here. */
object Pixels {
    private fun a(c: Int) = c ushr 24
    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF
    fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

    /** [src] over [dst] (source-over), [src]'s alpha scaled by [opacity]. */
    fun over(dst: Int, src: Int, opacity: Float = 1f): Int {
        val sa = a(src) / 255f * opacity.coerceIn(0f, 1f)
        if (sa <= 0f) return dst
        val da = a(dst) / 255f
        val oa = sa + da * (1f - sa)
        if (oa <= 0f) return 0
        fun ch(s: Int, d: Int): Int = ((s * sa + d * da * (1f - sa)) / oa + 0.5f).toInt().coerceIn(0, 255)
        return argb((oa * 255f + 0.5f).toInt().coerceIn(0, 255), ch(r(src), r(dst)), ch(g(src), g(dst)), ch(b(src), b(dst)))
    }

    class LayerPixels(val pixels: IntArray, val visible: Boolean, val opacity: Float)

    /** The flattened picture: the visible layers bottom to top over [background]. */
    fun composite(width: Int, height: Int, layers: List<LayerPixels>, background: Int = 0xFFFFFFFF.toInt()): IntArray {
        val out = IntArray(width * height) { background }
        for (l in layers) {
            if (!l.visible || l.opacity <= 0f) continue
            for (i in out.indices) {
                val s = l.pixels[i]
                if (a(s) != 0) out[i] = over(out[i], s, l.opacity)
            }
        }
        return out
    }

    /** The colour of one pixel across the visible layers (the eyedropper). */
    fun compositePixel(x: Int, y: Int, width: Int, layers: List<LayerPixels>, background: Int = 0xFFFFFFFF.toInt()): Int {
        var c = background
        for (l in layers) if (l.visible && l.opacity > 0f) c = over(c, l.pixels[y * width + x], l.opacity)
        return c
    }

    /** Flood fill from ([x],[y]) with [color], over the pixels within [tolerance] (per channel) of the seed; returns how many were filled. */
    fun floodFill(px: IntArray, width: Int, height: Int, x: Int, y: Int, color: Int, tolerance: Int = 24): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        val seed = px[y * width + x]
        if (seed == color) return 0
        fun near(c: Int) = abs(a(c) - a(seed)) <= tolerance && abs(r(c) - r(seed)) <= tolerance &&
            abs(g(c) - g(seed)) <= tolerance && abs(b(c) - b(seed)) <= tolerance
        val seen = BooleanArray(width * height)
        val stack = IntArray(width * height)
        var sp = 0
        var filled = 0
        stack[sp++] = y * width + x
        seen[y * width + x] = true
        while (sp > 0) {
            val i = stack[--sp]
            px[i] = color
            filled++
            val cx = i % width
            val cy = i / width
            if (cx > 0 && !seen[i - 1] && near(px[i - 1])) { seen[i - 1] = true; stack[sp++] = i - 1 }
            if (cx < width - 1 && !seen[i + 1] && near(px[i + 1])) { seen[i + 1] = true; stack[sp++] = i + 1 }
            if (cy > 0 && !seen[i - width] && near(px[i - width])) { seen[i - width] = true; stack[sp++] = i - width }
            if (cy < height - 1 && !seen[i + width] && near(px[i + width])) { seen[i + width] = true; stack[sp++] = i + width }
        }
        return filled
    }
}
