package com.diegonmarcos.hardtechcad

import com.diegonmarcos.fleet.platform.FleetClock

// #2490 the viewer's record, shared with the web build. Every writer runs on the main thread (the engines deliver the page's events there).

/** What the viewer sessions of this process reported for one model (the host side of the bridge: ready / shown / painted / error events). */
data class LiveRec(
    val id: String,
    val name: String,
    val lib: String,
    val format: String,
    val url: String,
    val state: String,
    val events: List<String>,
    val shownMs: Long = -1,
    val triangles: Long = -1,
    val paintedPct: Double = -1.0,
    val paintedGl: String = "",
    val error: String = "",
    val viewW: Int = -1,
    val viewH: Int = -1,
    val viewShown: Boolean? = null,
    val viewHwAccel: Boolean? = null,
    /** The last `window.cadDiag()` of that viewer page (JSON text) and when it was read. */
    val js: String = "",
    val jsAt: Long = 0,
    val beganAt: Long = 0,
    /** #1658 the share of the viewer's rectangle on the SCREEN that is not background (PixelCopy of the window); -1 = not measured. */
    val screenPct: Double = -1.0,
    /** #1658 how the frame is presented: webgl, 2d or host (ViewerHealth.Present). */
    val present: String = "webgl",
)

/** The process-wide record of the viewer sessions. Written by ui/ModelViewer.kt, read by the X-Ray App page. */
object CadDiag {
    const val PROBE_ID = "(probe)"
    var clock: () -> Long = { FleetClock.nowMs() }
    private val recs = LinkedHashMap<String, LiveRec>()
    var version: Int = 0
        private set

    fun begin(id: String, name: String, lib: String, format: String, url: String) {
        val t = clock()
        recs[id] = LiveRec(id, name, lib, format, url, "opening", listOf("0 ms  cadOpen $url"), beganAt = t)
        version++
    }

    private fun edit(id: String, f: (LiveRec) -> LiveRec) {
        val r = recs[id] ?: LiveRec(id, id, "", "", "", "no session", emptyList(), beganAt = clock())
        recs[id] = f(r)
        version++
    }

    private fun LiveRec.log(text: String): LiveRec {
        val e = (events + "${clock() - beganAt} ms  $text").takeLast(40)
        return copy(events = e)
    }

    fun event(id: String, text: String) = edit(id) { it.log(text) }
    fun state(id: String, s: String) = edit(id) { it.copy(state = s).log("state $s") }
    fun shown(id: String, triangles: Long) = edit(id) { it.copy(state = "shown", triangles = triangles, shownMs = clock() - it.beganAt).log("shown, $triangles triangles") }
    fun painted(id: String, pct: Double, w: Int, h: Int, gl: String) =
        edit(id) { it.copy(paintedPct = pct, paintedGl = gl).log("painted $pct% of ${w}x$h ($gl)") }
    fun failed(id: String, why: String) = edit(id) { it.copy(state = "failed", error = why).log("error: $why") }
    fun view(id: String, w: Int, h: Int, shown: Boolean, hw: Boolean) = edit(id) { it.copy(viewW = w, viewH = h, viewShown = shown, viewHwAccel = hw) }
    fun screen(id: String, pct: Double, present: String) =
        edit(id) { it.copy(screenPct = pct, present = present).log("on screen ${if (pct < 0) "not measured" else "$pct%"} through $present") }
    fun js(id: String, json: String) = edit(id) { it.copy(js = json, jsAt = clock()) }

    fun snapshot(): List<LiveRec> = recs.values.toList()
    fun clear() { recs.clear(); version++ }
}
