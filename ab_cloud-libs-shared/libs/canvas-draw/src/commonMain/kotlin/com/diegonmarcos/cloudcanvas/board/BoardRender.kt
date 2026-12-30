package com.diegonmarcos.cloudcanvas.board

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcanvas.draw.decodeImage
import com.diegonmarcos.cloudcanvas.draw.encodePng
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

fun boardFont(font: String): FontFamily = when (font) {
    "sans" -> FontFamily.SansSerif
    "mono" -> FontFamily.Monospace
    else -> FontFamily.Serif
}

/** The picture inside a base64 data URL. */
@OptIn(ExperimentalEncodingApi::class)
fun dataUrlImage(src: String): ImageBitmap? = runCatching { decodeImage(Base64.decode(src.substringAfter("base64,"))) }.getOrNull()

/** Draws a board; text is measured at density 1, so a font size is a page unit. */
class BoardRenderer(fonts: FontFamily.Resolver) : TextWidth {
    val measurer = TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr)
    private val images = HashMap<String, ImageBitmap?>()

    private fun style(fontSize: Double, font: String) = TextStyle(fontSize = fontSize.toFloat().sp, fontFamily = boardFont(font), fontWeight = FontWeight.Medium)

    override fun width(text: String, fontSize: Double, font: String): Double = measurer.measure(text, style(fontSize, font), softWrap = false).size.width.toDouble()

    private fun DrawScope.line(text: String, layout: TextLayout, color: Color, x: Double, top: Double, align: Int) {
        if (text.isEmpty()) return
        val r = measurer.measure(text, style(layout.fontSize, layout.font), softWrap = false)
        val left = when (align) { 0 -> x - r.size.width / 2.0; 1 -> x - r.size.width; else -> x }
        drawText(r, color, Offset(left.toFloat(), (top + (layout.lineHeight - r.size.height) / 2).toFloat()))
    }

    private fun smooth(path: Path, pts: List<Double>, closed: Boolean) {
        val n = pts.size / 2
        if (n < 1) return
        fun f(i: Int) = pts[i].toFloat()
        path.moveTo(f(0), f(1))
        if (n < 3) { for (i in 1 until n) path.lineTo(f(i * 2), f(i * 2 + 1)); return }
        for (i in 1 until n - 1) {
            path.quadraticTo(f(i * 2), f(i * 2 + 1), (f(i * 2) + f(i * 2 + 2)) / 2, (f(i * 2 + 1) + f(i * 2 + 3)) / 2)
        }
        path.lineTo(f((n - 1) * 2), f((n - 1) * 2 + 1))
        if (closed) path.close()
    }

    private fun polygon(path: Path, pts: List<Double>) {
        path.moveTo(pts[0].toFloat(), pts[1].toFloat())
        for (i in 1 until pts.size / 2) path.lineTo(pts[i * 2].toFloat(), pts[i * 2 + 1].toFloat())
    }

    private fun stroke(dash: String?, w: Double): Stroke {
        val f = w.toFloat()
        val effect = when (dash) {
            "dashed" -> PathEffect.dashPathEffect(floatArrayOf(f * 3.2f, f * 2.6f))
            "dotted" -> PathEffect.dashPathEffect(floatArrayOf(0.01f, f * 2.5f))
            else -> null
        }
        return Stroke(f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect)
    }

    private fun geoPath(shapes: BoardShapes, s: Shape): Path {
        val p = s.props
        val w = p.w ?: 1.0
        val h = p.h ?: 1.0
        val path = Path()
        if (p.dash == "draw") {
            val o = shapes.geoOutline(s)
            if (o.smooth) smooth(path, o.pts, true) else polygon(path, o.pts)
            path.close()
        } else if (p.geo == "ellipse") {
            path.addOval(Rect(0f, 0f, max(1.0, w).toFloat(), max(1.0, h).toFloat()))
        } else if (p.geo == "cloud") {
            path.moveTo((Geometry.CLOUD_START.x * w).toFloat(), (Geometry.CLOUD_START.y * h).toFloat())
            for (c in Geometry.CLOUD_CURVES) {
                path.cubicTo((c[0] * w).toFloat(), (c[1] * h).toFloat(), (c[2] * w).toFloat(), (c[3] * h).toFloat(), (c[4] * w).toFloat(), (c[5] * h).toFloat())
            }
            path.close()
        } else {
            polygon(path, Geometry.geoPolygon(p.geo, w, h))
            path.close()
        }
        return path
    }

    private fun DrawScope.fillGeo(path: Path, s: Shape, theme: BoardTheme) {
        val sw = theme.swatch(s.props.color)
        when (s.props.fill) {
            null, "none" -> {}
            "semi" -> drawPath(path, Color(theme.semi))
            "pattern" -> clipPath(path) {
                // 45 degree hatching on an 8 unit tile
                val w = (s.props.w ?: 1.0).toFloat()
                val h = (s.props.h ?: 1.0).toFloat()
                var k = -8f
                while (k < w + h + 8f) {
                    drawLine(Color(sw.stroke), Offset(k + 4f, 0f), Offset(k + 4f - h - 8f, h + 8f), 1.4f, alpha = 0.55f)
                    k += 8f
                }
            }
            else -> drawPath(path, Color(sw.fill))
        }
    }

    /** One shape in page space (the caller applies the camera). */
    private fun DrawScope.shape(shapes: BoardShapes, doc: BoardDocument, s: Shape, theme: BoardTheme, ghost: Boolean, hideText: Editing?) {
        val p = s.props
        val sw = theme.swatch(p.color)
        val ink = Color(sw.stroke)
        val alpha = if (ghost) 0.3f else 1f
        val lb = shapes.localBounds(s)
        val hidden = hideText?.takeIf { it.id == s.id }
        withTransform({
            if (s.rot != 0.0) rotate((s.rot * 180 / PI).toFloat(), Offset((s.x + lb.x + lb.w / 2).toFloat(), (s.y + lb.y + lb.h / 2).toFloat()))
            translate(s.x.toFloat(), s.y.toFloat())
        }) {
            when (s.type) {
                "draw" -> {
                    val pts = p.pts ?: emptyList()
                    val path = Path()
                    if (p.dash != null && p.dash != "draw") {
                        smooth(path, pts.filterIndexed { i, _ -> i % 3 != 2 }, false)
                        drawPath(path, ink, alpha, stroke(p.dash, BoardPalette.size(p.size)))
                    } else {
                        val outline = Geometry.strokeOutline(pts, BoardPalette.inkSize(p.size), simulate = p.isPen != true)
                        smooth(path, outline, true)
                        path.close()
                        drawPath(path, ink, alpha)
                    }
                }
                "highlight" -> {
                    val path = Path()
                    smooth(path, (p.pts ?: emptyList()).filterIndexed { i, _ -> i % 3 != 2 }, false)
                    // multiply soaks into light paper; on dark paper it would blacken, so lighten glows instead
                    drawPath(
                        path, ink, alpha * BoardPalette.HIGHLIGHT_ALPHA, stroke(null, BoardPalette.size(p.size) * BoardPalette.HIGHLIGHT_SCALE),
                        blendMode = if (theme.id == "dark") BlendMode.Lighten else BlendMode.Multiply,
                    )
                }
                "geo" -> {
                    val path = geoPath(shapes, s)
                    fillGeo(path, s, theme)
                    drawPath(path, ink, alpha, stroke(p.dash, BoardPalette.size(p.size)))
                    val label = shapes.labelLayout(s)
                    if (label != null && hidden?.label != true) {
                        var y = (p.h ?: 1.0) / 2 - label.textHeight / 2
                        for ((text, _) in label.lines) { line(text, label, ink, (p.w ?: 1.0) / 2, y, 0); y += label.lineHeight }
                    }
                }
                "arrow", "line" -> {
                    val w = BoardPalette.size(p.size)
                    val dx = p.dx ?: 0.0
                    val dy = p.dy ?: 0.0
                    val bend = p.bend ?: 0.0
                    val len = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
                    val cx = dx / 2 + -dy / len * bend * 2
                    val cy = dy / 2 + dx / len * bend * 2
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        if (bend != 0.0) quadraticTo(cx.toFloat(), cy.toFloat(), dx.toFloat(), dy.toFloat()) else lineTo(dx.toFloat(), dy.toFloat())
                    }
                    drawPath(path, ink, alpha, stroke(p.dash, w))
                    if (s.type == "arrow") {
                        val a = if (bend != 0.0) atan2(dy - cy, dx - cx) else atan2(dy, dx)
                        val head = min(max(w * 3.2, 12.0), len * 0.4)
                        val chevron = Path().apply {
                            moveTo((dx - cos(a - 0.5) * head).toFloat(), (dy - sin(a - 0.5) * head).toFloat())
                            lineTo(dx.toFloat(), dy.toFloat())
                            lineTo((dx - cos(a + 0.5) * head).toFloat(), (dy - sin(a + 0.5) * head).toFloat())
                        }
                        drawPath(chevron, ink, alpha, stroke(null, w))
                    }
                }
                "text" -> if (hidden == null) {
                    val l = shapes.textLayout(s)
                    val align = when (p.align) { "middle" -> 0; "end" -> 1; else -> 2 }
                    val x = when (align) { 0 -> l.w / 2; 1 -> l.w; else -> 0.0 }
                    var y = 0.0
                    for ((text, _) in l.lines) { line(text, l, ink.copy(alpha = alpha), x, y, align); y += l.lineHeight }
                }
                "note" -> {
                    val l = shapes.noteLayout(s)
                    val k = (p.scale ?: 1.0).toFloat()
                    withTransform({ scale(k, k, Offset.Zero) }) {
                        val size = Size(BoardShapes.NOTE_W.toFloat(), l.h.toFloat())
                        for (i in 1..3) drawRoundRect(Color(0xFF141008), Offset(-i * 1.5f, 4f - i), Size(size.width + i * 3f, size.height + i * 2f), CornerRadius(6f + i), alpha = 0.06f * alpha)
                        drawRoundRect(Color(sw.note), Offset.Zero, size, CornerRadius(6f), alpha = alpha)
                        if (hidden == null) {
                            var y = max(BoardShapes.NOTE_PAD, l.h / 2 - l.textHeight / 2)
                            for ((text, _) in l.lines) { line(text, l, Color(theme.noteText).copy(alpha = alpha), BoardShapes.NOTE_W / 2, y, 0); y += l.lineHeight }
                        }
                    }
                }
                "image" -> {
                    val w = (p.w ?: 0.0).toFloat()
                    val h = (p.h ?: 0.0).toFloat()
                    val id = p.assetId ?: ""
                    val img = images[id] ?: doc.asset(id)?.let { a -> dataUrlImage(a.src)?.also { images[id] = it } }
                    val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(4f))) }
                    if (img != null) clipPath(clip) {
                        withTransform({ scale(w / img.width, h / img.height, Offset.Zero) }) { drawImage(img, alpha = alpha) }
                    } else drawPath(clip, Color(theme.semi))
                }
            }
        }
    }

    /**
     * Paper, grid and shapes in pixels: [cam] is in page units and dp, [density] px per dp. Shapes outside the view are skipped.
     * [ghosts] are the shapes the eraser is over; [editing]'s text is left to the field floating above it.
     */
    fun DrawScope.scene(editor: BoardEditor, cam: Camera, density: Float, background: Boolean = true, ids: Set<String>? = null, editing: Editing? = null) {
        val theme = editor.theme
        if (background) {
            drawRect(Color(theme.background))
            grid(editor.grid, theme, cam, density.toDouble())
        }
        val w = size.width / density / cam.z
        val h = size.height / density / cam.z
        val visible = Bounds(-cam.x, -cam.y, w, h).expand(64 / cam.z)
        val ghosts = (editor.session as? Session.Erasing)?.hits ?: emptySet()
        val z = (cam.z * density).toFloat()
        withTransform({
            translate((cam.x * z).toFloat(), (cam.y * z).toFloat())
            scale(z, z, Offset.Zero)
        }) {
            for (s in editor.sorted()) {
                if (ids != null && s.id !in ids) continue
                val b = editor.shapes.pageBounds(s)
                if (!b.intersects(visible)) continue
                shape(editor.shapes, editor.doc, s, theme, s.id in ghosts, editing)
            }
        }
    }

    /**
     * The lattice in device pixels. Every other mark is drawn at full ink; the marks between fade in as the spacing opens, at the rate
     * that keeps the ink per screen area constant, so zooming never pops.
     */
    private fun DrawScope.grid(grid: String, theme: BoardTheme, cam: Camera, density: Double) {
        if (grid == "none" || cam.z <= 0) return
        val points = grid == "dots" || grid == "crosses"
        val minor = Color(if (points) theme.dotMinor else theme.lineMinor)
        val major = Color(if (points) theme.dotMajor else theme.lineMajor)
        var step = BoardPalette.GRID_STEP / 2
        while (step * cam.z < BoardPalette.GRID_BAND) step *= 2
        while (step * cam.z >= BoardPalette.GRID_BAND * 2) step /= 2
        val r = step * cam.z / BoardPalette.GRID_BAND
        val fade = (if (points) (r * r - 1) / 3 else r - 1).toFloat().coerceIn(0f, 1f)
        val z = cam.z * density
        val width = size.width.toDouble()
        val height = size.height.toDouble()
        val n0 = ceil(-cam.x / step).toInt()
        val m0 = ceil(-cam.y / step).toInt()
        fun axis(first: Int, offset: Double, end: Double) = generateSequence(first) { it + 1 }
            .map { it to (it * step + offset) * z }.takeWhile { it.second <= end }.toList()
        val cols = axis(n0, cam.x, width)
        val rows = axis(m0, cam.y, height)
        val g = BoardPalette.GRID_MAJOR
        fun lineKind(i: Int) = if (i.mod(2 * g) == 0) 2 else if (i.mod(g) == 0) 3 else if (i.mod(2) == 0) 0 else 1
        fun pointKind(n: Int, m: Int) =
            if (n.mod(2 * g) == 0 && m.mod(2 * g) == 0) 2 else if (n.mod(g) == 0 && m.mod(g) == 0) 3 else if (n.mod(2) == 0 && m.mod(2) == 0) 0 else 1
        fun ink(kind: Int): Color {
            val c = if (kind >= 2) major else minor
            return if (kind % 2 == 1) c.copy(alpha = c.alpha * fade) else c
        }
        fun crisp(v: Double) = (v.roundToInt() + 0.5).toFloat()
        fun hline(y: Double, c: Color) = drawLine(c, Offset(0f, crisp(y)), Offset(size.width, crisp(y)), 1f)
        when (grid) {
            "lines", "ruled" -> {
                if (grid == "lines") for ((n, x) in cols) drawLine(ink(lineKind(n)), Offset(crisp(x), 0f), Offset(crisp(x), size.height), 1f)
                for ((m, y) in rows) hline(y, ink(lineKind(m)))
            }
            "crosses" -> for ((m, y) in rows) for ((n, x) in cols) {
                val kind = pointKind(n, m)
                val arm = ((if (kind >= 2) 4.5 else 3.0) * density).toFloat()
                drawLine(ink(kind), Offset(crisp(x) - arm, crisp(y)), Offset(crisp(x) + arm, crisp(y)), 1f)
                drawLine(ink(kind), Offset(crisp(x), crisp(y) - arm), Offset(crisp(x), crisp(y) + arm), 1f)
            }
            "iso" -> {
                // the two 30 degree families make a diamond lattice that stays aligned at every zoom; one quiet weight
                for (sgn in listOf(1.0, -1.0)) {
                    val slope = sgn * tan(PI / 6)
                    val b0 = -slope * cam.x + cam.y
                    val lo = min(0.0, -slope * (width / z))
                    val hi = max(height / z, height / z - slope * (width / z))
                    for (k in ceil((lo - b0) / step).toInt()..floor((hi - b0) / step).toInt()) {
                        val b = (b0 + k * step) * z
                        drawLine(ink(if (k.mod(2) == 0) 0 else 1), Offset(0f, b.toFloat()), Offset(size.width, (b + slope * width).toFloat()), 1f)
                    }
                }
            }
            else -> {
                val radius = (1.6 * density).toFloat()
                for ((m, y) in rows) for ((n, x) in cols) drawCircle(ink(if (n.mod(2) == 0 && m.mod(2) == 0) 0 else 1), radius, Offset(x.toFloat(), y.toFloat()))
            }
        }
    }

    /** The drawing (or just [ids]) as a PNG at up to twice its size and under 24 megapixels, on the paper or on transparency. */
    fun export(editor: BoardEditor, background: Boolean, ids: Set<String>? = null, scale: Double = 2.0, margin: Double = 48.0): ByteArray? {
        var bounds: Bounds? = null
        for (s in editor.sorted()) if (ids == null || s.id in ids) bounds = editor.shapes.pageBounds(s).union(bounds)
        val b = bounds?.expand(margin) ?: return null
        val k = min(scale, sqrt(24e6 / (b.w * b.h)))
        val w = max(1, (b.w * k).roundToInt())
        val h = max(1, (b.h * k).roundToInt())
        val bitmap = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
            scene(editor, Camera(-b.x, -b.y, k), 1f, background, ids)
        }
        val pixels = IntArray(w * h)
        bitmap.readPixels(pixels)
        return encodePng(w, h, pixels)
    }
}
