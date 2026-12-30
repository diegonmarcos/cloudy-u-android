package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudcanvas.painter.Adjacency
import com.diegonmarcos.cloudcanvas.painter.Cell
import com.diegonmarcos.cloudcanvas.painter.PainterGrid
import com.diegonmarcos.cloudcanvas.painter.PainterState
import com.diegonmarcos.cloudcanvas.painter.PainterStore
import com.diegonmarcos.cloudcanvas.painter.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Painter's state holder (#1808, #2490): the painting, the view (zoom, pan, orbit) and the save; kept by the shell across a tab switch. */
class PainterController(private val store: PainterStore, overrides: Map<String, String> = emptyMap()) {
    val state: PainterState = PainterGrid.applyOverrides(PainterGrid.decode(store.read()), overrides)
    var cells: List<Cell> = PainterGrid.generate(state.shape)
        private set
    var adjacency: Adjacency = PainterGrid.adjacency(cells)
        private set

    /** Bumped on every change of the painting or the choices: the UI reads it and the save follows it. */
    var revision by mutableIntStateOf(0)
        private set

    /** Bumped when only the view moves. */
    var camera by mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
    private var dirty = false
    private var stroke: Stroke? = null

    var zoom = 1.0
        private set

    /** 2D pan target in world units. */
    var targetX = 0.0
        private set
    var targetY = 0.0
        private set

    /** 3D orbit around the sphere's centre. */
    var azimuth = 0.0
        private set
    var elevation = 0.0
        private set
    var distance = PainterGrid.camera3dDistance(state.scale)
        private set

    private fun changed() { dirty = true; revision++ }

    fun setShape(shape: String) {
        if (shape == state.shape) return
        state.shape = shape
        cells = PainterGrid.generate(shape)
        adjacency = PainterGrid.adjacency(cells)
        changed()
    }

    fun setMode(mode: String) { state.mode = mode; changed() }
    fun setFrames(frames: String) { if (frames != state.frames) { state.frames = frames; changed() } }
    fun setColor(color: String) { state.color = color; changed() }
    fun setLayout(layout: String) { if (layout != state.layout) { state.layout = layout; center(); changed() } }

    fun setScale(scale: Double) {
        state.scale = PainterGrid.clampScale(scale)
        if (state.layout == "3d") distance = PainterGrid.camera3dDistance(state.scale)
        changed()
    }

    fun clear() { PainterGrid.clear(state); changed() }

    fun center() {
        zoom = 1.0; targetX = 0.0; targetY = 0.0; azimuth = 0.0; elevation = 0.0
        distance = PainterGrid.camera3dDistance(state.scale)
        camera++
    }

    fun strokeStart(): Boolean { stroke = PainterGrid.startStroke(state); return stroke != null }
    fun strokeTouch(key: String?) { if (stroke?.touch(key) == true) changed() }
    fun strokeEnd() { if (stroke != null) { stroke = null; save() } }

    /** Zoom is always on; pan moves the view only in View mode flat, orbit only in View mode on the sphere. */
    fun gesture(factor: Float, dx: Float, dy: Float, viewHeight: Float) {
        if (viewHeight <= 0f) return
        if (factor != 1f) {
            if (state.layout == "3d") distance = (distance / factor).coerceIn(50.0, 19000.0)
            else zoom = (zoom * factor).coerceIn(0.05, 40.0)
        }
        if (state.mode == "view") {
            if (state.layout == "3d") {
                azimuth -= 2 * PI * dx / viewHeight
                elevation = (elevation + 2 * PI * dy / viewHeight).coerceIn(-1.55, 1.55)
            } else {
                val perPx = PainterGrid.FRUSTUM / viewHeight / zoom
                targetX -= dx * perPx
                targetY += dy * perPx
            }
        }
        camera++
    }

    /** The eye's position on the orbit. */
    fun eye(): DoubleArray = doubleArrayOf(distance * cos(elevation) * sin(azimuth), distance * sin(elevation), distance * cos(elevation) * cos(azimuth))

    fun save() {
        if (!dirty) return
        dirty = false
        runCatching { store.write(PainterGrid.encode(state)) }
            .onSuccess { message = null }
            .onFailure { dirty = true; message = "Painter could not be saved: ${it.message}" }
    }
}
