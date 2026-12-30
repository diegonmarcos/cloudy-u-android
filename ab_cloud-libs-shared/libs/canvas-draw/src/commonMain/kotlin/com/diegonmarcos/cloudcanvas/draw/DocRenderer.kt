package com.diegonmarcos.cloudcanvas.draw

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

/** Replays a document's layers onto one bitmap per layer; the Compose canvas draws those bitmaps, the PNG export flattens them. */
class DocRenderer(fonts: FontFamily.Resolver) {
    private class Entry(var bitmap: ImageBitmap, var done: List<Op>)

    // density 1: a font size in sp is that many document pixels
    private val text = TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr)

    private val entries = HashMap<Int, Entry>()

    fun bitmap(id: Int): ImageBitmap? = entries[id]?.bitmap

    /** Brings every layer's bitmap in line with [state]: only the new ops are drawn when a layer just grew, else the layer is replayed. */
    fun sync(state: DocState) {
        val live = state.layers.map { it.id }.toSet()
        entries.keys.filter { it !in live }.forEach { entries.remove(it)?.bitmap?.release() }
        for (layer in state.layers) {
            var e = entries[layer.id]
            if (e == null || e.bitmap.width != state.width || e.bitmap.height != state.height) {
                e?.bitmap?.release()
                e = Entry(ImageBitmap(state.width, state.height), emptyList())
                entries[layer.id] = e
            }
            val ops = layer.ops
            val prev = e.done
            val grew = ops.size >= prev.size && (prev.isEmpty() || ops[prev.size - 1] === prev[prev.size - 1]) &&
                (prev.size < 2 || ops[0] === prev[0])
            if (grew) {
                if (ops.size > prev.size) {
                    val c = Canvas(e.bitmap)
                    for (i in prev.size until ops.size) draw(c, e.bitmap, ops[i])
                }
            } else {
                val c = Canvas(e.bitmap)
                c.drawRect(Rect(0f, 0f, state.width.toFloat(), state.height.toFloat()), Paint().apply { blendMode = BlendMode.Clear })
                for (op in ops) draw(c, e.bitmap, op)
            }
            e.done = ops
        }
    }

    /** The pixels of every layer for the flatten/eyedropper functions of [Pixels]. */
    fun layerPixels(state: DocState): List<Pixels.LayerPixels> = state.layers.map { l ->
        val px = IntArray(state.width * state.height)
        bitmap(l.id)?.readPixels(px)
        Pixels.LayerPixels(px, l.visible, l.opacity)
    }

    fun flatten(state: DocState): IntArray = Pixels.composite(state.width, state.height, layerPixels(state), state.background)

    fun release() {
        entries.values.forEach { it.bitmap.release() }
        entries.clear()
    }

    private fun draw(c: Canvas, bmp: ImageBitmap, op: Op) {
        when (op) {
            is Op.Stroke -> when (op.tool) {
                Tool.Airbrush -> drawAirbrush(c, op)
                Tool.Ink -> drawInk(c, op)
                Tool.Smudge -> drawSmudge(c, bmp, op)
                else -> drawStroke(c, op)
            }
            is Op.Shape -> {
                val p = paint(op.color, op.opacity, if (op.filled && op.kind != Tool.Line) PaintingStyle.Fill else PaintingStyle.Stroke, op.size)
                val r = Rect(minOf(op.a.x, op.b.x), minOf(op.a.y, op.b.y), maxOf(op.a.x, op.b.x), maxOf(op.a.y, op.b.y))
                when (op.kind) {
                    Tool.Line -> c.drawLine(Offset(op.a.x, op.a.y), Offset(op.b.x, op.b.y), p)
                    Tool.Ellipse -> c.drawOval(r, p)
                    else -> c.drawRect(r, p)
                }
            }
            is Op.Text -> {
                val size = (op.size * 3f).coerceAtLeast(12f)
                val style = TextStyle(color = Color(op.color).copy(alpha = alphaOf(op.color, op.opacity)), fontSize = size.sp)
                val laid = text.measure(op.text, style, softWrap = false)
                c.save()
                c.translate(op.at.x, op.at.y - laid.firstBaseline) // op.at is the baseline's left end
                laid.multiParagraph.paint(c, style.color)
                c.restore()
            }
            is Op.Fill -> {
                val w = bmp.width
                val h = bmp.height
                val px = IntArray(w * h)
                bmp.readPixels(px)
                val a = (((op.color ushr 24) / 255f) * op.opacity * 255f + 0.5f).toInt().coerceIn(0, 255)
                val col = (a shl 24) or (op.color and 0xFFFFFF)
                if (Pixels.floodFill(px, w, h, op.at.x.toInt(), op.at.y.toInt(), col, op.tolerance) > 0)
                    c.drawImage(imageFromArgb(px, w, h), Offset.Zero, Paint().apply { blendMode = BlendMode.Src })
            }
            is Op.Image -> {
                val src = op.bitmap as? ImageBitmap ?: return
                val s = minOf(bmp.width.toFloat() / src.width, bmp.height.toFloat() / src.height)
                c.save()
                c.translate((bmp.width - src.width * s) / 2f, (bmp.height - src.height * s) / 2f)
                c.scale(s, s)
                c.drawImage(src, Offset.Zero, Paint().apply { filterQuality = FilterQuality.Low })
                c.restore()
            }
        }
    }

    companion object {
        private fun paint(color: Int, opacity: Float, style: PaintingStyle, width: Float): Paint = Paint().apply {
            isAntiAlias = true
            this.style = style
            strokeWidth = width
            strokeCap = StrokeCap.Round
            strokeJoin = StrokeJoin.Round
            this.color = Color(color)
            alpha = alphaOf(color, opacity)
        }

        /** The alpha of [color] scaled by [opacity], in whole 255ths. */
        private fun alphaOf(color: Int, opacity: Float): Float =
            (((color ushr 24) / 255f) * opacity.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255) / 255f

        /** The stroke width of a tool at brush size [size]. */
        fun widthOf(tool: Tool, size: Float): Float = when (tool) {
            Tool.Pencil -> (size * 0.35f).coerceAtLeast(1f)
            Tool.Marker -> size * 1.6f
            Tool.Airbrush -> size * 2f
            Tool.Smudge -> size * 1.2f
            else -> size
        }

        fun smoothPath(pts: List<Pt>): Path {
            val path = Path()
            if (pts.isEmpty()) return path
            path.moveTo(pts[0].x, pts[0].y)
            if (pts.size == 1) { path.lineTo(pts[0].x + 0.01f, pts[0].y); return path }
            for (i in 1 until pts.size - 1) {
                val mx = (pts[i].x + pts[i + 1].x) / 2f
                val my = (pts[i].y + pts[i + 1].y) / 2f
                path.quadraticTo(pts[i].x, pts[i].y, mx, my)
            }
            path.lineTo(pts.last().x, pts.last().y)
            return path
        }

        /** #1865 Airbrush: the stroke's deterministic spray of soft dabs ([Brushes.airbrushDabs]), each at a third of the opacity. */
        private fun drawAirbrush(c: Canvas, op: Op.Stroke) {
            val p = paint(op.color, op.opacity * 0.35f, PaintingStyle.Fill, 1f)
            for (d in Brushes.airbrushDabs(op.pts, op.size)) c.drawCircle(Offset(d.x, d.y), d.r, p)
        }

        /** #1865 Ink: each segment as wide as its speed allows ([Brushes.inkWidth]), times the pressure. */
        private fun drawInk(c: Canvas, op: Op.Stroke) {
            val p = paint(op.color, op.opacity, PaintingStyle.Stroke, op.size)
            if (op.pts.size == 1) {
                c.drawCircle(Offset(op.pts[0].x, op.pts[0].y), maxOf(op.size * op.pts[0].p, 1f) / 2f, paint(op.color, op.opacity, PaintingStyle.Fill, op.size))
                return
            }
            for (i in 1 until op.pts.size) {
                val a = op.pts[i - 1]
                val b = op.pts[i]
                val len = hypot(b.x - a.x, b.y - a.y)
                p.strokeWidth = Brushes.inkWidth(op.size * (a.p + b.p) / 2f, len)
                c.drawLine(Offset(a.x, a.y), Offset(b.x, b.y), p)
            }
        }

        /** #1865 Smudge: drags the colour under the finger along the stroke (picked up with [Brushes.SMUDGE_PICKUP] per dab). */
        private fun drawSmudge(c: Canvas, bmp: ImageBitmap, op: Op.Stroke) {
            if (op.pts.isEmpty()) return
            val r = widthOf(Tool.Smudge, op.size) / 2f
            val one = IntArray(1)
            fun at(pt: Pt): Int {
                bmp.readPixels(one, pt.x.toInt().coerceIn(0, bmp.width - 1), pt.y.toInt().coerceIn(0, bmp.height - 1), 1, 1)
                return one[0]
            }
            var carry = at(op.pts[0])
            val p = Paint().apply { isAntiAlias = true }
            for (pt in op.pts) {
                carry = Brushes.mix(carry, at(pt), Brushes.SMUDGE_PICKUP)
                p.color = Color(carry)
                p.alpha = (((carry ushr 24) / 255f) * op.opacity.coerceIn(0f, 1f) * 0.6f * 255f + 0.5f).toInt().coerceIn(0, 255) / 255f
                c.drawCircle(Offset(pt.x, pt.y), maxOf(r * pt.p, 1f), p)
            }
        }

        private fun drawStroke(c: Canvas, op: Op.Stroke) {
            val erase = op.tool == Tool.Eraser
            val w = widthOf(op.tool, op.size)
            val opacity = if (op.tool == Tool.Marker) op.opacity * 0.6f else op.opacity
            val color = if (erase) 0xFF000000.toInt() else op.color
            val alpha = if (erase) 1f else opacity
            val p = paint(color, alpha, PaintingStyle.Stroke, w)
            if (erase) p.blendMode = BlendMode.Clear
            if (op.tool == Tool.Marker) p.strokeCap = StrokeCap.Square
            if (op.pts.size == 1) {
                val q = paint(color, alpha, PaintingStyle.Fill, w).apply { if (erase) blendMode = BlendMode.Clear }
                c.drawCircle(Offset(op.pts[0].x, op.pts[0].y), maxOf(w * op.pts[0].p, 1f) / 2f, q)
                return
            }
            if (op.pts.any { it.p != 1f }) {
                // pressure: each segment at the width of its mean pressure
                for (i in 1 until op.pts.size) {
                    val a = op.pts[i - 1]
                    val b = op.pts[i]
                    p.strokeWidth = maxOf(w * (a.p + b.p) / 2f, 1f)
                    c.drawLine(Offset(a.x, a.y), Offset(b.x, b.y), p)
                }
            } else {
                c.drawPath(smoothPath(op.pts), p)
            }
        }
    }
}
