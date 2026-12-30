package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.diegonmarcos.cloudcanvas.board.BoardEditor
import com.diegonmarcos.cloudcanvas.board.BoardMeta
import com.diegonmarcos.cloudcanvas.board.BoardRenderer
import com.diegonmarcos.cloudcanvas.board.BoardShapes
import com.diegonmarcos.cloudcanvas.board.BoardStore
import com.diegonmarcos.cloudcanvas.draw.decodeImage
import com.diegonmarcos.cloudcanvas.draw.encodePng
import com.diegonmarcos.cloudcanvas.draw.jpeg
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.min
import kotlin.math.roundToInt

/** The Board page's state holder (#1787, #2490): the board list, the editor over the open board, and its saving. */
class BoardController(private val store: BoardStore, fonts: FontFamily.Resolver, startTool: String? = null) {
    val renderer = BoardRenderer(fonts)
    val editor = BoardEditor(BoardShapes(renderer))
    var boards by mutableStateOf(store.list())
        private set
    var currentId by mutableStateOf(store.currentId())
        private set
    var message by mutableStateOf<String?>(null)

    /** Bumped when the screen must redraw. */
    var revision by mutableIntStateOf(0)
        private set

    /** Bumped on every user change of the document: the screen saves shortly after. */
    var edits by mutableIntStateOf(0)
        private set
    private var dirty = false

    /** An unreadable board is never written over. */
    private var broken = false

    init {
        editor.onRender = { revision++ }
        editor.onUserEdit = { dirty = true; edits++ }
        boards = store.list()
        open()
        startTool?.let { editor.setTool(it) }
    }

    val current: BoardMeta? get() = boards.firstOrNull { it.id == currentId }

    private fun open() {
        broken = false
        message = null
        runCatching { editor.load(store.read(currentId)) }.onFailure { broken = true; message = "Board: load: ${it.message}" }
        dirty = false
    }

    fun save() {
        if (!dirty || broken) return
        dirty = false
        runCatching { store.write(currentId, editor.doc.snapshot()) }
            .onSuccess { boards = store.list() }
            .onFailure { dirty = true; message = "The board could not be saved: ${it.message}" }
    }

    /** Commits a text in progress and saves: before a switch, and when the page is left. */
    fun flush() { editor.commitText(); save() }

    fun switchTo(id: String) {
        if (id == currentId) return
        flush()
        store.open(id); currentId = id; open()
    }

    fun create(name: String) { flush(); val m = store.create(name); boards = store.list(); currentId = m.id; open() }

    fun rename(name: String) { store.rename(currentId, name); boards = store.list() }

    fun deleteCurrent() { store.delete(currentId); boards = store.list(); currentId = store.currentId(); open() }

    /** Places a picked or pasted picture, at most 2048 pixels a side (a photo stays a JPEG). */
    @OptIn(ExperimentalEncodingApi::class)
    fun importImage(bytes: ByteArray, mime: String) {
        val full = decodeImage(bytes)
        if (full == null) { message = "That file is not a picture."; return }
        val k = min(1.0, 2048.0 / maxOf(full.width, full.height))
        val heic = mime == "image/heic"
        if (k >= 1 && !heic) {
            editor.addImage("data:$mime;base64," + Base64.encode(bytes), full.width, full.height)
            return
        }
        val w = (full.width * k).roundToInt()
        val h = (full.height * k).roundToInt()
        val small = scaled(full, w, h)
        val photo = mime == "image/jpeg" || bytes.size > 600_000
        val (type, data) = if (photo) "image/jpeg" to small.jpeg(85) else {
            val pixels = IntArray(w * h)
            small.readPixels(pixels)
            "image/png" to encodePng(w, h, pixels)
        }
        editor.addImage("data:$type;base64," + Base64.encode(data), w, h)
    }

    private fun scaled(full: ImageBitmap, w: Int, h: Int): ImageBitmap {
        val out = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(w.toFloat(), h.toFloat())) {
            drawRect(Color.Transparent)
            val sx = w.toFloat() / full.width
            val sy = h.toFloat() / full.height
            drawContext.transform.scale(sx, sy, Offset.Zero)
            drawImage(full)
        }
        return out
    }
}
