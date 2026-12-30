package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcanvas.painter.Cell
import com.diegonmarcos.cloudcanvas.painter.PainterGrid
import com.diegonmarcos.cloudcanvas.painter.PainterStore
import com.diegonmarcos.cloudcanvas.painter.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.delay

private const val SAVE_DELAY_MS = 500L
private val FRAME_LABELS = listOf("Off", "Only between", "Only outside", "All")
private val MODE_LABELS = listOf("Paint", "Rubber", "View")
private val LAYOUT_LABELS = listOf("2D", "3D Sphere")
private val OUTLINE = Color(0xFF404040)   // white at 25 % over the black ground

/** "#rrggbb" as a colour. */
fun painterColor(hex: String): Color = Color(0xFF000000 or hex.drop(1).toLong(16))

/** The projection of the current view onto a [width] x [height] px canvas: the orthographic 2D one (1500 units high) or the 45 degree 3D one. */
class PainterView(private val ctl: PainterController, private val width: Float, private val height: Float) {
    private val flat = ctl.state.layout != "3d"
    private val k = height / PainterGrid.FRUSTUM * ctl.zoom
    private val eye = ctl.eye()
    private val focal = height / 2 / tan(PI / 8)
    private val f: DoubleArray
    private val r: DoubleArray
    private val u: DoubleArray

    init {
        val len = sqrt(eye[0] * eye[0] + eye[1] * eye[1] + eye[2] * eye[2])
        f = doubleArrayOf(-eye[0] / len, -eye[1] / len, -eye[2] / len)
        val rl = sqrt(f[0] * f[0] + f[2] * f[2])
        r = doubleArrayOf(-f[2] / rl, 0.0, f[0] / rl)
        u = doubleArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
    }

    private fun flatPoint(wx: Double, wy: Double) = Offset((width / 2 + (wx - ctl.targetX) * k).toFloat(), (height / 2 - (wy - ctl.targetY) * k).toFloat())

    private fun project(x: Double, y: Double, z: Double): Offset? {
        val vx = x - eye[0]
        val vy = y - eye[1]
        val vz = z - eye[2]
        val depth = vx * f[0] + vy * f[1] + vz * f[2]
        if (depth < 1) return null
        return Offset(
            (width / 2 + (vx * r[0] + vy * r[1] + vz * r[2]) / depth * focal).toFloat(),
            (height / 2 - (vx * u[0] + vy * u[1] + vz * u[2]) / depth * focal).toFloat(),
        )
    }

    /** True when the cell shows its outer side (always on the flat grid). */
    fun front(cell: Cell): Boolean {
        if (flat) return true
        val p = PainterGrid.sphere(cell, ctl.state.scale)
        return p.x * (eye[0] - p.x) + p.y * (eye[1] - p.y) + p.z * (eye[2] - p.z) > 0
    }

    /** The cell's corners on screen at [shrink] of its full size ([lift] world units above the outline); null when it is out of view. */
    fun corners(cell: Cell, shrink: Double, lift: Double): List<Offset>? {
        val t = PainterGrid.template(cell.geom)
        val sc = ctl.state.scale * shrink
        val c = cos(cell.rot)
        val s = sin(cell.rot)
        val out = ArrayList<Offset>(t.size)
        if (flat) {
            val cx = cell.cx * ctl.state.scale
            val cy = cell.cy * ctl.state.scale
            for (v in t) out += flatPoint(cx + (v.x * c - v.y * s) * sc, cy + (v.x * s + v.y * c) * sc)
        } else {
            val p = PainterGrid.sphere(cell, ctl.state.scale, lift)
            val rad = sqrt(p.x * p.x + p.y * p.y + p.z * p.z)
            val n = Vec(p.x / rad, p.z / rad)
            // the cell faces outward: its x axis is up x normal, its y axis normal x x
            val xl = sqrt(n.x * n.x + n.y * n.y)
            val ax = doubleArrayOf(n.y / xl, 0.0, -n.x / xl)
            val ny = p.y / rad
            val ay = doubleArrayOf(ny * ax[2] - n.y * ax[1], n.y * ax[0] - n.x * ax[2], n.x * ax[1] - ny * ax[0])
            for (v in t) {
                val x = (v.x * c - v.y * s) * sc
                val y = (v.x * s + v.y * c) * sc
                out += project(p.x + ax[0] * x + ay[0] * y, p.y + ax[1] * x + ay[1] * y, p.z + ax[2] * x + ay[2] * y) ?: return null
            }
        }
        if (out.all { it.x < 0 } || out.all { it.x > width } || out.all { it.y < 0 } || out.all { it.y > height }) return null
        return out
    }

    /** The key of the cell under the screen point, the outer side first (the closest hit). */
    fun hit(at: Offset): String? {
        var behind: String? = null
        for (cell in ctl.cells) {
            val poly = corners(cell, PainterGrid.FILL, 1.0) ?: continue
            if (!inside(at, poly)) continue
            if (front(cell)) return cell.key
            behind = cell.key
        }
        return behind
    }

    private fun inside(at: Offset, poly: List<Offset>): Boolean {
        var odd = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > at.y) != (b.y > at.y) && at.x < (b.x - a.x) * (at.y - a.y) / (b.y - a.y) + a.x) odd = !odd
            j = i
        }
        return odd
    }
}

private fun Path.polygon(points: List<Offset>) {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    close()
}

private fun DrawScope.drawGrid(ctl: PainterController) {
    val view = PainterView(ctl, size.width, size.height)
    val (front, back) = ctl.cells.indices.partition { view.front(ctl.cells[it]) }
    // the sphere is convex: everything seen from inside lies behind everything seen from outside, so two passes order it
    for (pass in listOf(back, front)) {
        val outline = Path()
        val hidden = Path()
        val fills = LinkedHashMap<String?, Path>()
        val rings = LinkedHashMap<String, Path>()
        for (i in pass) {
            val cell = ctl.cells[i]
            val full = view.corners(cell, 1.0, 0.0) ?: continue
            val fill = view.corners(cell, PainterGrid.FILL, 1.0) ?: continue
            val color = PainterGrid.colorOf(ctl.state, cell.key)
            val frame = if (ctl.state.frames == "off") null else PainterGrid.frameOfCell(ctl.state, ctl.cells, ctl.adjacency, i)
            (if (frame?.hidden == true) hidden else outline).polygon(full)
            fills.getOrPut(color) { Path() }.polygon(fill)
            if (frame != null && color != null) for (e in frame.edges.indices) if (frame.edges[e]) {
                val n = (e + 1) % full.size
                rings.getOrPut(color) { Path() }.polygon(listOf(full[e], full[n], fill[n], fill[e]))
            }
        }
        drawPath(outline, OUTLINE)
        drawPath(hidden, Color.Black)
        for ((color, path) in fills) drawPath(path, color?.let { painterColor(it) } ?: Color.Black)
        for ((color, path) in rings) drawPath(path, painterColor(color))
    }
}

/** One stroke per press in Paint and Rubber; a second finger turns the press into a pinch; View pans or orbits. */
private fun Modifier.painterInput(ctl: PainterController): Modifier = pointerInput(ctl) {
    awaitEachGesture {
        val down = awaitFirstDown()
        var view: PainterView? = PainterView(ctl, size.width.toFloat(), size.height.toFloat())
        var painting = ctl.strokeStart()
        if (painting) ctl.strokeTouch(view?.hit(down.position))
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size > 1) {
                if (painting) { ctl.strokeEnd(); painting = false }
                view = null
                val before = event.calculateCentroidSize(useCurrent = false)
                val now = event.calculateCentroidSize(useCurrent = true)
                val pan = event.calculatePan()
                ctl.gesture(if (before > 0f) now / before else 1f, pan.x, pan.y, size.height.toFloat())
            } else if (painting) {
                ctl.strokeTouch(view?.hit(pressed[0].position))
            } else if (view != null) {
                val pan = event.calculatePan()
                ctl.gesture(1f, pan.x, pan.y, size.height.toFloat())
            }
            event.changes.forEach { it.consume() }
        }
        if (painting) ctl.strokeEnd()
    }
}.pointerInput(ctl) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val dy = event.changes.first().scrollDelta.y
            if (dy != 0f) ctl.gesture(if (dy > 0) 0.9f else 1.1f, 0f, 0f, size.height.toFloat())
            event.changes.forEach { it.consume() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PainterScreen(ctl: PainterController, modifier: Modifier = Modifier) {
    val rev = ctl.revision   // recomposes the controls when the state changes
    val state = ctl.state
    LaunchedEffect(rev) { delay(SAVE_DELAY_MS); ctl.save() }
    DisposableEffect(ctl) { onDispose { ctl.strokeEnd(); ctl.save() } }
    Column(modifier.fillMaxSize().background(Color.Black)) {
        ctl.message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp)) }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            PainterStore.SHAPES.forEachIndexed { i, s ->
                FilterChip(selected = state.shape == s, onClick = { ctl.setShape(s) }, label = { Text(PainterGrid.SHAPE_LABELS[i]) }, modifier = Modifier.testTag("painter_shape_$s"))
            }
            Text("Active Cells ${PainterGrid.activeCount(state)}", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, modifier = Modifier.testTag("painter_active"))
            AssistChip(onClick = { ctl.clear() }, label = { Text("Clear") }, modifier = Modifier.testTag("painter_clear"))
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            Canvas(Modifier.fillMaxSize().testTag("canvas_painter_grid").painterInput(ctl)) {
                ctl.revision
                ctl.camera
                drawGrid(ctl)
            }
        }
        Column(Modifier.fillMaxWidth().widthIn(max = 512.dp).align(Alignment.CenterHorizontally).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Grid Scale", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                Slider(
                    value = state.scale.toFloat(), onValueChange = { ctl.setScale(it.toDouble()) },
                    valueRange = PainterGrid.SCALE_MIN.toFloat()..PainterGrid.SCALE_MAX.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag("painter_scale"),
                )
                Text("${state.scale}px", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                PainterStore.MODES.forEachIndexed { i, m -> FilterChip(selected = state.mode == m, onClick = { ctl.setMode(m) }, label = { Text(MODE_LABELS[i]) }) }
                PainterStore.LAYOUTS.forEachIndexed { i, l -> FilterChip(selected = state.layout == l, onClick = { ctl.setLayout(l) }, label = { Text(LAYOUT_LABELS[i]) }) }
                AssistChip(onClick = { ctl.center() }, label = { Text("Center") })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text("Hide frames", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                PainterStore.FRAMES.forEachIndexed { i, fr -> FilterChip(selected = state.frames == fr, onClick = { ctl.setFrames(fr) }, label = { Text(FRAME_LABELS[i]) }) }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                PainterGrid.COLORS.forEach { c ->
                    val on = state.color == c
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(painterColor(c))
                            .border(if (on) 3.dp else 2.dp, if (on) MaterialTheme.colorScheme.primary else Color(0x2EFFFFFF), CircleShape)
                            .clickable { ctl.setColor(c) }.testTag("painter_color_$c"),
                    )
                }
            }
        }
    }
}
