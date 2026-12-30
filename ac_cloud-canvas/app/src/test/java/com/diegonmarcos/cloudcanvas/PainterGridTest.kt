package com.diegonmarcos.cloudcanvas

import com.diegonmarcos.cloudcanvas.painter.Cell
import com.diegonmarcos.cloudcanvas.painter.PainterGrid as G
import com.diegonmarcos.cloudcanvas.painter.PainterState
import com.diegonmarcos.cloudcanvas.painter.PainterStore
import com.diegonmarcos.cloudcanvas.painter.Vec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #1808 #1823 Painter's grid rules, and rule 16 field parity for the move off the web page (#2490): painter-golden.json was captured by
 * running the page's grid.js before it was deleted (cell counts, keys, positions, polygons, neighbours, sphere points, the codec).
 */
class PainterGridTest {
    private val golden = JSONObject(javaClass.getResource("/painter-golden.json")!!.readText())
    private val sqrt3 = sqrt(3.0)
    private val newFive = listOf("rhombille", "trihexagonal", "snubsquare", "cairo", "elongated")
    private val types = mapOf(
        "rhombille" to listOf("RA", "RB", "RC"), "trihexagonal" to listOf("XH", "XT", "XU"), "snubsquare" to listOf("NA", "NB", "NC", "ND", "NE", "NF"),
        "cairo" to listOf("CA", "CB", "CC", "CD"), "elongated" to listOf("EQ", "EU", "ED"),
    )

    private fun JSONArray.strings() = List(length()) { getString(it) }
    private fun near(a: Double, b: Double, msg: String, eps: Double = 1e-9) = assertEquals(msg, a, b, eps)

    @Test fun listsMatchThePage() {
        assertEquals(golden.getJSONArray("shapes").strings(), PainterStore.SHAPES)
        assertEquals(golden.getJSONArray("frames").strings(), PainterStore.FRAMES)
        assertEquals(golden.getJSONArray("modes").strings(), PainterStore.MODES)
        assertEquals(golden.getJSONArray("layouts").strings(), PainterStore.LAYOUTS)
        assertEquals(golden.getJSONArray("colors").strings(), G.COLORS)
        assertEquals(listOf(15, 100, 40), List(3) { golden.getJSONArray("scales").getInt(it) })
        assertEquals(listOf(G.SCALE_MIN, G.SCALE_MAX, G.SCALE_DEFAULT), listOf(15, 100, 40))
        for (s in PainterStore.SHAPES) assertEquals(golden.getJSONObject("prefixes").getJSONArray(s).strings(), G.PREFIXES[s])
        assertEquals(PainterStore.SHAPES.size, G.SHAPE_LABELS.size)
    }

    @Test fun everyTilingMatchesThePageCellByCell() {
        for (shape in PainterStore.SHAPES) {
            val want = golden.getJSONObject("grids").getJSONObject(shape)
            val cells = G.generate(shape)
            val adj = G.adjacency(cells)
            assertEquals(shape, want.getInt("count"), cells.size)
            val hist = HashMap<Int, Int>()
            adj.nbr.forEach { l -> l.forEach { hist[it.size] = (hist[it.size] ?: 0) + 1 } }
            val wantHist = want.getJSONObject("neighbours")
            assertEquals(shape, wantHist.keys().asSequence().associate { it.toInt() to wantHist.getInt(it) }, hist)
            val sample = want.getJSONArray("cells")
            for (n in 0 until sample.length()) {
                val c = sample.getJSONObject(n)
                val i = c.getInt("i")
                val cell = cells[i]
                assertEquals(shape, c.getString("key"), cell.key)
                assertEquals(c.getString("geom"), cell.geom)
                near(c.getDouble("cx"), cell.cx, "${cell.key} cx", 2e-6)
                near(c.getDouble("cy"), cell.cy, "${cell.key} cy", 2e-6)
                near(c.getDouble("rot"), cell.rot, "${cell.key} rot", 2e-6)
                val p = G.sphere(cell, 40, 1.0)
                val sp = c.getJSONArray("sphere")
                near(sp.getDouble(0), p.x, "x", 2e-6); near(sp.getDouble(1), p.y, "y", 2e-6); near(sp.getDouble(2), p.z, "z", 2e-6)
                val poly = G.polygon(cell)
                val wp = c.getJSONArray("polygon")
                assertEquals(wp.length(), poly.size)
                for (k in poly.indices) {
                    near(wp.getJSONArray(k).getDouble(0), poly[k].x, "${cell.key} v$k", 2e-6)
                    near(wp.getJSONArray(k).getDouble(1), poly[k].y, "${cell.key} v$k", 2e-6)
                }
                val across = c.getJSONArray("across")
                for (k in 0 until across.length()) assertEquals("${cell.key} edge $k", across.getJSONArray(k).strings(), adj.nbr[i][k].map { cells[it].key }.sorted())
            }
        }
    }

    @Test fun theCodecWritesWhatThePageWrote() {
        val st = PainterState()
        G.paint(st, "H,0,0", "#EF4444"); G.paint(st, "OS,1,1", "#ffffff"); G.paint(st, "CA,0,0", "#22c55e")
        assertEquals(JSONObject(golden.getString("encoded")).toString(), JSONObject(G.encode(st)).toString())
        val bad = """{"v":1,"shape":"nope","mode":"view","scale":500,"color":"red","painted":{"hex":{"S,0,0":"#ffffff","H,1,1":"#ABCDEF"}}}"""
        assertEquals(JSONObject(golden.getString("decodedBad")).toString(), JSONObject(G.encode(G.decode(bad))).toString())
        assertTrue(PainterStore.valid(G.encode(st)))
    }

    @Test fun thePrototypeGridsKeepTheirCountsKeysAndPositions() {
        assertEquals(25, G.R)
        val hex = G.generate("hex")
        assertEquals(1951, hex.size)
        for (c in hex) {
            val (q, r) = c.key.removePrefix("H,").split(",").map { it.toInt() }
            assertTrue(abs(q) <= 25 && r >= max(-25, -q - 25) && r <= minOf(25, -q + 25))
            near(1.5 * q, c.cx, c.key); near((sqrt3 / 2) * q + sqrt3 * r, c.cy, c.key)
        }
        assertEquals(2601, G.generate("square").size)
        val tri = G.generate("triangle")
        assertEquals(5151, tri.size)
        assertEquals(PI, tri.first { it.key == "T,-1,0" }.rot, 0.0)
        val oct = G.generate("octagon")
        assertEquals(2601, oct.count { it.geom == "octagon" })
        assertEquals(2601, oct.count { it.geom == "small_square" })
        val w = 2 * cos(PI / 8)
        oct.first { it.key == "OS,3,-2" }.let { near(3 * w + w / 2, it.cx, "cx"); near(-2 * w + w / 2, it.cy, "cy") }
        assertEquals(listOf(19, 25, 45, 50), listOf("hex", "square", "triangle", "octagon").map { G.generate(it, 2).size })
        for (s in PainterStore.SHAPES) {
            val cells = G.generate(s)
            assertEquals(s, cells.size, cells.map { it.key }.toSet().size)
            assertTrue(cells.all { G.shapeOfKey(it.key) == s })
        }
        assertNull(G.shapeOfKey("X,1,2"))
        assertTrue(runCatching { G.generate("circle") }.isFailure)
    }

    @Test fun theSphereFacesOutwardAndClampsItsLatitude() {
        val c = Cell("H,0,0", "hex", 3.0, 4.0, 0.0)
        val p = G.sphere(c, 40)
        assertEquals(1200.0, p.radius, 0.0)
        near(1200.0, sqrt(p.x * p.x + p.y * p.y + p.z * p.z), "outline radius")
        near(1200.0 * cos(160.0 / 1200) * sin(120.0 / 1200), p.x, "x")
        val f = G.sphere(c, 40, 1.0)
        near(1201.0, sqrt(f.x * f.x + f.y * f.y + f.z * f.z), "fill radius")
        val top = G.sphere(Cell("H,0,0", "hex", 0.0, 1e6, 0.0), 40)
        near(PI / 2.1, asin(top.y / 1200), "clamp")
        assertEquals(1000.0, G.camera3dDistance(20), 0.0)
        assertEquals(1400.0, G.camera3dDistance(40), 0.0)
    }

    @Test fun paintEraseClearAndTheStrokeRule() {
        val s = PainterState()
        assertEquals(listOf("hex", "paint", "2d", "#ffffff", "off"), listOf(s.shape, s.mode, s.layout, s.color, s.frames))
        assertEquals(40, s.scale)
        assertTrue(G.paint(s, "H,0,0", "#EF4444"))
        assertEquals("#ef4444", G.colorOf(s, "H,0,0"))
        assertFalse(G.paint(s, "H,0,0", "#ef4444"))
        assertFalse(G.paint(s, "Z,0,0", "#22c55e"))
        assertFalse(G.paint(s, "H,1,0", "red"))
        assertTrue(G.erase(s, "H,0,0"))
        assertFalse(G.erase(s, "H,0,0"))
        for (k in listOf("H,0,0", "S,0,0", "S,1,1", "T,0,0", "O,0,0", "OS,0,0")) G.paint(s, k)
        assertEquals(listOf(1, 2, 1, 2), listOf("hex", "square", "triangle", "octagon").map { G.activeCount(s, it) })
        s.shape = "square"
        assertEquals(2, G.clear(s))
        assertEquals(1, G.activeCount(s, "hex"))
        assertEquals(2, G.activeCount(s, "octagon"))

        val t = PainterState(color = "#3b82f6")
        val st = G.startStroke(t)!!
        assertTrue(st.touch("H,0,0")); assertFalse(st.touch("H,0,0")); assertTrue(st.touch("H,1,0"))
        t.color = "#eab308"
        assertFalse(st.touch("H,0,0")); assertEquals("#3b82f6", G.colorOf(t, "H,0,0")); assertFalse(st.touch(null)); assertEquals(2, st.changed)
        assertTrue(G.startStroke(t)!!.touch("H,0,0"))
        t.mode = "rubber"
        val rub = G.startStroke(t)!!
        assertTrue(rub.touch("H,0,0")); assertFalse(rub.touch("H,5,5")); assertEquals(1, G.activeCount(t))
        t.mode = "view"
        assertNull(G.startStroke(t))
    }

    @Test fun theStateRoundTripsAndGarbageLoadsAsTheDefaults() {
        val s = PainterState("triangle", "rubber", "3d", 77, "#3b82f6", "all")
        G.paint(s, "H,2,-3", "#ef4444"); G.paint(s, "S,-25,25", "#22c55e"); G.paint(s, "T,-50,0", "#a855f7"); G.paint(s, "OS,24,24", "#eab308")
        val back = G.decode(G.encode(s))
        assertEquals(G.encode(s), G.encode(back))
        assertEquals(listOf("triangle", "rubber", "3d", "#3b82f6", "all"), listOf(back.shape, back.mode, back.layout, back.color, back.frames))
        assertEquals(77, back.scale)
        val defaults = G.encode(PainterState())
        for (bad in listOf("not json", null, """{"v":2,"shape":"square"}""")) assertEquals(defaults, G.encode(G.decode(bad)))
        val d = G.decode("""{"v":1,"shape":"circle","mode":"fly","layout":"4d","scale":999,"color":"blue","frames":"nope","painted":{"hex":{"H,0,0":"#FFFFFF","S,0,0":"#ffffff","H,1,1":"red"},"square":"x","cube":{"S,0,0":"#ffffff"}}}""")
        assertEquals(listOf("hex", "paint", "2d", "#ffffff", "off"), listOf(d.shape, d.mode, d.layout, d.color, d.frames))
        assertEquals(100, d.scale)
        assertEquals(mapOf("H,0,0" to "#ffffff"), d.painted["hex"])
        assertTrue(d.painted.getValue("square").isEmpty())
        assertEquals(15, G.clampScale(3.0))
        assertEquals(40, G.clampScale(Double.NaN))
    }

    @Test fun launchOverridesApplyOverTheLoadedState() {
        val s = G.applyOverrides(PainterState(), mapOf("shape" to "octagon", "layout" to "3d", "mode" to "view", "color" to "#A855F7", "scale" to "60", "frames" to "between"))
        assertEquals(listOf("octagon", "3d", "view", "#a855f7", "between"), listOf(s.shape, s.layout, s.mode, s.color, s.frames))
        assertEquals(60, s.scale)
        val t = G.applyOverrides(PainterState(), mapOf("shape" to "blob", "scale" to "", "frames" to "x"))
        assertEquals(listOf("hex", "off"), listOf(t.shape, t.frames))
        assertEquals(40, t.scale)
    }

    private fun area(p: List<Vec>): Double {
        var a = 0.0
        for (i in p.indices) a += p[i].x * p[(i + 1) % p.size].y - p[(i + 1) % p.size].x * p[i].y
        return a / 2
    }

    @Test fun theTilingCellShapes() {
        newFive.forEach { G.generate(it) }
        fun sides(s: String) = types.getValue(s).map { G.template(it).size }
        assertEquals(listOf(4, 4, 4), sides("rhombille"))
        assertEquals(listOf(6, 3, 3), sides("trihexagonal"))
        assertEquals(listOf(4, 4, 3, 3, 3, 3), sides("snubsquare"))
        assertEquals(listOf(5, 5, 5, 5), sides("cairo"))
        assertEquals(listOf(4, 3, 3), sides("elongated"))
        for (p in types.getValue("rhombille")) {
            val t = G.template(p)
            fun d(a: Int, b: Int) = hypot(t[a].x - t[b].x, t[a].y - t[b].y)
            near(d(0, 1), d(1, 2), "edges"); near(d(2, 3), d(0, 1), "edges")
            val diags = listOf(d(0, 2), d(1, 3)).sorted()
            near(d(0, 1), diags[0], "short diagonal"); near(d(0, 1) * sqrt3, diags[1], "long diagonal")
        }
        val areas = types.getValue("cairo").map { abs(area(G.template(it))) }
        areas.forEach { near(areas[0], it, "cairo areas") }
    }

    @Test fun adjacencyOfEveryTiling() {
        for (s in newFive) {
            val cells = G.generate(s)
            val adj = G.adjacency(cells)
            assertTrue(s, adj.edgeCells.values.all { it.size == 1 || it.size == 2 })
            assertTrue(s, adj.edgeCells.values.count { it.size == 2 } > adj.edgeCells.size / 2)
            cells.forEachIndexed { i, c ->
                assertEquals(G.template(c.geom).size, adj.nbr[i].size)
                adj.nbr[i].forEach { l ->
                    assertTrue(s, l.size <= 1)
                    if (l.isEmpty()) assertTrue("$s ${c.key}", max(abs(c.cx), abs(c.cy)) > G.WINDOW - 4.5)
                    else assertTrue("$s symmetric", adj.nbr[l[0]].any { i in it })
                }
            }
        }
        fun degree(shape: String, geom: String): Int {
            val cells = G.generate(shape)
            val c = cells.indexOfFirst { it.geom == geom && abs(it.cx) < 3 && abs(it.cy) < 3 }
            return G.adjacency(cells).nbr[c].count { it.isNotEmpty() }
        }
        assertEquals(listOf(6, 4, 8, 4, 3), listOf(degree("hex", "hex"), degree("square", "square"), degree("octagon", "octagon"), degree("octagon", "small_square"), degree("triangle", "triangle")))
    }

    @Test fun hideFramesPerModeOnEveryTiling() {
        for (mode in PainterStore.FRAMES) {
            val between = mode == "between" || mode == "all"
            val outside = mode == "outside" || mode == "all"
            G.frameInfo(mode, false, booleanArrayOf(true)).let { assertEquals(outside, it.hidden); assertFalse(it.edges[0]) }
            G.frameInfo(mode, true, booleanArrayOf(true)).let { assertFalse(it.hidden); assertEquals(between, it.edges[0]) }
            G.frameInfo(mode, true, booleanArrayOf(false)).let { assertFalse(it.hidden); assertFalse(it.edges[0]) }
        }
        for (shape in PainterStore.SHAPES) {
            val cells = G.generate(shape)
            val adj = G.adjacency(cells)
            val st = PainterState(shape)
            fun inner(i: Int) = max(abs(cells[i].cx), abs(cells[i].cy)) < 10 && adj.nbr[i].all { it.isNotEmpty() }
            val a = cells.indices.first { inner(it) }
            val eAB = adj.nbr[a].indexOfFirst { it.size == 1 }
            val b = adj.nbr[a][eAB][0]
            val c = cells.indices.first { i -> i != a && i != b && inner(i) && adj.nbr[a].none { i in it } && adj.nbr[b].none { i in it } }
            G.paint(st, cells[a].key, "#ef4444"); G.paint(st, cells[b].key, "#22c55e"); G.paint(st, cells[c].key, "#3b82f6")
            val u = adj.nbr[a].withIndex().first { (k, l) -> k != eAB && l.size == 1 }.value[0]
            fun merged(i: Int) = G.frameOfCell(st, cells, adj, i).edges.withIndex().filter { it.value }.map { it.index }
            for (mode in PainterStore.FRAMES) {
                st.frames = mode
                val between = mode == "between" || mode == "all"
                for (i in listOf(a, b, c)) assertFalse(G.frameOfCell(st, cells, adj, i).hidden)
                assertEquals("$shape $mode", mode == "outside" || mode == "all", G.frameOfCell(st, cells, adj, u).hidden)
                assertEquals("$shape $mode", if (between) listOf(eAB) else emptyList<Int>(), merged(a))
                assertEquals(if (between) 1 else 0, merged(b).size)
                assertTrue(merged(c).isEmpty())
                assertTrue(merged(u).isEmpty())
            }
            st.frames = "between"
            val before = merged(a).size
            G.paint(st, cells[u].key, "#a855f7")
            assertEquals("$shape paint", before + 1, merged(a).size)
            G.erase(st, cells[u].key)
            assertEquals("$shape erase", before, merged(a).size)
            G.clear(st); st.frames = "all"
            assertNotNull(G.frameOfCell(st, cells, adj, a))
            assertTrue(G.frameOfCell(st, cells, adj, a).hidden)
            assertTrue(merged(a).isEmpty())
        }
    }
}
