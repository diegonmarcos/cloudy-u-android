package com.diegonmarcos.cloudcanvas

import com.diegonmarcos.cloudcanvas.board.Bounds
import com.diegonmarcos.cloudcanvas.board.BoardCodec
import com.diegonmarcos.cloudcanvas.board.BoardDocument
import com.diegonmarcos.cloudcanvas.board.BoardEditor
import com.diegonmarcos.cloudcanvas.board.BoardPalette
import com.diegonmarcos.cloudcanvas.board.BoardShapes
import com.diegonmarcos.cloudcanvas.board.Geometry
import com.diegonmarcos.cloudcanvas.board.Pointer
import com.diegonmarcos.cloudcanvas.board.PointerKind
import com.diegonmarcos.cloudcanvas.board.Shape
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rule 16 field parity for the Board's move off the web page (#2490): board-golden.json was captured by running the Quickdraw engine the
 * page shipped, before it was deleted (snapshot records, ink outlines, wobbles, bounds, hits, scaling, undo); then the editor's gestures.
 */
class BoardEngineTest {
    private val golden = JSONObject(javaClass.getResource("/board-golden.json")!!.readText())
    private val shapes = BoardShapes { text, size, _ -> text.length * size * 0.5 }

    private fun JSONArray.doubles() = List(length()) { getDouble(it) }

    private fun near(want: JSONArray, got: List<Double>, what: String) {
        assertEquals("$what length", want.length(), got.size)
        for (i in got.indices) assertEquals("$what [$i]", want.getDouble(i), got[i], 2e-6)
    }

    /** JSON trees equal with numbers compared as numbers. */
    private fun same(a: Any?, b: Any?, at: String) {
        when (a) {
            is JSONObject -> {
                assertTrue(at, b is JSONObject)
                b as JSONObject
                assertEquals("$at keys", a.keys().asSequence().toSet(), b.keys().asSequence().toSet())
                for (k in a.keys()) same(a.get(k), b.get(k), "$at.$k")
            }
            is JSONArray -> {
                assertTrue(at, b is JSONArray)
                b as JSONArray
                assertEquals("$at length", a.length(), b.length())
                for (i in 0 until a.length()) same(a.get(i), b.get(i), "$at[$i]")
            }
            is Number -> assertEquals(at, a.toDouble(), (b as Number).toDouble(), 1e-9)
            else -> assertEquals(at, a, b)
        }
    }

    private fun loaded(): BoardDocument = BoardDocument().also { it.load(golden.getJSONObject("snapshot").toString()) }

    @Test fun everyFieldOfASavedBoardSurvivesTheRoundTrip() {
        val snapshot = golden.getJSONObject("snapshot")
        val records = BoardCodec.records(snapshot.toString())
        assertEquals(snapshot.getJSONObject("document").getJSONObject("store").length(), records.size)
        same(snapshot, JSONObject(BoardCodec.snapshot(records)), "snapshot")
    }

    @Test fun inkWobbleAndPolygonsMatchTheEngine() {
        val rand = Geometry.seededRand("shape:abc")
        near(golden.getJSONArray("rand"), List(4) { rand() }, "rand")
        val geo = golden.getJSONObject("geo")
        for (g in BoardPalette.GEO_IDS) near(geo.getJSONArray(g), Geometry.geoPolygon(g, 120.0, 80.0), g)
        near(golden.getJSONArray("wobble"), Geometry.wobblePolyline(Geometry.ellipsePolygon(120.0, 80.0, 48), "shape:abc", 34.0, 0.8), "wobble")
        near(golden.getJSONArray("bow"), Geometry.bowPolygon(Geometry.geoPolygon("rectangle", 120.0, 80.0), "shape:abc"), "bow")
        val trail = golden.getJSONArray("trail").doubles()
        near(golden.getJSONArray("inkMouse"), Geometry.strokeOutline(trail, 5.2, true), "mouse ink")
        near(golden.getJSONArray("inkPen"), Geometry.strokeOutline(trail, 10.0, false), "pen ink")
        near(golden.getJSONArray("dot"), Geometry.strokeOutline(listOf(3.0, 4.0, 0.5), 4.0), "dot")
    }

    @Test fun boundsHitsMarqueeAndScalingMatchTheEngine() {
        val doc = loaded()
        val probes = golden.getJSONArray("probes")
        val want = golden.getJSONArray("shapes")
        for (n in 0 until want.length()) {
            val w = want.getJSONObject(n)
            val id = w.getString("id")
            val s = doc.shape(id)!!
            fun Bounds.list() = listOf(x, y, this.w, h)
            near(w.getJSONArray("local"), shapes.localBounds(s).list(), "$id local")
            near(w.getJSONArray("page"), shapes.pageBounds(s).list(), "$id page")
            for (i in 0 until probes.length()) {
                val p = probes.getJSONArray(i)
                assertEquals("$id hit ${p}", w.getJSONArray("hits").getBoolean(i), shapes.hit(s, p.getDouble(0), p.getDouble(1), 8.0))
            }
            val rects = listOf(Bounds(0.0, 0.0, 30.0, 30.0), Bounds(50.0, 25.0, 5.0, 5.0), Bounds(200.0, 200.0, 10.0, 10.0), Bounds(60.0, 45.0, 40.0, 40.0))
            rects.forEachIndexed { i, r -> assertEquals("$id marquee $i", w.getJSONArray("marquee").getBoolean(i), shapes.marqueeHits(s, r)) }
            val scaled = BoardShapes.scale(s, 2.0, 0.5).props
            val ws = w.getJSONObject("scaled")
            if (ws.has("pts")) near(ws.getJSONArray("pts"), scaled.pts!!, "$id scaled pts")
            for ((k, v) in listOf("w" to scaled.w, "h" to scaled.h, "dx" to scaled.dx, "dy" to scaled.dy, "bend" to scaled.bend)) {
                if (ws.has(k)) assertEquals("$id scaled $k", ws.getDouble(k), v!!, 2e-6)
            }
        }
    }

    @Test fun undoAndRedoStepThroughGesturesAsTheEngineDid() {
        val doc = BoardDocument()
        val src = loaded()
        doc.put(src.shape("shape:draw")!!)
        doc.beginBatch()
        doc.update("shape:draw") { it.copy(x = 99.0) }
        doc.put(src.shape("shape:hl")!!)
        doc.remove(listOf("shape:hl"))
        doc.put(src.shape("shape:line")!!)
        doc.endBatch()
        fun snap() = doc.shapes().map { it.id to it.x }.sortedBy { it.first }
        val want = golden.getJSONArray("history")
        fun check(i: Int) {
            val w = want.getJSONArray(i)
            assertEquals("history $i", List(w.length()) { w.getJSONArray(it).getString(0) to w.getJSONArray(it).getDouble(1) }, snap())
        }
        check(0); doc.undo(); check(1); doc.undo(); check(2); doc.redo(); check(3); doc.redo(); check(4)
    }

    // ── the editor's gestures ────────────────────────────────────────
    private fun editor() = BoardEditor(shapes).also { it.setViewSize(400.0, 800.0) }

    private var time = 0L
    private fun BoardEditor.drag(vararg at: Pair<Double, Double>, kind: PointerKind = PointerKind.Touch, id: Long = 1) {
        time += 1000
        down(Pointer(id, kind, at[0].first, at[0].second, time))
        for (p in at.drop(1)) move(Pointer(id, kind, p.first, p.second, time + 100))
        up(Pointer(id, kind, at.last().first, at.last().second, time + 500))
    }

    private fun BoardEditor.only(): Shape = doc.shapes().single()

    @Test fun everyToolMakesItsShape() {
        for ((tool, type) in listOf("draw" to "draw", "highlight" to "highlight", "line" to "line", "arrow" to "arrow", "geo" to "geo")) {
            val e = editor()
            e.setTool(tool)
            e.drag(10.0 to 10.0, 60.0 to 50.0, 110.0 to 90.0)
            assertEquals(type, e.only().type)
            e.doc.undo()
            assertEquals("$tool undoes as one", 0, e.doc.size)
        }
        for (tool in listOf("text", "note")) {
            val e = editor()
            e.setTool(tool)
            e.drag(100.0 to 100.0)
            assertEquals(tool, e.only().type)
            assertNotNull(e.editing)
            e.setEditingText("x")
            e.commitText()
            assertEquals("x", e.only().props.text)
        }
        val e = editor()
        e.setTool("text")
        e.drag(100.0 to 100.0)
        e.commitText()
        assertEquals("empty text evaporates", 0, e.doc.size)
    }

    @Test fun selectMoveDuplicateEraseStyleAndClear() {
        val e = editor()
        e.setTool("geo")
        e.drag(100.0 to 100.0, 200.0 to 200.0)
        val id = e.only().id
        assertEquals("select", e.tool)
        assertEquals(setOf(id), e.selection)
        e.setStyle("color", "red")
        assertEquals("red", e.only().props.color)
        e.drag(100.0 to 150.0, 130.0 to 150.0)
        assertEquals(130.0, e.only().x, 1e-9)
        e.duplicateSelection()
        assertEquals(2, e.doc.size)
        e.bringToFront()
        assertTrue(e.doc.shape(e.selection.single())!!.z > e.doc.shape(id)!!.z)
        assertTrue(e.key("delete", meta = false, shift = false))
        assertEquals(1, e.doc.size)
        e.setSelectedGeoKind("ellipse")
        e.setTool("eraser")
        e.drag(130.0 to 150.0, 131.0 to 150.0)
        assertEquals(0, e.doc.size)
        e.doc.undo()
        assertEquals(1, e.doc.size)
        e.clearBoard()
        assertEquals(0, e.doc.size)
        e.doc.undo()
        assertEquals(1, e.doc.size)
    }

    @Test fun twoFingersZoomAndTakeTheStrokeBack() {
        val e = editor()
        e.down(Pointer(1, PointerKind.Touch, 100.0, 100.0, 0))
        e.down(Pointer(2, PointerKind.Touch, 200.0, 100.0, 1))
        e.move(Pointer(2, PointerKind.Touch, 300.0, 100.0, 2))
        e.up(Pointer(2, PointerKind.Touch, 300.0, 100.0, 3))
        e.up(Pointer(1, PointerKind.Touch, 100.0, 100.0, 4))
        assertEquals(0, e.doc.size)
        assertEquals(2.0, e.camera.z, 1e-9)
    }

    @Test fun aStylusArmsPenModeAndThePaperIgnoresThePalm() {
        val e = editor()
        e.drag(10.0 to 10.0, 90.0 to 90.0, kind = PointerKind.Pen)
        assertTrue(e.penMode)
        assertEquals(true, e.only().props.isPen)
        e.drag(10.0 to 200.0, 90.0 to 200.0)
        assertEquals("a finger does not draw in pen mode", 1, e.doc.size)
    }

    @Test fun copyPasteAndPicturesKeepTheirAssets() {
        val e = editor()
        e.addImage("data:image/png;base64,AA==", 640, 480)
        e.selectAll()
        val payload = e.copySelection()!!
        assertTrue(e.paste(payload))
        assertEquals(2, e.doc.shapes().size)
        assertEquals(4, e.doc.size)
        assertEquals(2, e.doc.shapes().mapNotNull { it.props.assetId }.toSet().size)
        assertFalse(e.paste("plain words"))
        e.select(emptyList())
        assertNull(e.copySelection())
    }

    @Test fun theLaserFadesAndIsNeverStored() {
        val e = editor()
        e.setTool("laser")
        e.drag(10.0 to 10.0, 90.0 to 90.0)
        assertEquals(0, e.doc.size)
        assertTrue(e.tickLaser(e.now()))
        assertFalse(e.tickLaser(e.now() + 2000))
    }

    @Test fun everyToolGridAndStyleOfThePageIsStillOffered() {
        assertEquals(listOf("select", "hand", "draw", "highlight", "eraser", "laser", "arrow", "line", "geo", "text", "note"), BoardEditor.TOOLS)
        assertEquals(listOf("black", "grey", "light-violet", "violet", "blue", "light-blue", "yellow", "orange", "green", "light-green", "light-red", "red"), BoardPalette.COLORS)
        assertEquals(listOf("s", "m", "l", "xl"), BoardPalette.SIZE_IDS)
        assertEquals(listOf("draw", "solid", "dashed", "dotted"), BoardPalette.DASH_IDS)
        assertEquals(listOf("none", "semi", "solid", "pattern"), BoardPalette.FILL_IDS)
        assertEquals(listOf("rectangle", "ellipse", "triangle", "diamond", "hexagon", "star", "cloud"), BoardPalette.GEO_IDS)
        assertEquals(listOf("none", "lines", "ruled", "dots", "crosses", "iso"), BoardPalette.GRID_IDS)
    }
}
