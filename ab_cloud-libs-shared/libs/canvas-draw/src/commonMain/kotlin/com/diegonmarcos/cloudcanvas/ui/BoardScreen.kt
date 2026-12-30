package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcanvas.board.BoardEditor
import com.diegonmarcos.cloudcanvas.board.BoardPalette
import com.diegonmarcos.cloudcanvas.board.BoardShapes
import com.diegonmarcos.cloudcanvas.board.BoardStore
import com.diegonmarcos.cloudcanvas.board.Pointer
import com.diegonmarcos.cloudcanvas.board.PointerKind
import com.diegonmarcos.cloudcanvas.board.Session
import com.diegonmarcos.cloudcanvas.board.boardFont
import com.diegonmarcos.cloudcanvas.draw.ExportNames
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.coroutines.delay

private const val SAVE_DELAY_MS = 800L
private const val CREDIT_URL = "https://tryquickdraw.com"

private val TOOL_BUTTONS: List<Triple<String, ImageVector, String>> = listOf(
    Triple("select", Icons.Filled.NearMe, "Select (V)"), Triple("hand", Icons.Filled.PanTool, "Hand (H)"),
    Triple("draw", Icons.Filled.Edit, "Draw (D)"), Triple("highlight", Icons.Filled.BorderColor, "Highlight (I)"),
    Triple("eraser", Icons.Filled.AutoFixNormal, "Eraser (E)"), Triple("laser", Icons.Filled.Flare, "Laser (K)"),
    Triple("line", Icons.Filled.HorizontalRule, "Line (L)"), Triple("arrow", Icons.Filled.NorthEast, "Arrow (A)"),
    Triple("geo", Icons.Filled.Category, "Shape (G)"), Triple("text", Icons.Filled.Title, "Text (T)"),
    Triple("note", Icons.Filled.StickyNote2, "Sticky note (N)"),
)

private val SHORTCUTS = listOf(
    "Tools" to listOf("Select" to "V / 1", "Hand (hold Space)" to "H", "Draw" to "D / P / B", "Highlight" to "I", "Eraser" to "E", "Laser" to "K", "Arrow" to "A", "Line" to "L", "Shape" to "G", "Rectangle" to "R", "Ellipse" to "O", "Text" to "T", "Sticky note" to "N"),
    "Edit" to listOf("Undo" to "Ctrl+Z", "Redo" to "Shift+Ctrl+Z", "Select all" to "Ctrl+A", "Copy" to "Ctrl+C", "Cut" to "Ctrl+X", "Paste" to "Ctrl+V", "Duplicate" to "Ctrl+D"),
    "Arrange" to listOf("Bring to front" to "]", "Send to back" to "[", "Nudge" to "Arrows (Shift = 8x)"),
    "View" to listOf("Zoom to fit" to "Shift+1", "Reset zoom" to "Shift+0", "Zoom in / out" to "Ctrl +/-"),
    "Board" to listOf("Delete selection" to "Backspace", "Clear board" to "Shift+Ctrl+Backspace", "Edit / finish text" to "Enter", "Cancel / deselect" to "Esc"),
    "Help" to listOf("Keyboard shortcuts" to "?"),
)

private val KEY_NAMES: Map<Key, String> = mapOf(
    Key.Spacebar to "space", Key.Escape to "escape", Key.Delete to "delete", Key.Backspace to "backspace", Key.Enter to "enter",
    Key.DirectionLeft to "left", Key.DirectionRight to "right", Key.DirectionUp to "up", Key.DirectionDown to "down",
    Key.Equals to "=", Key.Plus to "+", Key.Minus to "-", Key.LeftBracket to "[", Key.RightBracket to "]", Key.Slash to "?",
    Key.Zero to "0", Key.One to "1", Key.A to "a", Key.B to "b", Key.C to "c", Key.D to "d", Key.E to "e", Key.G to "g", Key.H to "h",
    Key.I to "i", Key.K to "k", Key.L to "l", Key.N to "n", Key.O to "o", Key.P to "p", Key.R to "r", Key.T to "t", Key.V to "v",
    Key.X to "x", Key.Z to "z",
)

@Composable
fun BoardScreen(ctl: BoardController, modifier: Modifier = Modifier) {
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    val host = rememberBoardHost(ctl)
    LaunchedEffect(ctl.edits) { delay(SAVE_DELAY_MS); ctl.save() }
    DisposableEffect(ctl) { onDispose { ctl.flush() } }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ctl.boards.forEach { b -> FilterChip(selected = b.id == ctl.currentId, onClick = { ctl.switchTo(b.id) }, label = { Text(b.name) }, modifier = Modifier.testTag("board_" + b.id)) }
            AssistChip(onClick = { ctl.create(BoardStore.DEFAULT_NAME) }, label = { Text("New board") })
            AssistChip(onClick = { renaming = true }, label = { Text("Rename") })
            AssistChip(onClick = { deleting = true }, label = { Text("Delete") })
        }
        ctl.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp)) }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            BoardSurface(ctl, host, onHelp = { help = true })
            BoardDock(ctl, host, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(ctl.current?.name ?: "") }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename board") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { ctl.rename(name); renaming = false }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${ctl.current?.name ?: "board"}?") },
            text = { Text("The board and everything on it is removed from this device.") },
            confirmButton = { TextButton(onClick = { ctl.deleteCurrent(); deleting = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
    if (help) {
        AlertDialog(
            onDismissRequest = { help = false },
            title = { Text("Keyboard shortcuts") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for ((group, rows) in SHORTCUTS) {
                        Text(group, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                        for ((name, keys) in rows) Row(Modifier.fillMaxWidth()) {
                            Text(name, Modifier.weight(1f), fontSize = 13.sp)
                            Text(keys, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { help = false }) { Text("Close") } },
        )
    }
}

private fun handleKey(ctl: BoardController, host: BoardHost, e: KeyEvent, onHelp: () -> Unit): Boolean {
    val editor = ctl.editor
    val name = KEY_NAMES[e.key] ?: return false
    if (e.type == KeyEventType.KeyUp) {
        if (name == "space") editor.spaceHeld = false
        return false
    }
    if (editor.editing != null) return false
    val meta = e.isCtrlPressed || e.isMetaPressed
    if (meta && (name == "c" || name == "x")) {
        val payload = editor.copySelection() ?: return true
        host.copyText(payload)
        if (name == "x") editor.deleteSelection()
        return true
    }
    if (meta && name == "v") { host.paste { editor.paste(it) }; return true }
    if (name == "?" && e.isShiftPressed) { onHelp(); return true }
    return editor.key(name, meta, e.isShiftPressed)
}

@Composable
private fun BoardSurface(ctl: BoardController, host: BoardHost, onHelp: () -> Unit) {
    val editor = ctl.editor
    val density = LocalDensity.current.density
    val focus = remember { FocusRequester() }
    val uri = LocalUriHandler.current
    ctl.revision   // recomposes the overlays
    LaunchedEffect(editor.scribbles.isNotEmpty()) {
        while (editor.scribbles.isNotEmpty()) withFrameMillis { editor.tickLaser() }
    }
    LaunchedEffect(ctl) { runCatching { focus.requestFocus() } }
    val cursor = when {
        editor.spaceHeld || editor.tool == "hand" -> PointerIcon.Hand
        editor.tool == "text" -> PointerIcon.Text
        editor.tool == "select" -> PointerIcon.Default
        else -> PointerIcon.Crosshair
    }
    Box(Modifier.fillMaxSize().focusRequester(focus).onKeyEvent { handleKey(ctl, host, it, onHelp) }.focusable()) {
        Canvas(
            Modifier.fillMaxSize().testTag("canvas_board_surface").pointerHoverIcon(cursor)
                .onSizeChanged { editor.setViewSize(it.width / density.toDouble(), it.height / density.toDouble()) }
                .pointerInput(ctl) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val mods = event.keyboardModifiers
                            if (event.type == PointerEventType.Scroll) {
                                val c = event.changes.first()
                                editor.wheel(c.position.x / density.toDouble(), c.position.y / density.toDouble(), c.scrollDelta.x * 40.0, c.scrollDelta.y * 40.0, mods.isCtrlPressed || mods.isMetaPressed)
                                c.consume()
                                continue
                            }
                            for (c in event.changes) {
                                val kind = when (c.type) { PointerType.Mouse -> PointerKind.Mouse; PointerType.Stylus, PointerType.Eraser -> PointerKind.Pen; else -> PointerKind.Touch }
                                val p = Pointer(
                                    c.id.value, kind, c.position.x / density.toDouble(), c.position.y / density.toDouble(), c.uptimeMillis,
                                    c.pressure.toDouble(), mods.isShiftPressed, mods.isAltPressed, event.buttons.isTertiaryPressed,
                                )
                                when {
                                    c.pressed && !c.previousPressed -> if (!(kind == PointerKind.Mouse && event.buttons.isSecondaryPressed)) {
                                        runCatching { focus.requestFocus() }
                                        editor.down(p)
                                    }
                                    c.pressed -> if (c.position != c.previousPosition) editor.move(p)
                                    c.previousPressed -> editor.up(p)
                                }
                                c.consume()
                            }
                        }
                    }
                },
        ) {
            ctl.revision
            with(ctl.renderer) { scene(editor, editor.camera, density, editing = editor.editing) }
            withTransform({ scale(density, density, Offset.Zero) }) { overlay(editor) }
        }
        TextEditor(ctl, density)
        Text(
            "Quickdraw", color = Color(if (editor.theme.id == "dark") 0x66FFFFFF else 0x66000000), fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopEnd).clickable { runCatching { uri.openUri(CREDIT_URL) } }.padding(8.dp),
        )
    }
}

/** Selection frame and handles, the marquee, the eraser's trail and the laser, in dp. */
private fun DrawScope.overlay(editor: BoardEditor) {
    val t = editor.theme
    val line = Color(t.selection)
    fun handle(at: Offset, round: Boolean) {
        if (round) {
            drawCircle(Color(t.handleFill), 5f, at); drawCircle(line, 5f, at, style = Stroke(1.5f))
        } else {
            val o = at - Offset(4.5f, 4.5f)
            drawRect(Color(t.handleFill), o, Size(9f, 9f)); drawRect(line, o, Size(9f, 9f), style = Stroke(1.5f))
        }
    }
    fun screen(x: Double, y: Double) = editor.pageToScreen(x, y).let { Offset(it.x.toFloat(), it.y.toFloat()) }
    if (editor.tool == "select" && editor.selection.isNotEmpty() && editor.editing == null) {
        val one = if (editor.selection.size == 1) editor.doc.shape(editor.selection.first()) else null
        if (one != null && (one.type == "arrow" || one.type == "line")) {
            for ((_, p) in editor.gripPoints(one)) handle(screen(p.x, p.y), true)
        } else {
            val rotated = one != null && one.rot != 0.0
            if (rotated) {
                val c = editor.shapes.corners(one!!).map { screen(it.x, it.y) }
                drawPath(Path().apply { moveTo(c[0].x, c[0].y); for (i in 1..3) lineTo(c[i].x, c[i].y); close() }, line, style = Stroke(1.5f))
            }
            val b = editor.selectionBounds() ?: return
            val tl = editor.pageToScreen(b.x, b.y)
            val br = editor.pageToScreen(b.x + b.w, b.y + b.h)
            if (!rotated) drawRect(line, Offset(tl.x.toFloat(), tl.y.toFloat()), Size((br.x - tl.x).toFloat(), (br.y - tl.y).toFloat()), style = Stroke(1.5f))
            val knob = Offset(((tl.x + br.x) / 2).toFloat(), (tl.y - 22).toFloat())
            drawLine(line, Offset(knob.x, tl.y.toFloat()), Offset(knob.x, knob.y + 5f), 1.5f)
            handle(knob, true)
            if (!rotated) for ((_, p) in editor.resizePoints(tl, br)) handle(Offset(p.x.toFloat(), p.y.toFloat()), false)
        }
    }
    val session = editor.session
    if (session is Session.Marquee) session.rect?.let { r ->
        val at = screen(r.x, r.y)
        val size = Size((r.w * editor.camera.z).toFloat(), (r.h * editor.camera.z).toFloat())
        drawRect(Color(t.selectionFill), at, size)
        drawRect(line, at, size, style = Stroke(1f))
    }
    fun trail(points: List<Offset>) = Path().apply { moveTo(points[0].x, points[0].y); for (i in 1 until points.size) lineTo(points[i].x, points[i].y) }
    if (session is Session.Erasing && session.trail.size > 2) {
        val pts = session.trail.chunked(2).map { screen(it[0], it[1]) }
        drawPath(trail(pts), Color(t.trail), style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for (s in editor.scribbles) {
        if (s.points.size < 2) continue
        val path = trail(s.points.map { screen(it.x, it.y) })
        for ((width, alpha) in listOf(12f to 0.15f, 7f to 0.3f, 3.5f to 1f)) {
            drawPath(path, Color(t.scribble), alpha * s.opacity, Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The field floated over the shape whose text is being written, styled like the text it becomes. */
@Composable
private fun TextEditor(ctl: BoardController, density: Float) {
    val editor = ctl.editor
    val ed = editor.editing ?: return
    val s = editor.doc.shape(ed.id) ?: return
    val z = editor.camera.z
    val p = s.props
    val layout = when {
        s.type == "note" -> editor.shapes.noteLayout(s)
        ed.label -> editor.shapes.labelLayout(s) ?: editor.shapes.textLayout(s.copy(props = p.copy(size = p.labelSize ?: "s", scale = p.labelScale, text = "")))
        else -> editor.shapes.textLayout(s)
    }
    val scale = if (s.type == "note") p.scale ?: 1.0 else 1.0
    val x: Double
    val y: Double
    val w: Double
    val h: Double
    var align = TextAlign.Center
    when {
        s.type == "note" -> {
            x = s.x + BoardShapes.NOTE_PAD * scale
            y = s.y + max(BoardShapes.NOTE_PAD, layout.h / 2 - layout.textHeight / 2) * scale
            w = (BoardShapes.NOTE_W - BoardShapes.NOTE_PAD * 2) * scale
            h = layout.textHeight * scale
        }
        ed.label -> {
            x = s.x + 8
            y = s.y + max(8.0, (p.h ?: 1.0) / 2 - max(layout.textHeight, layout.lineHeight) / 2)
            w = (p.w ?: 1.0) - 16
            h = max(layout.textHeight, layout.lineHeight)
        }
        else -> {
            x = s.x
            y = s.y
            w = max(layout.w + 4, 40.0)
            h = layout.h + 4
            align = when (p.align) { "middle" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start }
        }
    }
    val at = editor.pageToScreen(x, y)
    val d = LocalDensity.current
    val focus = remember(ed.id) { FocusRequester() }
    LaunchedEffect(ed.id) { runCatching { focus.requestFocus() } }
    val color = Color(if (s.type == "note") editor.theme.noteText else editor.theme.swatch(p.color).stroke)
    val style = with(d) {
        TextStyle(
            color = color, textAlign = align, fontFamily = boardFont(layout.font), fontWeight = FontWeight.Medium,
            fontSize = (layout.fontSize * scale * z).toFloat().dp.toSp(), lineHeight = (layout.lineHeight * scale * z).toFloat().dp.toSp(),
        )
    }
    BasicTextField(
        value = (if (ed.label) p.label else p.text) ?: "",
        onValueChange = { editor.setEditingText(it) },
        textStyle = style,
        cursorBrush = SolidColor(color),
        modifier = Modifier
            .offset { IntOffset((at.x * density).roundToInt(), (at.y * density).roundToInt()) }
            .width((w * z).toFloat().dp).height((h * z).toFloat().dp)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                val done = e.type == KeyEventType.KeyDown && (e.key == Key.Escape || (e.key == Key.Enter && (e.isCtrlPressed || e.isMetaPressed)))
                if (done) editor.commitText()
                done
            }
            .testTag("canvas_board_text"),
    )
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.size(40.dp).clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f) else Color.Transparent),
    ) { Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun Pill(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), tonalElevation = 3.dp, shadowElevation = 6.dp) { content() }
}

/** The floating chrome: actions (undo, redo, duplicate, delete), the open popover, and the tool dock with styles and the board menu. */
@Composable
private fun BoardDock(ctl: BoardController, host: BoardHost, modifier: Modifier) {
    val editor = ctl.editor
    ctl.revision
    var popover by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val selected = editor.selection.isNotEmpty()
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (popover == "geo") Pill {
            val kinds = editor.selectedGeoKinds()
            val current = if (kinds.isEmpty()) editor.geoKind else kinds.singleOrNull()
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (g in BoardPalette.GEO_IDS) FilterChip(
                    selected = current == g, label = { Text(g) }, modifier = Modifier.testTag("board_geo_$g"),
                    onClick = {
                        // with geo shapes selected the kinds re-kind them, and the tool (so the selection) stays
                        if (kinds.isNotEmpty()) editor.setSelectedGeoKind(g) else { editor.setGeoKind(g); editor.setTool("geo") }
                        popover = null
                    },
                )
            }
        }
        if (popover == "styles") Pill { Styles(editor) }
        Pill {
            Row {
                ToolButton(Icons.AutoMirrored.Filled.Undo, "Undo", enabled = editor.doc.canUndo) { editor.doc.undo() }
                ToolButton(Icons.AutoMirrored.Filled.Redo, "Redo", enabled = editor.doc.canRedo) { editor.doc.redo() }
                ToolButton(Icons.Filled.ContentCopy, "Duplicate", enabled = selected) { editor.duplicateSelection() }
                ToolButton(Icons.Filled.Delete, "Delete", enabled = selected) { editor.deleteSelection() }
            }
        }
        Pill {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                for ((tool, icon, label) in TOOL_BUTTONS) ToolButton(icon, label, selected = editor.tool == tool) {
                    if (tool == "geo") {
                        if (editor.selectedGeoKinds().isEmpty()) editor.setTool("geo")
                        popover = if (popover == "geo") null else "geo"
                    } else { popover = null; editor.setTool(tool) }
                }
                ToolButton(Icons.Filled.Image, "Insert image") { popover = null; host.pickImages() }
                ToolButton(Icons.Filled.Palette, "Color and style", selected = popover == "styles") { popover = if (popover == "styles") null else "styles" }
                Box {
                    ToolButton(Icons.Filled.MoreVert, "Board menu", selected = menu) { popover = null; menu = true }
                    BoardMenu(ctl, host, menu) { menu = false }
                }
            }
        }
    }
}

@Composable
private fun Styles(editor: BoardEditor) {
    val cur = editor.currentStyles()
    Column(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in BoardPalette.COLORS) Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color(editor.theme.swatch(c).stroke))
                    .border(if (cur.color == c) 3.dp else 1.dp, if (cur.color == c) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable { editor.setStyle("color", c) }.testTag("board_color_$c"),
            )
        }
        for ((key, ids, current) in listOf(Triple("size", BoardPalette.SIZE_IDS, cur.size), Triple("dash", BoardPalette.DASH_IDS, cur.dash), Triple("fill", BoardPalette.FILL_IDS, cur.fill))) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (id in ids) {
                    val label = if (key == "size") id.uppercase() else if (id == "draw") "hand-drawn" else if (key == "fill") "fill: $id" else id
                    FilterChip(selected = current == id, onClick = { editor.setStyle(key, id) }, label = { Text(label) })
                }
            }
        }
    }
}

@Composable
private fun BoardMenu(ctl: BoardController, host: BoardHost, open: Boolean, close: () -> Unit) {
    val editor = ctl.editor
    var grids by remember { mutableStateOf(false) }
    val selected = editor.selection.isNotEmpty()
    fun export(background: Boolean, ids: Set<String>?) {
        val png = ctl.renderer.export(editor, background, ids) ?: run { ctl.message = "There is nothing to export."; return }
        host.savePng(ExportNames.png(Clock.System.now().epochSeconds), png)
    }
    @Composable
    fun item(label: String, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, onClick = { close(); action() })
    DropdownMenu(expanded = open, onDismissRequest = { grids = false; close() }) {
        if (grids) {
            BoardPalette.GRID_IDS.forEachIndexed { i, id ->
                item(BoardPalette.GRID_LABELS[i] + if (editor.grid == id) "  *" else "") { editor.setGrid(id); grids = false }
            }
        } else {
            item("Export as PNG") { export(true, null) }
            item("Export transparent") { export(false, null) }
            if (selected) item("Export selection") { export(true, editor.selection) }
            item(if (selected) "Copy selection as image" else "Copy as image") {
                ctl.renderer.export(editor, true, editor.selection.takeIf { selected })?.let { host.copyPng(it) }
            }
            HorizontalDivider()
            if (selected) item("Delete selection") { editor.deleteSelection() }
            item("Zoom to fit") { editor.fitContent() }
            item("Clear board") { editor.clearBoard() }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Grid: " + BoardPalette.GRID_LABELS[BoardPalette.GRID_IDS.indexOf(editor.grid)]) }, onClick = { grids = true })
            item(if (editor.theme.id == "dark") "Light theme" else "Dark theme") { editor.setTheme(if (editor.theme.id == "dark") "light" else "dark") }
        }
    }
}
