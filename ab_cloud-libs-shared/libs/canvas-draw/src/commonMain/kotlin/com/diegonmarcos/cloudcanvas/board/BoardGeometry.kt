package com.diegonmarcos.cloudcanvas.board

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/* Quickdraw's geometry kit and pencil ink (MIT port): bounds, hit tests, polygon builders, the seeded hand-drawn wobble, stroke outlines. */

data class Pt(val x: Double, val y: Double)

data class Bounds(val x: Double, val y: Double, val w: Double, val h: Double) {
    fun union(b: Bounds?): Bounds {
        if (b == null) return this
        val nx = min(x, b.x)
        val ny = min(y, b.y)
        return Bounds(nx, ny, max(x + w, b.x + b.w) - nx, max(y + h, b.y + b.h) - ny)
    }

    fun expand(m: Double) = Bounds(x - m, y - m, w + m * 2, h + m * 2)
    fun contains(px: Double, py: Double) = px >= x && px <= x + w && py >= y && py <= y + h
    fun intersects(b: Bounds) = x < b.x + b.w && x + w > b.x && y < b.y + b.h && y + h > b.y
}

object Geometry {
    /** Bounds of a flat [x, y, ...] list; freehand points are [x, y, pressure] triplets (stride 3). */
    fun ptsBounds(pts: List<Double>, stride: Int = 2): Bounds {
        if (pts.size < 2) return Bounds(0.0, 0.0, 0.0, 0.0)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var i = 0
        while (i < pts.size - 1) {
            minX = min(minX, pts[i]); maxX = max(maxX, pts[i]); minY = min(minY, pts[i + 1]); maxY = max(maxY, pts[i + 1])
            i += stride
        }
        return Bounds(minX, minY, maxX - minX, maxY - minY)
    }

    fun rotate(px: Double, py: Double, cx: Double, cy: Double, angle: Double): Pt {
        if (angle == 0.0) return Pt(px, py)
        val s = sin(angle)
        val c = cos(angle)
        val dx = px - cx
        val dy = py - cy
        return Pt(cx + dx * c - dy * s, cy + dx * s + dy * c)
    }

    private fun distToSegSq(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = (if (l2 != 0.0) ((px - ax) * dx + (py - ay) * dy) / l2 else 0.0).coerceIn(0.0, 1.0)
        val x = ax + t * dx
        val y = ay + t * dy
        return (px - x) * (px - x) + (py - y) * (py - y)
    }

    fun distToPolyline(px: Double, py: Double, pts: List<Double>, stride: Int = 2, closed: Boolean = false): Double {
        val n = pts.size / stride
        if (n == 0) return Double.POSITIVE_INFINITY
        if (n == 1) return hypot(px - pts[0], py - pts[1])
        var best = Double.POSITIVE_INFINITY
        for (i in 0 until n - 1 + (if (closed) 1 else 0)) {
            val a = (i % n) * stride
            val b = ((i + 1) % n) * stride
            best = min(best, distToSegSq(px, py, pts[a], pts[a + 1], pts[b], pts[b + 1]))
        }
        return sqrt(best)
    }

    fun pointInPolygon(px: Double, py: Double, pts: List<Double>): Boolean {
        var inside = false
        val n = pts.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = pts[i * 2]
            val yi = pts[i * 2 + 1]
            val xj = pts[j * 2]
            val yj = pts[j * 2 + 1]
            if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    fun pointInEllipse(px: Double, py: Double, cx: Double, cy: Double, rx: Double, ry: Double): Boolean {
        if (rx <= 0 || ry <= 0) return false
        val dx = (px - cx) / rx
        val dy = (py - cy) / ry
        return dx * dx + dy * dy <= 1
    }

    fun segIntersects(ax: Double, ay: Double, bx: Double, by: Double, r: Bounds): Boolean {
        if (r.contains(ax, ay) || r.contains(bx, by)) return true
        val edges = listOf(
            listOf(r.x, r.y, r.x + r.w, r.y), listOf(r.x + r.w, r.y, r.x + r.w, r.y + r.h),
            listOf(r.x + r.w, r.y + r.h, r.x, r.y + r.h), listOf(r.x, r.y + r.h, r.x, r.y),
        )
        return edges.any { (cx, cy, dx, dy) ->
            val d1 = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
            val d2 = (bx - ax) * (dy - ay) - (by - ay) * (dx - ax)
            val d3 = (dx - cx) * (ay - cy) - (dy - cy) * (ax - cx)
            val d4 = (dx - cx) * (by - cy) - (dy - cy) * (bx - cx)
            d1 * d2 < 0 && d3 * d4 < 0
        }
    }

    /** mulberry32 seeded from a string: each shape wobbles its own way, the same way on every redraw. */
    fun seededRand(str: String): () -> Double {
        var h = 1779033703 xor str.length
        for (c in str) {
            h = (h xor c.code) * 3432918353L.toInt()
            h = (h shl 13) or (h ushr 19)
        }
        var a = h
        return {
            a += 0x6d2b79f5
            var t = (a xor (a ushr 15)) * (1 or a)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
        }
    }

    private fun jsRound(v: Double) = floor(v + 0.5).toInt()

    fun wobblePolyline(pts: List<Double>, seed: String, step: Double = 24.0, amp: Double = 1.6, closed: Boolean = true): List<Double> {
        val rand = seededRand(seed)
        val out = ArrayList<Double>()
        val n = pts.size / 2
        val segs = if (closed) n else n - 1
        var ph = rand() * PI * 2
        val freq = 0.35 + rand() * 0.2
        for (i in 0 until segs) {
            val ax = pts[(i % n) * 2]
            val ay = pts[(i % n) * 2 + 1]
            val bx = pts[((i + 1) % n) * 2]
            val by = pts[((i + 1) % n) * 2 + 1]
            val len = hypot(bx - ax, by - ay)
            val count = max(1, jsRound(len / step))
            val d = if (len == 0.0) 1.0 else len
            val nx = -(by - ay) / d
            val ny = (bx - ax) / d
            for (k in 0 until count) {
                val t = k.toDouble() / count
                val w = (if (k == 0) 0.3 else 1.0) * sin(ph) * amp
                ph += freq
                out.add(ax + (bx - ax) * t + nx * w); out.add(ay + (by - ay) * t + ny * w)
            }
        }
        if (!closed) { out.add(pts[(n - 1) * 2]); out.add(pts[(n - 1) * 2 + 1]) }
        return out
    }

    /** A hand-drawn polygon: each edge one gentle bow, every corner a hair off true. A dense closed polyline. */
    fun bowPolygon(pts: List<Double>, seed: String, bow: Double = 0.006, maxBow: Double = 1.3, jitter: Double = 0.45, step: Double = 10.0): List<Double> {
        val rand = seededRand(seed)
        val n = pts.size / 2
        val c = DoubleArray(n * 2) { pts[it] + (rand() * 2 - 1) * jitter }
        val out = ArrayList<Double>()
        for (i in 0 until n) {
            val ax = c[i * 2]
            val ay = c[i * 2 + 1]
            val bx = c[((i + 1) % n) * 2]
            val by = c[((i + 1) % n) * 2 + 1]
            val len = hypot(bx - ax, by - ay)
            val d = if (len == 0.0) 1.0 else len
            val nx = -(by - ay) / d
            val ny = (bx - ax) / d
            val k = (rand() * 2 - 1) * min(maxBow, len * bow)
            val count = max(1, ceil(len / step).toInt())
            for (s in 0 until count) {
                val t = s.toDouble() / count
                val off = 4 * t * (1 - t) * k
                out.add(ax + (bx - ax) * t + nx * off); out.add(ay + (by - ay) * t + ny * off)
            }
        }
        return out
    }

    fun geoPolygon(geo: String?, w: Double, h: Double): List<Double> = when (geo) {
        "triangle" -> listOf(w / 2, 0.0, w, h, 0.0, h)
        "diamond" -> listOf(w / 2, 0.0, w, h / 2, w / 2, h, 0.0, h / 2)
        "hexagon" -> { val ix = w * 0.25; listOf(ix, 0.0, w - ix, 0.0, w, h / 2, w - ix, h, ix, h, 0.0, h / 2) }
        "star" -> {
            val cx = w / 2
            val cy = h / 2
            (0 until 10).flatMap { i ->
                val r = if (i % 2 == 0) 1.0 else 0.45
                val a = -PI / 2 + i * PI / 5
                listOf(cx + cos(a) * r * cx, cy + sin(a) * r * cy)
            }
        }
        "cloud" -> cloudPolygon(w, h)
        else -> listOf(0.0, 0.0, w, 0.0, w, h, 0.0, h)
    }

    fun ellipsePolygon(w: Double, h: Double, n: Int = 32): List<Double> = (0 until n).flatMap { i ->
        val a = i.toDouble() / n * PI * 2
        listOf(w / 2 + cos(a) * w / 2, h / 2 + sin(a) * h / 2)
    }

    val CLOUD_START = Pt(0.15, 0.62)

    /** Cubic Bezier segments (c1, c2, end) in fractions of w and h, each from the end of the last. */
    val CLOUD_CURVES: List<List<Double>> = listOf(
        listOf(0.02, 0.60, 0.02, 0.38, 0.16, 0.35), listOf(0.16, 0.15, 0.36, 0.10, 0.46, 0.20), listOf(0.54, 0.10, 0.74, 0.10, 0.82, 0.32),
        listOf(0.98, 0.32, 0.98, 0.58, 0.84, 0.60), listOf(0.82, 0.74, 0.66, 0.80, 0.55, 0.75), listOf(0.44, 0.70, 0.28, 0.78, 0.24, 0.68),
        listOf(0.22, 0.65, 0.18, 0.62, 0.15, 0.62),
    )

    fun cloudPolygon(w: Double, h: Double, steps: Int = 12): List<Double> {
        var px = CLOUD_START.x * w
        var py = CLOUD_START.y * h
        val pts = arrayListOf(px, py)
        for (c in CLOUD_CURVES) {
            val x1 = c[0] * w; val y1 = c[1] * h; val x2 = c[2] * w; val y2 = c[3] * h; val x3 = c[4] * w; val y3 = c[5] * h
            for (i in 1..steps) {
                val t = i.toDouble() / steps
                val m = 1 - t
                pts.add(m * m * m * px + 3 * m * m * t * x1 + 3 * m * t * t * x2 + t * t * t * x3)
                pts.add(m * m * m * py + 3 * m * m * t * y1 + 3 * m * t * t * y2 + t * t * t * y3)
            }
            px = x3; py = y3
        }
        return pts.subList(0, pts.size - 2)
    }

    /**
     * The pencil's ink: [x, y, pressure] triplets in, a closed [x, y] outline out; width follows pressure, or speed when the device
     * reports none (0.5), with tapered tips.
     */
    fun strokeOutline(pts: List<Double>, size: Double = 4.0, simulate: Boolean = true, thinning: Double = 0.55, streamline: Double = 0.32): List<Double> {
        val n = pts.size / 3
        if (n == 0) return emptyList()
        if (n == 1) return dotOutline(pts[0], pts[1], size / 2)
        val sp = DoubleArray(n * 2)
        sp[0] = pts[0]; sp[1] = pts[1]
        for (i in 1 until n) {
            sp[i * 2] = sp[(i - 1) * 2] + (pts[i * 3] - sp[(i - 1) * 2]) * (1 - streamline)
            sp[i * 2 + 1] = sp[(i - 1) * 2 + 1] + (pts[i * 3 + 1] - sp[(i - 1) * 2 + 1]) * (1 - streamline)
        }
        val radii = DoubleArray(n)
        var vel = 0.0
        for (i in 0 until n) {
            var p = pts[i * 3 + 2]
            val real = p > 0 && p != 0.5
            if (!real && simulate) {
                val d = if (i > 0) hypot(sp[i * 2] - sp[(i - 1) * 2], sp[i * 2 + 1] - sp[(i - 1) * 2 + 1]) else 0.0
                vel += (min(1.0, d / (size * 1.8)) - vel) * 0.35
                p = 1 - vel * 0.75
            } else if (!real) p = 0.6
            radii[i] = max(0.35, size / 2 * (1 - thinning + thinning * p))
        }
        val span = size * 2
        fun ease(from: Int, step: Int) {
            var d = 0.0
            var i = from
            while (i in 0 until n) {
                if (i != from) d += hypot(sp[i * 2] - sp[(i - step) * 2], sp[i * 2 + 1] - sp[(i - step) * 2 + 1])
                if (d >= span) break
                radii[i] *= 0.5 + 0.5 * (d / span)
                i += step
            }
        }
        ease(0, 1)
        ease(n - 1, -1)
        val left = ArrayList<Double>()
        val right = ArrayList<Double>()
        for (i in 0 until n) {
            val x = sp[i * 2]
            val y = sp[i * 2 + 1]
            val a = max(0, i - 1)
            val b = min(n - 1, i + 1)
            var dx = sp[b * 2] - sp[a * 2]
            var dy = sp[b * 2 + 1] - sp[a * 2 + 1]
            val len = hypot(dx, dy)
            if (len < 0.001) {
                if (left.isNotEmpty()) continue
                dx = 1.0; dy = 0.0
            } else { dx /= len; dy /= len }
            val r = radii[i]
            left.add(x - dy * r); left.add(y + dx * r)
            right.add(x + dy * r); right.add(y - dx * r)
        }
        if (left.isEmpty()) return dotOutline(sp[0], sp[1], radii[0])
        val out = ArrayList(left)
        cap(out, sp[(n - 1) * 2], sp[(n - 1) * 2 + 1], right[right.size - 2], right[right.size - 1], left[left.size - 2], left[left.size - 1])
        var i = right.size - 2
        while (i >= 0) { out.add(right[i]); out.add(right[i + 1]); i -= 2 }
        cap(out, sp[0], sp[1], left[0], left[1], right[0], right[1])
        return out
    }

    /** A rounded cap: the short arc around (cx, cy) to point b, starting at point a. */
    private fun cap(out: MutableList<Double>, cx: Double, cy: Double, ax: Double, ay: Double, bx: Double, by: Double) {
        val a0 = atan2(ay - cy, ax - cx)
        var a1 = atan2(by - cy, bx - cx)
        while (a1 < a0) a1 += PI * 2
        val r = hypot(ax - cx, ay - cy)
        val steps = max(2, ceil((a1 - a0) / 0.5).toInt())
        for (i in 1 until steps) {
            val a = a0 + (a1 - a0) * i / steps
            out.add(cx + cos(a) * r); out.add(cy + sin(a) * r)
        }
        out.add(bx); out.add(by)
    }

    private fun dotOutline(x: Double, y: Double, r: Double): List<Double> {
        val rr = max(r, 0.75)
        return (0 until 12).flatMap { i -> val a = i / 12.0 * PI * 2; listOf(x + cos(a) * rr, y + sin(a) * rr) }
    }

    fun finite(v: Double, fallback: Double) = if (v.isFinite()) v else fallback
    fun angleSnap(a: Double) = floor(a / (PI / 12) + 0.5) * (PI / 12)
    fun nearlyZero(v: Double) = abs(v) < 1e-12
}
