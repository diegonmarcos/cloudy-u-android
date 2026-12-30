package com.diegonmarcos.cloudcanvas.board

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/* Quickdraw's shape definitions (MIT port): bounds, text layout, hit testing, marquee and scaling for every board shape type. */

/** The one thing layout needs from the text engine; the screen measures with Compose, the tests with a fixed advance. */
fun interface TextWidth {
    fun width(text: String, fontSize: Double, font: String): Double
}

class TextLayout(val lines: List<Pair<String, Double>>, val fontSize: Double, val font: String, val lineHeight: Double, val w: Double, val h: Double) {
    val textHeight: Double get() = lines.size * lineHeight
}

class Outline(val smooth: Boolean, val pts: List<Double>)

class BoardShapes(private val measure: TextWidth) {
    private val cache = HashMap<String, TextLayout>()

    /** A font that arrives late changes every box. */
    fun resetLayouts() = cache.clear()

    private val tokens = Regex("\\s+|\\S+")

    fun wrap(text: String, font: String, fontSize: Double, maxW: Double): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        for (para in text.split("\n")) {
            if (para.isEmpty()) { out.add("" to 0.0); continue }
            var line = ""
            for (m in tokens.findAll(para)) {
                val word = m.value
                val test = line + word
                if (line.isNotEmpty() && maxW > 0 && measure.width(test, fontSize, font) > maxW) {
                    out.add(line to measure.width(line, fontSize, font))
                    line = word.trimStart()
                } else line = test
            }
            out.add(line to measure.width(line, fontSize, font))
        }
        return out
    }

    fun textLayout(s: Shape): TextLayout {
        val p = s.props
        val fontSize = BoardPalette.fontSize(p.size) * (p.scale ?: 1.0)
        val font = p.font ?: "draw"
        val maxW = if (p.autosize == false && p.w != null) p.w else 0.0
        val text = p.text ?: ""
        return cache.getOrPut("t|$fontSize|$font|$maxW|$text") {
            val lh = fontSize * 1.32
            val lines = wrap(text, font, fontSize, maxW)
            val w = if (maxW > 0) maxW else max(8.0, lines.maxOf { it.second }) + 2
            TextLayout(lines, fontSize, font, lh, w, max(lh, lines.size * lh))
        }
    }

    /** A sticky note: [TextLayout.h] is the paper's height before the shape's scale. */
    fun noteLayout(s: Shape): TextLayout {
        val p = s.props
        val fontSize = BoardPalette.noteFontSize(p.size)
        val font = p.font ?: "draw"
        val text = p.text ?: ""
        return cache.getOrPut("n|$fontSize|$font|$text") {
            val lh = fontSize * 1.35
            val lines = wrap(text, font, fontSize, NOTE_W - NOTE_PAD * 2)
            TextLayout(lines, fontSize, font, lh, NOTE_W, max(NOTE_W, lines.size * lh + NOTE_PAD * 2))
        }
    }

    fun labelLayout(s: Shape): TextLayout? {
        val p = s.props
        val label = p.label
        if (label.isNullOrEmpty()) return null
        val fontSize = BoardPalette.fontSize(p.labelSize ?: "s") * (p.labelScale ?: 1.0)
        val font = p.font ?: "draw"
        val maxW = max(24.0, (p.w ?: 1.0) - LABEL_PAD * 2)
        return cache.getOrPut("l|$fontSize|$font|$maxW|$label") {
            val lh = fontSize * 1.3
            val lines = wrap(label, font, fontSize, maxW)
            TextLayout(lines, fontSize, font, lh, maxW, lines.size * lh)
        }
    }

    /** Bounds with the origin at the shape's x, y, unrotated. */
    fun localBounds(s: Shape): Bounds {
        val p = s.props
        return when (s.type) {
            "draw", "highlight" -> {
                val b = Geometry.ptsBounds(p.pts ?: emptyList(), 3)
                val m = BoardPalette.size(p.size) * (if (s.type == "highlight") BoardPalette.HIGHLIGHT_SCALE / 2 else 0.75)
                b.expand(m)
            }
            "arrow", "line" -> {
                val bend = abs(p.bend ?: 0.0)
                val dx = p.dx ?: 0.0
                val dy = p.dy ?: 0.0
                Bounds(min(0.0, dx) - bend, min(0.0, dy) - bend, abs(dx) + bend * 2, abs(dy) + bend * 2)
            }
            "text" -> textLayout(s).let { Bounds(0.0, 0.0, it.w, it.h) }
            "note" -> (p.scale ?: 1.0).let { Bounds(0.0, 0.0, NOTE_W * it, noteLayout(s).h * it) }
            "image" -> Bounds(0.0, 0.0, p.w ?: 0.0, p.h ?: 0.0)
            else -> Bounds(0.0, 0.0, p.w ?: 1.0, p.h ?: 1.0)
        }
    }

    /** Axis-aligned page bounds, rotation included. */
    fun pageBounds(s: Shape): Bounds {
        val lb = localBounds(s)
        if (s.rot == 0.0) return Bounds(s.x + lb.x, s.y + lb.y, lb.w, lb.h)
        val c = corners(s, lb)
        val minX = c.minOf { it.x }
        val minY = c.minOf { it.y }
        return Bounds(minX, minY, c.maxOf { it.x } - minX, c.maxOf { it.y } - minY)
    }

    /** The four corners of the shape's own frame, rotated. */
    fun corners(s: Shape, lb: Bounds = localBounds(s)): List<Pt> {
        val cx = s.x + lb.x + lb.w / 2
        val cy = s.y + lb.y + lb.h / 2
        val x0 = s.x + lb.x
        val y0 = s.y + lb.y
        return listOf(Pt(x0, y0), Pt(x0 + lb.w, y0), Pt(x0 + lb.w, y0 + lb.h), Pt(x0, y0 + lb.h)).map { Geometry.rotate(it.x, it.y, cx, cy, s.rot) }
    }

    /** A page point in the shape's local space. */
    fun toLocal(s: Shape, px: Double, py: Double): Pt {
        if (s.rot == 0.0) return Pt(px - s.x, py - s.y)
        val lb = localBounds(s)
        val r = Geometry.rotate(px, py, s.x + lb.x + lb.w / 2, s.y + lb.y + lb.h / 2, -s.rot)
        return Pt(r.x - s.x, r.y - s.y)
    }

    /** The outline a hand-drawn ('draw' dash) geo is stroked along. */
    fun geoOutline(s: Shape): Outline {
        val p = s.props
        val w = p.w ?: 1.0
        val h = p.h ?: 1.0
        return when (p.geo) {
            "ellipse" -> Outline(true, Geometry.wobblePolyline(Geometry.ellipsePolygon(w, h, 48), s.id, 34.0, min(0.9, (w + h) / 400 + 0.3)))
            "cloud" -> Outline(true, Geometry.wobblePolyline(Geometry.cloudPolygon(w, h), s.id, 30.0, min(0.8, (w + h) / 400 + 0.3)))
            else -> Outline(false, Geometry.bowPolygon(Geometry.geoPolygon(p.geo, w, h), s.id))
        }
    }

    /** The page point (px, py) touches the shape within [tol]. */
    fun hit(s: Shape, px: Double, py: Double, tol: Double): Boolean {
        val p = s.props
        val wide = tol + BoardPalette.size(p.size) * 2
        if (!pageBounds(s).expand(wide).contains(px, py)) return false
        val l = toLocal(s, px, py)
        return when (s.type) {
            "draw" -> Geometry.distToPolyline(l.x, l.y, p.pts ?: emptyList(), 3) <= tol + BoardPalette.size(p.size) * 0.9
            "highlight" -> Geometry.distToPolyline(l.x, l.y, p.pts ?: emptyList(), 3) <= tol + BoardPalette.size(p.size) * BoardPalette.HIGHLIGHT_SCALE / 2
            "geo" -> {
                val edge = tol + BoardPalette.size(p.size)
                val w = p.w ?: 1.0
                val h = p.h ?: 1.0
                val solid = p.fill != "none" || !p.label.isNullOrEmpty()
                if (p.geo == "ellipse") {
                    val rx = w / 2
                    val ry = h / 2
                    val near = rx > 0 && ry > 0 && Geometry.pointInEllipse(l.x, l.y, rx, ry, rx + edge, ry + edge) &&
                        !Geometry.pointInEllipse(l.x, l.y, rx, ry, max(0.5, rx - edge), max(0.5, ry - edge))
                    near || (solid && Geometry.pointInEllipse(l.x, l.y, rx, ry, rx, ry))
                } else {
                    val poly = Geometry.geoPolygon(p.geo, w, h)
                    (solid && Geometry.pointInPolygon(l.x, l.y, poly)) || Geometry.distToPolyline(l.x, l.y, poly, 2, true) <= edge
                }
            }
            "arrow", "line" -> Geometry.distToPolyline(l.x, l.y, linePts(p), 2) <= tol + BoardPalette.size(p.size)
            "text", "note", "image" -> localBounds(s).expand(tol).contains(l.x, l.y)
            else -> false
        }
    }

    fun marqueeHits(s: Shape, rect: Bounds): Boolean {
        if (!pageBounds(s).intersects(rect)) return false
        if (s.type == "text" || s.type == "note" || s.type == "image") return true
        val p = s.props
        if (s.type == "geo" && p.fill != "none") return true
        if (s.rot != 0.0) return true
        val local = Bounds(rect.x - s.x, rect.y - s.y, rect.w, rect.h)
        var stride = 2
        val pts: List<Double> = when (s.type) {
            "draw", "highlight" -> { stride = 3; p.pts ?: emptyList() }
            "arrow", "line" -> linePts(p)
            "geo" -> Geometry.geoPolygon(p.geo, p.w ?: 1.0, p.h ?: 1.0)
                .also { if (Geometry.pointInPolygon(local.x + local.w / 2, local.y + local.h / 2, it)) return true }
            else -> return true
        }
        val n = pts.size / stride
        if (n == 1) return local.contains(pts[0], pts[1])
        for (i in 0 until n - 1) if (Geometry.segIntersects(pts[i * stride], pts[i * stride + 1], pts[(i + 1) * stride], pts[(i + 1) * stride + 1], local)) return true
        return s.type == "geo" && n > 2 && Geometry.segIntersects(pts[(n - 1) * stride], pts[(n - 1) * stride + 1], pts[0], pts[1], local)
    }

    companion object {
        const val NOTE_W = 200.0
        const val NOTE_PAD = 20.0
        const val LABEL_PAD = 12.0

        /** The line or arrow as a polyline: two points when straight, else the quadratic through its bend. */
        fun linePts(p: Props): List<Double> {
            val dx = p.dx ?: 0.0
            val dy = p.dy ?: 0.0
            val bend = p.bend ?: 0.0
            if (bend == 0.0) return listOf(0.0, 0.0, dx, dy)
            val len = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
            val cx = dx / 2 + -dy / len * bend * 2
            val cy = dy / 2 + dx / len * bend * 2
            return (0..16).flatMap { i ->
                val t = i / 16.0
                val m = 1 - t
                listOf(2 * m * t * cx + t * t * dx, 2 * m * t * cy + t * t * dy)
            }
        }

        /** Scales the shape's local geometry about its origin; the caller moves x, y. */
        fun scale(s: Shape, sx: Double, sy: Double): Shape {
            val p = s.props
            val k = sqrt(abs(sx * sy))
            val next = when (s.type) {
                "draw", "highlight" -> p.copy(pts = p.pts?.mapIndexed { i, v -> when (i % 3) { 0 -> v * sx; 1 -> v * sy; else -> v } })
                "geo", "image" -> p.copy(w = max(1.0, (p.w ?: 1.0) * sx), h = max(1.0, (p.h ?: 1.0) * sy))
                "arrow", "line" -> p.copy(dx = (p.dx ?: 0.0) * sx, dy = (p.dy ?: 0.0) * sy, bend = p.bend?.let { if (it != 0.0) it * k else it })
                "text" -> p.copy(scale = max(0.2, (p.scale ?: 1.0) * k), w = if (p.autosize == false && p.w != null) p.w * sx else p.w)
                "note" -> p.copy(scale = max(0.3, (p.scale ?: 1.0) * k))
                else -> p
            }
            return s.copy(props = next)
        }
    }
}
