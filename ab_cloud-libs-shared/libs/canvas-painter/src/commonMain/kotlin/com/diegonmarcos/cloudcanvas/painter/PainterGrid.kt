package com.diegonmarcos.cloudcanvas.painter

import com.diegonmarcos.cloudcanvas.json.jsonObjectOf
import com.diegonmarcos.cloudcanvas.json.num
import com.diegonmarcos.cloudcanvas.json.obj
import com.diegonmarcos.cloudcanvas.json.str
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The pure half of Painter (#1808, #1823), the Kotlin port (#2490) of the page's grid code: the nine cell generators, the shared-edge
 * adjacency and Hide-frames modes, the 2D and 3D Sphere placement, the state (paint, erase, clear, Active Cells), the one-change-per-stroke
 * rule and the persisted codec. No Compose here, so the unit suite drives exactly what the screen runs; PainterGridTest compares it with
 * values captured from the page it replaces.
 */
class Cell(val key: String, val geom: String, val cx: Double, val cy: Double, val rot: Double)

data class Vec(val x: Double, val y: Double)

data class SpherePoint(val x: Double, val y: Double, val z: Double, val radius: Double)

data class FrameInfo(val hidden: Boolean, val edges: BooleanArray)

/** The painting and the choices around it; [painted] holds one map (cell key to #rrggbb) per shape. */
class PainterState(
    var shape: String = "hex",
    var mode: String = "paint",
    var layout: String = "2d",
    var scale: Int = PainterGrid.SCALE_DEFAULT,
    var color: String = PainterGrid.COLORS[0],
    var frames: String = "off",
    val painted: Map<String, LinkedHashMap<String, String>> = PainterStore.SHAPES.associateWith { LinkedHashMap<String, String>() },
)

/** A stroke starts on a press on the grid (never in View mode); each move hands it the hit cell's key. */
class Stroke(private val state: PainterState) {
    private var last: String? = null
    private val touched = HashSet<String>()
    var changed = 0
        private set

    fun touch(key: String?): Boolean {
        if (key == null || key == last || key in touched) return false
        last = key
        touched += key
        val ok = when (state.mode) {
            "paint" -> PainterGrid.paint(state, key, state.color)
            "rubber" -> PainterGrid.erase(state, key)
            else -> false
        }
        if (ok) changed++
        return ok
    }
}

/** Shared-edge adjacency: for cell i and its edge k, the edge's key and the cells across it. */
class Adjacency(val edges: List<List<String>>, val nbr: List<List<MutableList<Int>>>, val edgeCells: Map<String, List<Int>>)

object PainterGrid {
    const val R = 25
    const val WINDOW = 30.0
    const val SCALE_MIN = 15
    const val SCALE_MAX = 100
    const val SCALE_DEFAULT = 40
    const val FRUSTUM = 1500.0
    const val FILL = 0.94
    val COLORS = listOf("#ffffff", "#ef4444", "#22c55e", "#3b82f6", "#eab308", "#a855f7")
    val SHAPE_LABELS = listOf("Hex", "Square", "Triangle", "Octagon", "Rhombille", "Trihexagonal", "Snub square", "Cairo", "Elongated triangular")
    val PREFIXES = mapOf(
        "hex" to listOf("H"), "square" to listOf("S"), "triangle" to listOf("T"), "octagon" to listOf("O", "OS"),
        "rhombille" to listOf("RA", "RB", "RC"), "trihexagonal" to listOf("XH", "XT", "XU"),
        "snubsquare" to listOf("NA", "NB", "NC", "ND", "NE", "NF"), "cairo" to listOf("CA", "CB", "CC", "CD"), "elongated" to listOf("EQ", "EU", "ED"),
    )
    private val SQRT3 = sqrt(3.0)
    private val SMALL = 2 * sin(PI / 8) / sqrt(2.0)

    /** The polygon of each geometry around its own centre (unit size). The tilings add theirs when first generated. */
    private val templates = HashMap<String, List<Vec>>().apply {
        put("hex", regular(6, 1.0, 0.0))
        put("square", listOf(Vec(1.0, 1.0), Vec(-1.0, 1.0), Vec(-1.0, -1.0), Vec(1.0, -1.0)))
        put("triangle", regular(3, 1.0, PI / 2))
        put("octagon", regular(8, 1.0, PI / 8))
        put("small_square", regular(4, SMALL, 0.0))
    }

    fun template(geom: String): List<Vec> = templates.getValue(geom)

    private fun regular(n: Int, r: Double, a0: Double): List<Vec> = List(n) { k -> Vec(r * cos(a0 + 2 * PI * k / n), r * sin(a0 + 2 * PI * k / n)) }

    private fun moved(poly: List<Vec>, dx: Double, dy: Double) = poly.map { Vec(it.x + dx, it.y + dy) }

    private fun centroid(poly: List<Vec>) = Vec(poly.sumOf { it.x } / poly.size, poly.sumOf { it.y } / poly.size)

    private fun hexGrid(r: Int): List<Cell> {
        val out = ArrayList<Cell>()
        for (q in -r..r) for (s in max(-r, -q - r)..min(r, -q + r)) out += Cell("H,$q,$s", "hex", 1.5 * q, (SQRT3 / 2) * q + SQRT3 * s, 0.0)
        return out
    }

    private fun squareGrid(r: Int): List<Cell> {
        val out = ArrayList<Cell>()
        for (q in -r..r) for (s in -r..r) out += Cell("S,$q,$s", "square", 2.0 * q, 2.0 * s, 0.0)
        return out
    }

    private fun triangleGrid(r: Int): List<Cell> {
        val out = ArrayList<Cell>()
        for (q in -2 * r..2 * r) {
            val up = abs(q) % 2 == 0
            for (s in -r..r) out += Cell("T,$q,$s", "triangle", q * SQRT3 / 2, 1.5 * s + (if (up) 0.0 else 0.5), if (up) 0.0 else PI)
        }
        return out
    }

    private fun octagonGrid(r: Int): List<Cell> {
        val w = 2 * cos(PI / 8)
        val out = ArrayList<Cell>()
        for (q in -r..r) for (s in -r..r) out += Cell("O,$q,$s", "octagon", q * w, s * w, 0.0)
        for (q in -r..r) for (s in -r..r) out += Cell("OS,$q,$s", "small_square", q * w + w / 2, s * w + w / 2, 0.0)
        return out
    }

    private class Tiling(val a1: Vec, val a2: Vec, val types: List<Pair<String, List<Vec>>>)

    private fun latticeTiling(def: Tiling, w: Double): List<Cell> {
        val len = min(hypot(def.a1.x, def.a1.y), hypot(def.a2.x, def.a2.y))
        val n = ceil(2 * w / len).toInt() + 2
        val out = ArrayList<Cell>()
        for ((prefix, poly) in def.types) {
            val c0 = centroid(poly)
            templates[prefix] = poly.map { Vec(it.x - c0.x, it.y - c0.y) }
            for (q in -n..n) for (s in -n..n) {
                val cx = c0.x + q * def.a1.x + s * def.a2.x
                val cy = c0.y + q * def.a1.y + s * def.a2.y
                if (abs(cx) <= w && abs(cy) <= w) out += Cell("$prefix,$q,$s", prefix, cx, cy, 0.0)
            }
        }
        return out
    }

    private fun rhombilleDef(l: Double): Tiling {
        val h = regular(6, l, 0.0)
        val o = Vec(0.0, 0.0)
        return Tiling(
            Vec(1.5 * l, SQRT3 / 2 * l), Vec(0.0, SQRT3 * l),
            listOf("RA" to listOf(o, h[0], h[1], h[2]), "RB" to listOf(o, h[2], h[3], h[4]), "RC" to listOf(o, h[4], h[5], h[0])),
        )
    }

    private fun trihexDef(l: Double): Tiling {
        val hy = SQRT3 / 2 * l
        return Tiling(
            Vec(2 * l, 0.0), Vec(l, SQRT3 * l),
            listOf(
                "XH" to regular(6, l, 0.0),
                "XT" to listOf(Vec(l, 0.0), Vec(1.5 * l, hy), Vec(0.5 * l, hy)),
                "XU" to listOf(Vec(1.5 * l, hy), Vec(2.5 * l, hy), Vec(2 * l, 2 * hy)),
            ),
        )
    }

    private fun elongatedDef(l: Double): Tiling {
        val h = SQRT3 / 2 * l
        return Tiling(
            Vec(l, 0.0), Vec(l / 2, l + h),
            listOf(
                "EQ" to listOf(Vec(0.0, 0.0), Vec(l, 0.0), Vec(l, l), Vec(0.0, l)),
                "EU" to listOf(Vec(0.0, l), Vec(l, l), Vec(l / 2, l + h)),
                "ED" to listOf(Vec(l / 2, l + h), Vec(1.5 * l, l + h), Vec(l, l)),
            ),
        )
    }

    private class Snub(val d: Double, val squares: List<List<Vec>>, val triangles: List<List<Vec>>, val pts: List<Vec>)

    private fun snubFaces(l: Double): Snub {
        val d = l * sqrt(2 + SQRT3)
        val rr = l / sqrt(2.0)
        val eps = 1e-6
        val sqA = regular(4, rr, PI / 4 + PI / 12)
        val sqB = moved(regular(4, rr, PI / 4 - PI / 12), d / 2, d / 2)
        val pts = ArrayList<Vec>()
        for (tx in -1..2) for (ty in -1..2) for (q in listOf(sqA, sqB)) for (p in q) {
            val x = p.x + tx * d
            val y = p.y + ty * d
            if (pts.none { hypot(it.x - x, it.y - y) < eps }) pts += Vec(x, y)
        }
        fun dist(a: Vec, b: Vec) = hypot(a.x - b.x, a.y - b.y)
        val tris = ArrayList<List<Vec>>()
        for (i in pts.indices) for (j in i + 1 until pts.size) {
            if (abs(dist(pts[i], pts[j]) - l) > eps) continue
            for (k in j + 1 until pts.size) {
                if (abs(dist(pts[i], pts[k]) - l) > eps || abs(dist(pts[j], pts[k]) - l) > eps) continue
                val tri = listOf(pts[i], pts[j], pts[k])
                val c = centroid(tri)
                if (c.x >= -eps && c.x < d - eps && c.y >= -eps && c.y < d - eps) tris += tri
            }
        }
        return Snub(d, listOf(sqA, sqB), tris, pts)
    }

    private fun snubDef(l: Double): Tiling {
        val f = snubFaces(l)
        val types = ArrayList<Pair<String, List<Vec>>>()
        types += "NA" to f.squares[0]
        types += "NB" to f.squares[1]
        f.triangles.forEachIndexed { i, t -> types += ("N" + "CDEF"[i]) to t }
        return Tiling(Vec(f.d, 0.0), Vec(0.0, f.d), types)
    }

    private fun cairoDef(l: Double): Tiling {
        val f = snubFaces(l)
        val d = f.d
        val eps = 1e-6
        val faces = ArrayList<List<Vec>>()
        for (tx in -1..1) for (ty in -1..1) for (p in f.squares + f.triangles) faces += moved(p, tx * d, ty * d)
        val base = ArrayList<Vec>()
        for (p in f.pts) {
            if (p.x < -eps || p.x >= d - eps || p.y < -eps || p.y >= d - eps) continue
            if (base.none { hypot(it.x - p.x, it.y - p.y) < eps }) base += p
        }
        val types = base.mapIndexed { i, v ->
            val around = faces.filter { face -> face.any { hypot(it.x - v.x, it.y - v.y) < eps } }.map { centroid(it) }
                .sortedBy { atan2(it.y - v.y, it.x - v.x) }
            ("C" + "ABCD"[i]) to around
        }
        return Tiling(Vec(d, 0.0), Vec(0.0, d), types)
    }

    /** The cells of [shape]; a smaller [r] (tests) narrows both the prototype grids and the tilings' window. */
    fun generate(shape: String, r: Int? = null): List<Cell> {
        val n = r ?: R
        val w = r?.toDouble() ?: WINDOW
        return when (shape) {
            "hex" -> hexGrid(n)
            "square" -> squareGrid(n)
            "triangle" -> triangleGrid(n)
            "octagon" -> octagonGrid(n)
            "rhombille" -> latticeTiling(rhombilleDef(1.0), w)
            "trihexagonal" -> latticeTiling(trihexDef(1.0), w)
            "snubsquare" -> latticeTiling(snubDef(1.3), w)
            "cairo" -> latticeTiling(cairoDef(2.0), w)
            "elongated" -> latticeTiling(elongatedDef(1.4), w)
            else -> throw IllegalArgumentException("unknown shape $shape")
        }
    }

    fun shapeOfKey(key: String): String? {
        val p = key.substringBefore(',')
        return PainterStore.SHAPES.firstOrNull { p in PREFIXES.getValue(it) }
    }

    /** The 3D Sphere: Rs = scale*30, longitude wx/Rs, latitude wy/Rs clamped to PI/2.1; [lift] raises the fill over its outline. */
    fun sphere(cell: Cell, scale: Int, lift: Double = 0.0): SpherePoint {
        val rs = scale * 30.0
        val lim = PI / 2.1
        val lon = cell.cx * scale / rs
        val lat = max(-lim, min(lim, cell.cy * scale / rs))
        val rad = rs + lift
        return SpherePoint(rad * cos(lat) * sin(lon), rad * sin(lat), rad * cos(lat) * cos(lon), rs)
    }

    fun camera3dDistance(scale: Int): Double = max(1000.0, scale * 35.0)

    /** The world corners of a cell (units, y up). */
    fun polygon(cell: Cell): List<Vec> {
        val c = cos(cell.rot)
        val s = sin(cell.rot)
        return template(cell.geom).map { Vec(cell.cx + it.x * c - it.y * s, cell.cy + it.x * s + it.y * c) }
    }

    private fun jsRound(v: Double): Long = floor(v + 0.5).toLong()

    private fun vkey(p: Vec) = "${jsRound(p.x * 1e4)},${jsRound(p.y * 1e4)}"

    fun ekey(a: Vec, b: Vec): String {
        val x = vkey(a)
        val y = vkey(b)
        return if (x < y) "$x|$y" else "$y|$x"
    }

    private class Span(val i: Int, val k: Int, val lo: Double, val hi: Double)

    /** Two cells are neighbours across an edge when they share its key; the triangle grid's shifted rows also meet by overlap on one line. */
    fun adjacency(cells: List<Cell>): Adjacency {
        val polys = cells.map { polygon(it) }
        val edgeCells = HashMap<String, MutableList<Int>>()
        val edges = polys.mapIndexed { i, poly ->
            poly.indices.map { k -> ekey(poly[k], poly[(k + 1) % poly.size]).also { edgeCells.getOrPut(it) { ArrayList(2) }.add(i) } }
        }
        val nbr = edges.mapIndexed { i, ks ->
            ks.map { e ->
                val l = edgeCells.getValue(e)
                if (l.size == 2) mutableListOf(if (l[0] == i) l[1] else l[0]) else mutableListOf()
            }
        }
        val lines = LinkedHashMap<String, MutableList<Span>>()
        for (i in cells.indices) for (k in polys[i].indices) {
            if (edgeCells.getValue(edges[i][k]).size != 1) continue
            val a = polys[i][k]
            val b = polys[i][(k + 1) % polys[i].size]
            var dx = b.x - a.x
            var dy = b.y - a.y
            val len = hypot(dx, dy)
            dx /= len
            dy /= len
            if (dx < -1e-9 || (abs(dx) < 1e-9 && dy < 0)) { dx = -dx; dy = -dy }
            val lk = "${jsRound(dx * 1e4)},${jsRound(dy * 1e4)},${jsRound((a.x * dy - a.y * dx) * 1e4)}"
            val t0 = a.x * dx + a.y * dy
            val t1 = b.x * dx + b.y * dy
            lines.getOrPut(lk) { ArrayList() }.add(Span(i, k, min(t0, t1), max(t0, t1)))
        }
        for (l in lines.values) for (x in l.indices) for (y in x + 1 until l.size) {
            if (l[x].i == l[y].i || min(l[x].hi, l[y].hi) - max(l[x].lo, l[y].lo) < 1e-6) continue
            nbr[l[x].i][l[x].k].add(l[y].i)
            nbr[l[y].i][l[y].k].add(l[x].i)
        }
        return Adjacency(edges, nbr, edgeCells)
    }

    /** Hide frames for one cell: unpainted outlines vanish under outside / all; shared edges of painted cells are drawn under between / all. */
    fun frameInfo(frames: String, painted: Boolean, nbrPainted: BooleanArray): FrameInfo {
        val between = frames == "between" || frames == "all"
        val outside = frames == "outside" || frames == "all"
        return FrameInfo(outside && !painted, BooleanArray(nbrPainted.size) { between && painted && nbrPainted[it] })
    }

    fun frameOfCell(state: PainterState, cells: List<Cell>, adj: Adjacency, i: Int): FrameInfo {
        val np = BooleanArray(adj.nbr[i].size) { k -> adj.nbr[i][k].let { l -> l.isNotEmpty() && l.all { colorOf(state, cells[it].key) != null } } }
        return frameInfo(state.frames, colorOf(state, cells[i].key) != null, np)
    }

    fun clampScale(s: Double): Int = if (s.isNaN() || s.isInfinite()) SCALE_DEFAULT else jsRound(s).toInt().coerceIn(SCALE_MIN, SCALE_MAX)

    fun isColor(c: String): Boolean = c.length == 7 && c[0] == '#' && c.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    fun paint(state: PainterState, key: String, color: String = state.color): Boolean {
        val shape = shapeOfKey(key) ?: return false
        val c = color.lowercase()
        if (!isColor(c)) return false
        val m = state.painted.getValue(shape)
        if (m[key] == c) return false
        m[key] = c
        return true
    }

    fun erase(state: PainterState, key: String): Boolean {
        val shape = shapeOfKey(key) ?: return false
        return state.painted.getValue(shape).remove(key) != null
    }

    /** Clear empties the shape on screen; the other shapes keep their painting. */
    fun clear(state: PainterState, shape: String = state.shape): Int {
        val m = state.painted.getValue(shape)
        val had = m.size
        m.clear()
        return had
    }

    fun activeCount(state: PainterState, shape: String = state.shape): Int = state.painted.getValue(shape).size

    fun colorOf(state: PainterState, key: String): String? = shapeOfKey(key)?.let { state.painted.getValue(it)[key] }

    fun startStroke(state: PainterState): Stroke? = if (state.mode == "view") null else Stroke(state)

    fun encode(state: PainterState): String = buildJsonObject {
        put("v", 1)
        put("shape", state.shape)
        put("mode", state.mode)
        put("layout", state.layout)
        put("scale", state.scale)
        put("color", state.color)
        put("frames", state.frames)
        putJsonObject("painted") {
            for (s in PainterStore.SHAPES) putJsonObject(s) { for ((k, v) in state.painted.getValue(s)) put(k, v) }
        }
    }.toString()

    /** Anything unreadable falls back to that field's default; a painted entry survives only with a key of its own shape and a #rrggbb colour. */
    fun decode(text: String?): PainterState {
        val d = PainterState()
        val o = text?.let { runCatching { jsonObjectOf(it) }.getOrNull() } ?: return d
        if (o.num("v") != 1.0) return d
        if (o.str("shape") in PainterStore.SHAPES) d.shape = o.str("shape")
        if (o.str("mode") in PainterStore.MODES) d.mode = o.str("mode")
        if (o.str("layout") in PainterStore.LAYOUTS) d.layout = o.str("layout")
        o.num("scale")?.let { d.scale = clampScale(it) }
        if (isColor(o.str("color"))) d.color = o.str("color").lowercase()
        if (o.str("frames") in PainterStore.FRAMES) d.frames = o.str("frames")
        val p = o.obj("painted") ?: return d
        for (s in PainterStore.SHAPES) {
            val m = p.obj(s) ?: continue
            for (k in m.keys) if (shapeOfKey(k) == s && isColor(m.str(k))) d.painted.getValue(s)[k] = m.str(k).lowercase()
        }
        return d
    }

    /** Launch overrides (the intent extras shape, layout, mode, color, scale, frames), applied over the loaded state. */
    fun applyOverrides(state: PainterState, q: Map<String, String>): PainterState {
        q["shape"]?.takeIf { it in PainterStore.SHAPES }?.let { state.shape = it }
        q["layout"]?.takeIf { it in PainterStore.LAYOUTS }?.let { state.layout = it }
        q["mode"]?.takeIf { it in PainterStore.MODES }?.let { state.mode = it }
        q["color"]?.takeIf { isColor(it) }?.let { state.color = it.lowercase() }
        q["frames"]?.takeIf { it in PainterStore.FRAMES }?.let { state.frames = it }
        q["scale"]?.takeIf { it.isNotEmpty() }?.let { state.scale = clampScale(it.toDoubleOrNull() ?: Double.NaN) }
        return state
    }
}
