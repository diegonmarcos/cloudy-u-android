package com.diegonmarcos.cloudcanvas.board

import com.diegonmarcos.cloudcanvas.json.jsonObjectOf
import com.diegonmarcos.cloudcanvas.json.obj
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The board editor (#1787, #2490): the Kotlin port of Quickdraw's editor (MIT): camera, tools, selection, pointer and key input over a
 * [BoardDocument]. No Compose here; ui/BoardScreen.kt feeds it pointers in dp and draws what it holds.
 */

enum class PointerKind { Mouse, Touch, Pen }

class Pointer(
    val id: Long,
    val kind: PointerKind,
    val x: Double,
    val y: Double,
    val time: Long,
    val pressure: Double = 0.5,
    val shift: Boolean = false,
    val alt: Boolean = false,
    /** The middle mouse button pans with any tool. */
    val middle: Boolean = false,
)

data class Camera(val x: Double = 0.0, val y: Double = 0.0, val z: Double = 1.0)

data class Styles(val color: String? = "blue", val size: String? = "m", val dash: String? = "draw", val fill: String? = "none", val font: String? = "draw")

/** The text being edited: a shape's text, or a geo shape's label. */
data class Editing(val id: String, val label: Boolean, val fresh: Boolean)

/** A laser stroke: page points that glow and fade, never saved. */
class Scribble(val points: MutableList<Pt>, var at: Long, var done: Boolean = false, var opacity: Float = 1f)

/** A selection handle: rotate, resize (tl, t, ...) or a line's start, end, bend. */
class Handle(val kind: String, val which: String = "", val id: String = "")

sealed interface Session {
    class Pinch(val dist: Double, val cx: Double, val cy: Double, val cam: Camera) : Session
    class Panning(var lastX: Double, var lastY: Double) : Session
    class Drawing(val id: String, var last: Pt) : Session
    class Erasing(val hits: MutableSet<String>, val trail: MutableList<Double>, var last: Pt) : Session
    class Lasering(val stroke: Scribble) : Session
    class Lineish(val id: String) : Session
    class GeoCreate(val id: String, val origin: Pt, var dragged: Boolean = false) : Session
    class Marquee(val origin: Pt, var rect: Bounds?, val additive: Boolean, val base: List<String>) : Session
    class Translating(val start: Pt, val orig: Map<String, Shape>) : Session
    class Resizing(val handle: String, val init: Bounds, val orig: Map<String, Shape>) : Session
    class Rotating(val center: Pt, val start: Double, val orig: Map<String, Shape>) : Session
    class Grip(val which: String, val id: String) : Session
    class Placing(val tool: String, val page: Pt, val edit: String?) : Session
    class Pressing(val hit: String, val additive: Boolean, val added: Boolean, val wasOnly: Boolean, val startX: Double, val startY: Double, val page: Pt) : Session
}

class BoardEditor(val shapes: BoardShapes, val doc: BoardDocument = BoardDocument()) {
    var theme: BoardTheme = BoardPalette.DARK
        private set
    var grid = "lines"
        private set
    var camera = Camera()
        private set
    var tool = "draw"
        private set
    var geoKind = "rectangle"
        private set
    var styles = Styles()
        private set
    var selection: Set<String> = emptySet()
        private set
    var session: Session? = null
        private set
    var editing: Editing? = null
        private set
    val scribbles = ArrayList<Scribble>()
    var spaceHeld = false
    var penMode = false
        private set
    var viewW = 1.0
        private set
    var viewH = 1.0
        private set

    /** Something on screen changed. */
    var onRender: () -> Unit = {}

    /** The user changed the document: it must be saved. */
    var onUserEdit: () -> Unit = {}

    private val pointers = LinkedHashMap<Long, Pointer>()
    private var penSeen = false
    private var penDown = false
    private var tapStart: Pointer? = null
    private var lastTap: Pointer? = null
    private var pendingFit = false
    private val clock = TimeSource.Monotonic.markNow()

    init {
        doc.onChange = { user ->
            pruneSelection()
            if (user) onUserEdit()
            onRender()
        }
    }

    fun now(): Long = clock.elapsedNow().inWholeMilliseconds

    // ── camera ───────────────────────────────────────────────────────
    fun setViewSize(w: Double, h: Double) {
        viewW = max(1.0, w); viewH = max(1.0, h)
        if (pendingFit && viewW > 1 && viewH > 1) { pendingFit = false; fitContent() }
    }

    fun screenToPage(sx: Double, sy: Double) = Pt(sx / camera.z - camera.x, sy / camera.z - camera.y)
    fun pageToScreen(px: Double, py: Double) = Pt((px + camera.x) * camera.z, (py + camera.y) * camera.z)

    private fun moveCamera(c: Camera) { camera = c; onRender() }
    fun pan(dx: Double, dy: Double) = moveCamera(camera.copy(x = camera.x + dx / camera.z, y = camera.y + dy / camera.z))

    fun zoomAt(sx: Double, sy: Double, mult: Double) {
        val z = (camera.z * mult).coerceIn(ZOOM_MIN, ZOOM_MAX)
        val p = screenToPage(sx, sy)
        moveCamera(Camera(sx / z - p.x, sy / z - p.y, z))
    }

    fun contentBounds(): Bounds? = doc.shapes().fold(null as Bounds?) { b, s -> shapes.pageBounds(s).union(b) }

    /** Fits the drawing into the view with a margin, zoom capped at 1:1. */
    fun fitContent(margin: Double = 0.08, maxZoom: Double = 1.0) {
        if (viewW <= 1 || viewH <= 1) { pendingFit = true; return }
        val b = contentBounds() ?: return
        if (b.w <= 0 || b.h <= 0) return
        val inset = min(viewW, viewH) * margin
        val z = min(maxZoom, min((viewW - inset * 2) / b.w, (viewH - inset * 2) / b.h)).coerceIn(ZOOM_MIN, ZOOM_MAX)
        if (!z.isFinite() || z <= 0) return
        moveCamera(Camera(viewW / 2 / z - (b.x + b.w / 2), viewH / 2 / z - (b.y + b.h / 2), z))
    }

    // ── tools and styles ─────────────────────────────────────────────
    fun setTool(t: String) {
        if (t !in TOOLS) return
        commitText()
        tool = t
        if (t != "select") select(emptyList())
        onRender()
    }

    fun setGeoKind(kind: String) { if (kind in BoardPalette.GEO_IDS) { geoKind = kind; onRender() } }

    /** The selected geo shapes' shared kind: null when none is selected or they differ (then [mixed] tells which). */
    fun selectedGeoKinds(): Set<String> = selection.mapNotNull { id -> doc.shape(id)?.takeIf { it.type == "geo" }?.props?.geo }.toSet()

    /** Re-kinds the selected geo shapes in place. */
    fun setSelectedGeoKind(kind: String) {
        if (kind !in BoardPalette.GEO_IDS) return
        geoKind = kind
        doc.transact { for (id in selection) doc.update(id) { if (it.type == "geo") it.copy(props = it.props.copy(geo = kind)) else it } }
        onRender()
    }

    fun setTheme(id: String) { theme = BoardPalette.theme(id); onRender() }
    fun setGrid(id: String) { if (id in BoardPalette.GRID_IDS) { grid = id; onRender() } }

    fun setStyle(key: String, value: String) {
        styles = when (key) {
            "color" -> styles.copy(color = value)
            "size" -> styles.copy(size = value)
            "dash" -> styles.copy(dash = value)
            "fill" -> styles.copy(fill = value)
            "font" -> styles.copy(font = value)
            else -> return
        }
        val applies = APPLIES.getValue(key)
        doc.transact {
            for (id in selection) doc.update(id) { s ->
                if (s.type !in applies) s else s.copy(
                    props = when (key) {
                        "color" -> s.props.copy(color = value)
                        "size" -> s.props.copy(size = value)
                        "dash" -> s.props.copy(dash = value)
                        "fill" -> s.props.copy(fill = value)
                        else -> s.props.copy(font = value)
                    },
                )
            }
        }
        onRender()
    }

    /** The selection's shared styles (null = mixed), or the pen's. */
    fun currentStyles(): Styles {
        val sel = selection.mapNotNull { doc.shape(it) }
        if (sel.isEmpty()) return styles
        fun shared(pen: String?, of: (Props) -> String?): String? {
            val v = sel.mapNotNull { of(it.props) }.toSet()
            return when (v.size) { 0 -> pen; 1 -> v.first(); else -> null }
        }
        return Styles(shared(styles.color) { it.color }, shared(styles.size) { it.size }, shared(styles.dash) { it.dash }, shared(styles.fill) { it.fill }, shared(styles.font) { it.font })
    }

    // ── selection ────────────────────────────────────────────────────
    fun select(ids: Collection<String>) { selection = LinkedHashSet(ids); onRender() }

    private fun pruneSelection() {
        if (selection.any { !doc.has(it) }) selection = selection.filterTo(LinkedHashSet()) { doc.has(it) }
    }

    fun selectionBounds(): Bounds? = selection.fold(null as Bounds?) { b, id -> doc.shape(id)?.let { shapes.pageBounds(it).union(b) } ?: b }

    fun deleteSelection() {
        if (selection.isEmpty()) return
        doc.remove(selection)
        select(emptyList())
    }

    /** Empties the board in one undoable step. */
    fun clearBoard() {
        if (doc.size == 0) return
        cancelSession()
        commitText()
        doc.clear()
        select(emptyList())
    }

    fun selectAll() {
        if (tool != "select") setTool("select")
        select(doc.shapes().map { it.id })
    }

    fun duplicateSelection(offset: Double = 16.0) {
        if (selection.isEmpty()) return
        val ids = ArrayList<String>()
        var z = doc.maxZ()
        doc.transact {
            for (id in selection) {
                val s = doc.shape(id) ?: continue
                val copy = s.copy(id = BoardDocument.newId(), x = s.x + offset, y = s.y + offset, z = ++z)
                doc.put(copy)
                ids.add(copy.id)
            }
        }
        select(ids)
    }

    fun bringToFront() {
        var z = doc.maxZ()
        val sel = doc.shapes().filter { it.id in selection }.sortedBy { it.z }
        doc.transact { for (s in sel) doc.put(s.copy(z = ++z)) }
    }

    fun sendToBack() {
        var z = doc.minZ()
        val sel = doc.shapes().filter { it.id in selection }.sortedByDescending { it.z }
        doc.transact { for (s in sel) doc.put(s.copy(z = --z)) }
    }

    /** Paint order: highlights under the ink, then z, then id. */
    fun sorted(): List<Shape> = doc.shapes().sortedWith(compareBy<Shape> { if (it.type == "highlight") 0 else 1 }.thenBy { it.z }.thenBy { it.id })

    fun hitTest(px: Double, py: Double): Shape? {
        val tol = 8 / camera.z
        return sorted().lastOrNull { shapes.hit(it, px, py, tol) }
    }

    // ── pointers ─────────────────────────────────────────────────────
    private fun pinchPoints() = pointers.values.filter { !(penMode && it.kind == PointerKind.Pen) }

    fun down(e: Pointer) {
        if (editing != null) commitText()
        tapStart = if (pointers.isEmpty()) e else null
        pointers[e.id] = e
        if (e.kind == PointerKind.Pen) {
            penDown = true
            // the first stylus contact arms pen mode, once: from then on fingers only steer the camera
            if (!penSeen) { penSeen = true; penMode = true }
        }
        if (!penMode || e.kind != PointerKind.Pen) {
            val pp = pinchPoints()
            if (pp.size == 2 && !(penMode && penDown)) {
                abortGesture()
                val (a, b) = pp
                session = Session.Pinch(max(1.0, hypot(a.x - b.x, a.y - b.y)), (a.x + b.x) / 2, (a.y + b.y) / 2, camera)
                return
            }
            if (pp.size > 2) return
        }
        if (penMode && e.kind == PointerKind.Touch) return
        if (pointers.size > 2 || session is Session.Pinch) return
        val p = screenToPage(e.x, e.y)
        if (e.middle || spaceHeld || tool == "hand") { session = Session.Panning(e.x, e.y); return }
        when (tool) {
            "draw", "highlight" -> beginDraw(e, p)
            "eraser" -> beginErase(p)
            "laser" -> beginLaser(p)
            "arrow", "line" -> beginLineish(p)
            "geo" -> beginGeo(p)
            // a tap on existing text edits it instead of stacking a new box on top
            "text", "note" -> session = Session.Placing(tool, p, hitTest(p.x, p.y)?.takeIf { it.type == "text" || it.type == "note" }?.id)
            "select" -> beginSelect(e, p)
        }
    }

    fun move(e: Pointer) {
        if (e.id in pointers) pointers[e.id] = e
        val ss = session ?: return
        if (penMode && e.kind == PointerKind.Touch && ss !is Session.Pinch && ss !is Session.Panning) return
        val p = screenToPage(e.x, e.y)
        when (ss) {
            is Session.Pinch -> {
                val pp = pinchPoints()
                if (pp.size < 2) return
                val (a, b) = pp
                val dist = max(1.0, hypot(a.x - b.x, a.y - b.y))
                val z = (ss.cam.z * (dist / ss.dist)).coerceIn(ZOOM_MIN, ZOOM_MAX)
                // the page point under the first pinch centre stays under the centre as it travels
                val px = ss.cx / ss.cam.z - ss.cam.x
                val py = ss.cy / ss.cam.z - ss.cam.y
                moveCamera(Camera((a.x + b.x) / 2 / z - px, (a.y + b.y) / 2 / z - py, z))
            }
            is Session.Panning -> { pan(e.x - ss.lastX, e.y - ss.lastY); ss.lastX = e.x; ss.lastY = e.y }
            is Session.Drawing -> extendDraw(ss, e, p)
            is Session.Erasing -> extendErase(ss, p)
            is Session.Lasering -> {
                ss.stroke.points.add(p)
                while (ss.stroke.points.size > 220) ss.stroke.points.removeAt(0)
                ss.stroke.at = now()
                onRender()
            }
            is Session.Lineish -> dragLineish(ss, p, e.shift)
            is Session.GeoCreate -> dragGeo(ss, p, e.shift)
            is Session.Marquee -> {
                val rect = Bounds(min(ss.origin.x, p.x), min(ss.origin.y, p.y), abs(p.x - ss.origin.x), abs(p.y - ss.origin.y))
                ss.rect = rect
                val hits = sorted().filter { shapes.marqueeHits(it, rect) }.map { it.id }
                select(if (ss.additive) (ss.base + hits).distinct() else hits)
            }
            is Session.Translating -> dragTranslate(ss, p, e.shift)
            is Session.Resizing -> dragResize(ss, p, e.shift)
            is Session.Rotating -> dragRotate(ss, p, e.shift)
            is Session.Grip -> dragGrip(ss, p, e.shift)
            is Session.Pressing -> if (hypot(e.x - ss.startX, e.y - ss.startY) > 4) {
                // the press became a drag: translate (alt drags a copy)
                session = null
                beginTranslate(ss.page, e.alt)
                (session as? Session.Translating)?.let { dragTranslate(it, p, e.shift) }
            }
            is Session.Placing -> {}
        }
    }

    fun up(e: Pointer, cancelled: Boolean = false) {
        val start = tapStart
        var tap: Pointer? = null
        if (start != null && start.id == e.id && !cancelled) {
            tapStart = null
            if (e.time - start.time <= 350 && hypot(e.x - start.x, e.y - start.y) <= 10) tap = e
        }
        endPointer(e)
        if (tap != null) {
            val prev = lastTap
            val double = prev != null && prev.kind == tap.kind && tap.time - prev.time < 400 && hypot(tap.x - prev.x, tap.y - prev.y) < 24
            lastTap = if (double) null else tap
            if (double && editing == null) doubleTap(tap.x, tap.y)
        }
    }

    private fun endPointer(e: Pointer) {
        pointers.remove(e.id)
        if (e.kind == PointerKind.Pen) penDown = false
        val ss = session ?: return
        if (ss is Session.Pinch) { if (pinchPoints().size < 2) session = null; return }
        // a palm lift in pen mode must not end the pen's live stroke
        if (penMode && e.kind == PointerKind.Touch && ss !is Session.Panning) return
        when (ss) {
            is Session.Panning -> session = null
            is Session.Drawing -> {
                doc.update(ss.id) { it.copy(props = it.props.copy(done = true)) }
                doc.endBatch()
                session = null
            }
            is Session.Erasing -> {
                session = null
                if (ss.hits.isNotEmpty()) doc.remove(ss.hits)
            }
            is Session.Lasering -> { ss.stroke.done = true; ss.stroke.at = now(); session = null }
            is Session.Lineish -> {
                val s = doc.shape(ss.id)
                session = null
                if (s != null && hypot(s.props.dx ?: 0.0, s.props.dy ?: 0.0) < 2 / camera.z) doc.remove(listOf(s.id))
                doc.endBatch()
                if (s != null) { setTool("select"); select(listOf(s.id).filter { doc.has(it) }) }
            }
            is Session.GeoCreate -> {
                session = null
                val s = doc.shape(ss.id)
                if (s != null && (!ss.dragged || (s.props.w ?: 0.0) < 4 || (s.props.h ?: 0.0) < 4)) {
                    // a click drops a ready-made shape
                    doc.put(s.copy(x = s.x - 80, y = s.y - 80, props = s.props.copy(w = 160.0, h = 160.0)))
                }
                doc.endBatch()
                if (s != null) { setTool("select"); select(listOf(s.id)) }
            }
            is Session.Marquee -> session = null
            is Session.Translating -> { doc.endBatch(); session = null }
            is Session.Placing -> {
                session = null
                val edit = ss.edit
                if (edit != null && doc.has(edit)) {
                    setTool("select"); select(listOf(edit)); startTextEdit(edit, label = false)
                } else if (ss.tool == "note") placeNote(ss.page) else placeText(ss.page)
            }
            is Session.Resizing, is Session.Rotating, is Session.Grip -> { doc.endBatch(); session = null }
            is Session.Pressing -> {
                val hit = doc.shape(ss.hit)
                session = null
                // tapping text that was already the lone selection opens it: the one-tap path for a finger or a pencil
                if (hit != null && ss.wasOnly && !ss.additive && (hit.type == "text" || hit.type == "note")) { startTextEdit(hit.id, label = false); return }
                if (hit != null) select(if (ss.additive) (if (ss.added) selection else toggled(hit.id)) else listOf(hit.id))
                else if (!ss.additive) select(emptyList())
            }
            is Session.Pinch -> {}
        }
        onRender()
    }

    private fun toggled(id: String): Set<String> = if (id in selection) selection - id else selection + id

    private fun abortGesture() {
        when (val ss = session) {
            is Session.Drawing -> { doc.remove(listOf(ss.id)); doc.endBatch() }
            is Session.Lineish -> { doc.remove(listOf(ss.id)); doc.endBatch() }
            is Session.GeoCreate -> { doc.remove(listOf(ss.id)); doc.endBatch() }
            is Session.Translating, is Session.Resizing, is Session.Rotating, is Session.Grip, is Session.Erasing -> doc.endBatch()
            else -> {}
        }
        session = null
    }

    fun cancelSession() { abortGesture(); onRender() }

    // ── draw, eraser, laser ──────────────────────────────────────────
    private fun beginDraw(e: Pointer, p: Pt) {
        val id = BoardDocument.newId()
        doc.beginBatch()
        doc.put(
            Shape(
                id, tool, p.x, p.y, 0.0, doc.maxZ() + 1,
                Props(
                    pts = listOf(0.0, 0.0, pressureOf(e)), color = styles.color, size = styles.size,
                    dash = if (tool == "draw") styles.dash else null, done = false, isPen = if (e.kind == PointerKind.Pen) true else null,
                ),
            ),
        )
        session = Session.Drawing(id, p)
    }

    /** Only a stylus reports pressure worth drawing with; 0.5 means "none", and the ink then follows speed. */
    private fun pressureOf(e: Pointer) = if (e.kind == PointerKind.Pen && e.pressure > 0) e.pressure else 0.5

    private fun extendDraw(ss: Session.Drawing, e: Pointer, p: Pt) {
        val s = doc.shape(ss.id) ?: run { session = null; return }
        if (hypot(p.x - ss.last.x, p.y - ss.last.y) < 1.25 / camera.z) return
        ss.last = p
        doc.put(s.copy(props = s.props.copy(pts = (s.props.pts ?: emptyList()) + listOf(p.x - s.x, p.y - s.y, pressureOf(e)))))
    }

    private fun beginErase(p: Pt) {
        val ss = Session.Erasing(HashSet(), arrayListOf(p.x, p.y), p)
        session = ss
        hitTest(p.x, p.y)?.let { ss.hits.add(it.id) }
        onRender()
    }

    private fun extendErase(ss: Session.Erasing, p: Pt) {
        // test along the swept segment so a fast swipe does not tunnel through a shape
        val steps = max(1, ceil(hypot(p.x - ss.last.x, p.y - ss.last.y) / (6 / camera.z)).toInt())
        for (i in 1..steps) hitTest(ss.last.x + (p.x - ss.last.x) * i / steps, ss.last.y + (p.y - ss.last.y) * i / steps)?.let { ss.hits.add(it.id) }
        ss.trail.add(p.x); ss.trail.add(p.y)
        while (ss.trail.size > 40) ss.trail.removeAt(0)
        ss.last = p
        onRender()
    }

    private fun beginLaser(p: Pt) {
        val stroke = Scribble(arrayListOf(p), now())
        scribbles.add(stroke)
        session = Session.Lasering(stroke)
        onRender()
    }

    /** Fades finished laser strokes (250 ms held, 850 ms fading); true while any is left. */
    fun tickLaser(time: Long = now()): Boolean {
        val gone = scribbles.filter { st ->
            if (st.done) st.opacity = max(0.0, 1 - max(0.0, (time - st.at) - 250.0) / 850).toFloat()
            st.done && st.opacity <= 0f
        }
        scribbles.removeAll(gone)
        onRender()
        return scribbles.isNotEmpty()
    }

    // ── line, arrow, geo ─────────────────────────────────────────────
    private fun beginLineish(p: Pt) {
        val id = BoardDocument.newId()
        doc.beginBatch()
        doc.put(
            Shape(
                id, tool, p.x, p.y, 0.0, doc.maxZ() + 1,
                Props(dx = 0.01, dy = 0.01, bend = 0.0, color = styles.color, size = styles.size, dash = if (styles.dash == "draw") "solid" else styles.dash),
            ),
        )
        session = Session.Lineish(id)
    }

    private fun snapped(dx: Double, dy: Double): Pt {
        val a = Geometry.angleSnap(atan2(dy, dx))
        val len = hypot(dx, dy)
        return Pt(cos(a) * len, sin(a) * len)
    }

    private fun dragLineish(ss: Session.Lineish, p: Pt, shift: Boolean) {
        val s = doc.shape(ss.id) ?: return
        var d = Pt(p.x - s.x, p.y - s.y)
        if (shift) d = snapped(d.x, d.y)
        doc.put(s.copy(props = s.props.copy(dx = d.x, dy = d.y)))
    }

    private fun beginGeo(p: Pt) {
        val id = BoardDocument.newId()
        doc.beginBatch()
        doc.put(
            Shape(
                id, "geo", p.x, p.y, 0.0, doc.maxZ() + 1,
                Props(geo = geoKind, w = 1.0, h = 1.0, color = styles.color, size = styles.size, dash = styles.dash, fill = styles.fill, font = styles.font),
            ),
        )
        session = Session.GeoCreate(id, p)
    }

    private fun dragGeo(ss: Session.GeoCreate, p: Pt, shift: Boolean) {
        val s = doc.shape(ss.id) ?: return
        ss.dragged = true
        var w = p.x - ss.origin.x
        var h = p.y - ss.origin.y
        if (shift) {
            val m = max(abs(w), abs(h))
            w = (if (w == 0.0) 1.0 else sign(w)) * m
            h = (if (h == 0.0) 1.0 else sign(h)) * m
        }
        doc.put(s.copy(x = min(ss.origin.x, ss.origin.x + w), y = min(ss.origin.y, ss.origin.y + h), props = s.props.copy(w = max(1.0, abs(w)), h = max(1.0, abs(h)))))
    }

    // ── text and notes ───────────────────────────────────────────────
    private fun placeText(p: Pt) {
        val id = BoardDocument.newId()
        doc.beginBatch()
        doc.put(
            Shape(
                id, "text", p.x, p.y - BoardPalette.fontSize(styles.size) * 0.66, 0.0, doc.maxZ() + 1,
                Props(text = "", color = styles.color, size = styles.size, font = styles.font, autosize = true, scale = 1.0),
            ),
        )
        setTool("select")
        select(listOf(id))
        startTextEdit(id, label = false, fresh = true)
    }

    private fun placeNote(p: Pt) {
        val id = BoardDocument.newId()
        doc.beginBatch()
        doc.put(
            Shape(
                id, "note", p.x - BoardShapes.NOTE_W / 2, p.y - BoardShapes.NOTE_W / 2, 0.0, doc.maxZ() + 1,
                Props(text = "", color = if (styles.color == "blue") "yellow" else styles.color, size = "m", font = styles.font, scale = 1.0),
            ),
        )
        setTool("select")
        select(listOf(id))
        startTextEdit(id, label = false, fresh = true)
    }

    fun startTextEdit(id: String, label: Boolean, fresh: Boolean = false) {
        commitText()
        if (doc.shape(id) == null) return
        if (!fresh) doc.beginBatch()
        editing = Editing(id, label, fresh)
        onRender()
    }

    fun setEditingText(value: String) {
        val ed = editing ?: return
        doc.update(ed.id) { it.copy(props = if (ed.label) it.props.copy(label = value) else it.props.copy(text = value)) }
    }

    fun commitText() {
        val ed = editing ?: return
        editing = null
        val s = doc.shape(ed.id)
        if (s != null) {
            val value = if (ed.label) s.props.label else s.props.text
            // empty text evaporates
            if (value.isNullOrBlank() && (s.type == "text" || (s.type == "note" && ed.fresh))) doc.remove(listOf(ed.id))
        }
        doc.endBatch()
        onRender()
    }

    // ── select tool ──────────────────────────────────────────────────
    /** The handle under the screen point, if any. */
    fun hitHandle(sx: Double, sy: Double): Handle? {
        if (tool != "select" || selection.isEmpty()) return null
        val one = if (selection.size == 1) doc.shape(selection.first()) else null
        if (one != null && (one.type == "arrow" || one.type == "line")) {
            for ((which, at) in gripPoints(one)) {
                val s = pageToScreen(at.x, at.y)
                if (hypot(s.x - sx, s.y - sy) <= HANDLE + 3) return Handle("grip", which, one.id)
            }
            return null
        }
        val b = selectionBounds() ?: return null
        val tl = pageToScreen(b.x, b.y)
        val br = pageToScreen(b.x + b.w, b.y + b.h)
        if (hypot((tl.x + br.x) / 2 - sx, tl.y - 22 - sy) <= HANDLE + 2) return Handle("rotate")
        // resize handles are hidden for a single rotated shape
        if (one != null && one.rot != 0.0) return null
        for ((which, at) in resizePoints(tl, br)) if (abs(at.x - sx) <= HANDLE && abs(at.y - sy) <= HANDLE) return Handle("resize", which)
        return null
    }

    /** A line's start, end and bend handles in page space. */
    fun gripPoints(s: Shape): List<Pair<String, Pt>> {
        val p = s.props
        val dx = p.dx ?: 0.0
        val dy = p.dy ?: 0.0
        val mid = if ((p.bend ?: 0.0) == 0.0) Pt(dx / 2, dy / 2) else BoardShapes.linePts(p).let { val i = it.size / 4 * 2; Pt(it[i], it[i + 1]) }
        return listOf("start" to Pt(s.x, s.y), "end" to Pt(s.x + dx, s.y + dy), "bend" to Pt(s.x + mid.x, s.y + mid.y))
    }

    fun resizePoints(tl: Pt, br: Pt): List<Pair<String, Pt>> {
        val mx = (tl.x + br.x) / 2
        val my = (tl.y + br.y) / 2
        return listOf(
            "tl" to Pt(tl.x, tl.y), "tr" to Pt(br.x, tl.y), "bl" to Pt(tl.x, br.y), "br" to Pt(br.x, br.y),
            "t" to Pt(mx, tl.y), "b" to Pt(mx, br.y), "l" to Pt(tl.x, my), "r" to Pt(br.x, my),
        )
    }

    private fun snapshotSelection(): Map<String, Shape> = selection.mapNotNull { doc.shape(it) }.associateBy { it.id }

    private fun beginSelect(e: Pointer, p: Pt) {
        val additive = e.shift
        val h = hitHandle(e.x, e.y)
        if (h != null) {
            doc.beginBatch()
            session = when (h.kind) {
                "rotate" -> {
                    val b = selectionBounds()!!
                    val c = Pt(b.x + b.w / 2, b.y + b.h / 2)
                    Session.Rotating(c, atan2(p.y - c.y, p.x - c.x), snapshotSelection())
                }
                "grip" -> Session.Grip(h.which, h.id)
                else -> Session.Resizing(h.which, selectionBounds()!!, snapshotSelection())
            }
            return
        }
        val hit = hitTest(p.x, p.y)
        if (hit != null) {
            val was = hit.id in selection
            val only = was && selection.size == 1
            if (!was && !additive) select(listOf(hit.id)) else if (additive && !was) select(selection + hit.id)
            session = Session.Pressing(hit.id, additive, additive && !was, only, e.x, e.y, p)
        } else {
            session = Session.Marquee(p, null, additive, selection.toList())
            if (!additive) select(emptyList())
        }
    }

    private fun beginTranslate(p: Pt, copy: Boolean) {
        if (selection.isEmpty()) return
        doc.beginBatch()
        if (copy) duplicateSelection(0.0)
        session = Session.Translating(p, snapshotSelection())
    }

    private fun dragTranslate(ss: Session.Translating, p: Pt, shift: Boolean) {
        var dx = p.x - ss.start.x
        var dy = p.y - ss.start.y
        if (shift) { if (abs(dx) > abs(dy)) dy = 0.0 else dx = 0.0 }
        doc.transact { for ((id, o) in ss.orig) doc.update(id) { it.copy(x = o.x + dx, y = o.y + dy) } }
    }

    private fun dragResize(ss: Session.Resizing, p: Pt, shift: Boolean) {
        val h = ss.handle
        val i = ss.init
        val ax = if ('l' in h) i.x + i.w else i.x
        val ay = if ('t' in h) i.y + i.h else i.y
        var sx = if ('l' in h || 'r' in h) (p.x - ax) / ((if ('l' in h) i.x else i.x + i.w) - ax) else 1.0
        var sy = if ('t' in h || 'b' in h) (p.y - ay) / ((if ('t' in h) i.y else i.y + i.h) - ay) else 1.0
        // scales stay positive: dragging past the anchor pins at tiny, no flips
        sx = if (sx.isFinite()) max(0.02, sx) else 1.0
        sy = if (sy.isFinite()) max(0.02, sy) else 1.0
        if (h.length == 2 && (shift || ss.orig.values.all { it.type == "image" || it.type == "note" || it.type == "text" })) { sx = max(sx, sy); sy = sx }
        doc.transact {
            for ((id, o) in ss.orig) if (doc.has(id)) doc.put(BoardShapes.scale(o, sx, sy).copy(x = ax + (o.x - ax) * sx, y = ay + (o.y - ay) * sy))
        }
    }

    private fun dragRotate(ss: Session.Rotating, p: Pt, shift: Boolean) {
        var delta = atan2(p.y - ss.center.y, p.x - ss.center.x) - ss.start
        if (shift) delta = Geometry.angleSnap(delta)
        doc.transact {
            for ((id, o) in ss.orig) {
                val lb = shapes.localBounds(o)
                val cx = o.x + lb.x + lb.w / 2
                val cy = o.y + lb.y + lb.h / 2
                val n = Geometry.rotate(cx, cy, ss.center.x, ss.center.y, delta)
                doc.update(id) { it.copy(x = o.x + n.x - cx, y = o.y + n.y - cy, rot = (o.rot + delta) % (kotlin.math.PI * 2)) }
            }
        }
    }

    private fun dragGrip(ss: Session.Grip, p: Pt, shift: Boolean) {
        val s = doc.shape(ss.id) ?: return
        val pr = s.props
        val dx = pr.dx ?: 0.0
        val dy = pr.dy ?: 0.0
        when (ss.which) {
            "start" -> doc.put(s.copy(x = p.x, y = p.y, props = pr.copy(dx = s.x + dx - p.x, dy = s.y + dy - p.y)))
            "end" -> {
                var d = Pt(p.x - s.x, p.y - s.y)
                if (shift) d = snapped(d.x, d.y)
                doc.put(s.copy(props = pr.copy(dx = d.x, dy = d.y)))
            }
            else -> {
                // the signed distance of the pointer from the straight chord
                val len = hypot(dx, dy).let { if (it == 0.0) 1.0 else it }
                val bend = (p.x - (s.x + dx / 2)) * (-dy / len) + (p.y - (s.y + dy / 2)) * (dx / len)
                doc.put(s.copy(props = pr.copy(bend = if (abs(bend) < 4 / camera.z) 0.0 else bend)))
            }
        }
    }

    fun doubleTap(sx: Double, sy: Double) {
        if (tool != "select") return
        val p = screenToPage(sx, sy)
        val hit = hitTest(p.x, p.y) ?: return placeText(p)
        if (editing?.id == hit.id) return
        if (hit.type == "text" || hit.type == "note" || hit.type == "geo") {
            select(listOf(hit.id))
            startTextEdit(hit.id, label = hit.type == "geo")
        }
    }

    // ── wheel and keys ───────────────────────────────────────────────
    fun wheel(sx: Double, sy: Double, dx: Double, dy: Double, zoom: Boolean) {
        if (zoom) zoomAt(sx, sy, exp(-dy * 0.012)) else pan(-dx, -dy)
    }

    private fun nudge(dx: Double, dy: Double) = doc.transact { for (id in selection) doc.update(id) { it.copy(x = it.x + dx, y = it.y + dy) } }

    /**
     * One key press. [key] is a lower-case letter or digit, or space, escape, delete, backspace, enter, left, right, up, down, =, -, [, ], ?.
     * Copy and paste belong to the screen (they need the clipboard). True when the key was used.
     */
    fun key(key: String, meta: Boolean, shift: Boolean): Boolean {
        if (editing != null) return false
        val arrow = when (key) { "left" -> Pt(-1.0, 0.0); "right" -> Pt(1.0, 0.0); "up" -> Pt(0.0, -1.0); "down" -> Pt(0.0, 1.0); else -> null }
        when {
            key == "space" -> spaceHeld = true
            meta && key == "z" -> if (shift) doc.redo() else doc.undo()
            meta && key == "a" -> selectAll()
            meta && key == "d" -> duplicateSelection()
            meta && (key == "=" || key == "+") -> zoomAt(viewW / 2, viewH / 2, 1.25)
            meta && key == "-" -> zoomAt(viewW / 2, viewH / 2, 1 / 1.25)
            key == "escape" -> if (session != null) cancelSession() else if (selection.isNotEmpty()) select(emptyList()) else setTool("select")
            meta && shift && (key == "delete" || key == "backspace") -> clearBoard()
            key == "delete" || key == "backspace" -> deleteSelection()
            key == "enter" && selection.size == 1 -> {
                val s = doc.shape(selection.first()) ?: return false
                if (s.type == "text" || s.type == "note") startTextEdit(s.id, label = false)
                else if (s.type == "geo") startTextEdit(s.id, label = true)
            }
            arrow != null -> { if (selection.isEmpty()) return false; val d = if (shift) 32.0 else 4.0; nudge(arrow.x * d, arrow.y * d) }
            shift && key == "1" -> fitContent()
            shift && key == "0" -> zoomAt(viewW / 2, viewH / 2, 1 / camera.z)
            meta -> return false
            key == "]" -> bringToFront()
            key == "[" -> sendToBack()
            key in TOOL_KEYS -> setTool(TOOL_KEYS.getValue(key))
            key == "r" -> { setGeoKind("rectangle"); setTool("geo") }
            key == "o" -> { setGeoKind("ellipse"); setTool("geo") }
            else -> return false
        }
        onRender()
        return true
    }

    // ── clipboard and images ─────────────────────────────────────────
    /** The selection (and the images it uses) as the clipboard payload, or null when nothing is selected. */
    fun copySelection(): String? {
        val sel = selection.mapNotNull { doc.shape(it) }
        if (sel.isEmpty()) return null
        val assets = sel.mapNotNull { s -> s.props.assetId?.let { doc.asset(it) } }
        return JsonObject(
            mapOf(
                "quickdraw" to JsonPrimitive(1),
                "shapes" to JsonArray(sel.map { BoardCodec.json(it) }),
                "assets" to JsonObject(assets.associate { it.id to BoardCodec.json(it) }),
            ),
        ).toString()
    }

    /** Pastes a payload of [copySelection]; false when the text is something else. */
    fun paste(text: String): Boolean {
        val data = runCatching { jsonObjectOf(text) }.getOrNull() ?: return false
        if ("quickdraw" !in data) return false
        val list = data["shapes"] as? JsonArray ?: return false
        var z = doc.maxZ()
        val ids = ArrayList<String>()
        doc.transact {
            val renamed = HashMap<String, String>()
            data.obj("assets")?.values?.forEach { v ->
                val a = (v as? JsonObject)?.let { BoardCodec.record(it) } as? Asset ?: return@forEach
                val id = BoardDocument.newId("asset")
                renamed[a.id] = id
                doc.put(a.copy(id = id))
            }
            for (v in list) {
                val s = (v as? JsonObject)?.let { BoardCodec.record(it) } as? Shape ?: continue
                val id = BoardDocument.newId()
                ids.add(id)
                val asset = s.props.assetId
                doc.put(s.copy(id = id, x = s.x + 16, y = s.y + 16, z = ++z, props = if (asset != null) s.props.copy(assetId = renamed[asset] ?: asset) else s.props))
            }
        }
        if (tool != "select") setTool("select")
        select(ids)
        return true
    }

    /** Places a picture ([src] a data URL of [w] x [h] pixels) at [at] or the view's middle, at most 60 % of the view. */
    fun addImage(src: String, w: Int, h: Int, at: Pt? = null) {
        val vw = viewW / camera.z
        val vh = viewH / camera.z
        val k = min(1.0, min(vw * 0.6 / w, vh * 0.6 / h))
        val pw = max(8.0, w * k)
        val ph = max(8.0, h * k)
        val cx = at?.x ?: (-camera.x + vw / 2)
        val cy = at?.y ?: (-camera.y + vh / 2)
        val asset = BoardDocument.newId("asset")
        doc.transact {
            doc.put(Asset(asset, src, w.toDouble(), h.toDouble()))
            doc.put(Shape(BoardDocument.newId(), "image", cx - pw / 2, cy - ph / 2, 0.0, doc.maxZ() + 1, Props(w = pw, h = ph, assetId = asset)))
        }
    }

    /** Shows another board: the gesture and the selection of the last one go with it. */
    fun load(snapshot: String?) {
        cancelSession()
        commitText()
        doc.load(snapshot)
        select(emptyList())
    }

    companion object {
        val TOOLS = listOf("select", "hand", "draw", "highlight", "eraser", "laser", "arrow", "line", "geo", "text", "note")
        const val ZOOM_MIN = 0.05
        const val ZOOM_MAX = 8.0
        const val HANDLE = 8.0
        private val TOOL_KEYS = mapOf(
            "v" to "select", "1" to "select", "h" to "hand", "d" to "draw", "p" to "draw", "b" to "draw", "i" to "highlight",
            "e" to "eraser", "k" to "laser", "a" to "arrow", "l" to "line", "t" to "text", "n" to "note", "g" to "geo",
        )
        private val APPLIES = mapOf(
            "color" to setOf("draw", "highlight", "geo", "arrow", "line", "text", "note"),
            "size" to setOf("draw", "highlight", "geo", "arrow", "line", "text", "note"),
            "dash" to setOf("draw", "geo", "arrow", "line"),
            "fill" to setOf("geo"),
            "font" to setOf("text", "note", "geo"),
        )
    }
}
