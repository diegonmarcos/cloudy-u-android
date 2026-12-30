// #2490 the terminal drawn in Compose from the shared screen buffer (colours, attributes, cursor, scrollback), the sessions drawer and the
// extra keys row. The host gives the keyboard (its text goes to TerminalTabs.input) and a monospace font.
package com.diegonmarcos.fleet.terminalpages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.termux.terminal.SessionRow
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.WcWidth
import com.termux.terminal.TextStyle as CellStyle

private fun argb(value: Int) = Color(value or 0xff000000.toInt())

/** The extra keys of the APK's toolbar, as what each sends. */
private val EXTRA_KEYS = listOf(
    "ESC" to "\u001b", "TAB" to "\t", "CTRL-C" to "\u0003", "CTRL-D" to "\u0004", "CTRL-L" to "\u000c",
    "HOME" to "\u001b[H", "END" to "\u001b[F", "↑" to "\u001b[A", "↓" to "\u001b[B", "←" to "\u001b[D", "→" to "\u001b[C",
    "-" to "-", "/" to "/", "|" to "|",
)

/** [word] answers the app's string names; [keyboard] shows or hides the on-screen keyboard. */
@Composable
fun TerminalScreen(tabs: TerminalTabs, font: FontFamily, word: (String) -> String, keyboard: () -> Unit, settings: () -> Unit) {
    var drawer by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TerminalTab?>(null) }
    LaunchedEffect(Unit) { if (tabs.tabs.isEmpty()) tabs.add() }
    if (tabs.tabs.isEmpty()) return
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Cells(tabs, font, Modifier.fillMaxSize())
            if (drawer) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { drawer = false })
                SessionDrawer(tabs, word, { drawer = false }, { renaming = it }, keyboard, settings)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            TextButton({ drawer = !drawer }) { Text("SESSIONS") }
            EXTRA_KEYS.forEach { (label, send) -> TextButton({ tabs.input(send) }) { Text(label, fontFamily = font) } }
        }
    }
    renaming?.let { tab ->
        var name by remember(tab) { mutableStateOf(tab.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(word("title_rename_session")) },
            text = { TextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ tab.name = name; renaming = null }) { Text(word("action_rename_session_confirm")) } },
        )
    }
}

/** The APK's left drawer: settings, the sessions (tap to switch, long press to rename), keyboard, new session. */
@Composable
private fun SessionDrawer(tabs: TerminalTabs, word: (String) -> String, close: () -> Unit, rename: (TerminalTab) -> Unit, keyboard: () -> Unit, settings: () -> Unit) {
    Surface(Modifier.width(240.dp).fillMaxHeight()) {
        Column {
            TextButton({ close(); settings() }) { Text(word("action_open_settings")) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(tabs.tabs.toList()) { tab ->
                    tabs.revision   // titles and state follow the shells
                    val row = SessionRow(tabs.tabs.indexOf(tab) + 1, tab.name, tab.session.title, tab.session.running, tab.session.exitStatus)
                    Text(
                        row.text,
                        Modifier.fillMaxWidth()
                            .background(if (tab === tabs.tab) Color(0x33FFFFFF) else Color.Transparent)
                            .combinedClickable(onClick = { tabs.current = tabs.tabs.indexOf(tab); close() }, onLongClick = { rename(tab) })
                            .padding(12.dp),
                        color = if (row.failed) Color.Red else Color.Unspecified,
                        fontWeight = FontWeight.Bold,
                        textDecoration = if (row.running) null else TextDecoration.LineThrough,
                    )
                }
            }
            Row(Modifier.fillMaxWidth()) {
                TextButton({ close(); keyboard() }, Modifier.weight(1f)) { Text(word("action_toggle_soft_keyboard")) }
                TextButton({ tabs.add(); close() }, Modifier.weight(1f)) { Text(word("action_new_session")) }
            }
        }
    }
}

private data class Glyph(val text: String, val bold: Boolean, val italic: Boolean)

@Composable
private fun Cells(tabs: TerminalTabs, font: FontFamily, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = remember(font) { TextStyle(fontFamily = font, fontSize = 13.sp) }
    val cell = remember(style) { measurer.measure("M", style).size }
    val glyphs = remember(style) { HashMap<Glyph, TextLayoutResult>() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // rows scrolled back into the transcript, and the drag not yet a whole row
    var back by remember(tabs.current) { mutableStateOf(0) }
    var rest by remember { mutableStateOf(0f) }
    val scroll = rememberScrollableState { delta ->
        rest += delta
        val rows = (rest / cell.height).toInt()
        if (rows != 0) {
            rest -= rows * cell.height
            back = (back + rows).coerceIn(0, tabs.tab.emulator.getScreen().getActiveTranscriptRows())
        }
        delta
    }
    val tab = tabs.tab
    LaunchedEffect(tab, size, cell) {
        if (size.width > 0 && size.height > 0) {
            tab.resize((size.width / cell.width).coerceAtLeast(2), (size.height / cell.height).coerceAtLeast(2), cell.width, cell.height)
        }
    }
    Canvas(modifier.clipToBounds().onSizeChanged { size = it }.scrollable(scroll, Orientation.Vertical)) {
        tabs.revision
        val emulator: TerminalEmulator = tab.emulator
        val screen = emulator.getScreen()
        val palette = emulator.mColors.mCurrentColors
        val reverse = emulator.isReverseVideo()
        val top = -back.coerceAtMost(screen.getActiveTranscriptRows())
        val width = cell.width.toFloat()
        val height = cell.height.toFloat()
        drawRect(argb(palette[if (reverse) CellStyle.COLOR_INDEX_FOREGROUND else CellStyle.COLOR_INDEX_BACKGROUND]))
        for (y in 0 until emulator.mRows) {
            val external = top + y
            val row = screen.allocateFullLineIfNecessary(screen.externalToInternalRow(external))
            val chars = row.mText
            val used = row.getSpaceUsed()
            var at = 0
            var column = 0
            while (column < emulator.mColumns && at < used) {
                val from = at
                var code = chars[at++].code
                if (chars[from].isHighSurrogate() && at < used) code = 0x10000 + ((code - 0xD800) shl 10) + (chars[at++].code - 0xDC00)
                val cells = WcWidth.width(code).coerceAtLeast(1)
                while (at < used && !chars[at].isHighSurrogate() && WcWidth.width(chars[at].code) <= 0) at++   // combining marks
                val packed = row.mStyle[column]
                val effect = CellStyle.decodeEffect(packed)
                var fore = CellStyle.decodeForeColor(packed)
                var backColor = CellStyle.decodeBackColor(packed)
                val bold = effect and (CellStyle.CHARACTER_ATTRIBUTE_BOLD or CellStyle.CHARACTER_ATTRIBUTE_BLINK) != 0
                if (fore and 0xff000000.toInt() != 0xff000000.toInt()) fore = palette[if (bold && fore in 0..7) fore + 8 else fore]
                if (backColor and 0xff000000.toInt() != 0xff000000.toInt()) backColor = palette[backColor]
                val cursor = back == 0 && y == emulator.getCursorRow() && column == emulator.getCursorCol() && emulator.isCursorEnabled()
                var inverse = reverse != (effect and CellStyle.CHARACTER_ATTRIBUTE_INVERSE != 0)
                if (cursor) inverse = !inverse
                if (inverse) { val swap = fore; fore = backColor; backColor = swap }
                val origin = Offset(column * width, y * height)
                if (backColor != palette[CellStyle.COLOR_INDEX_BACKGROUND] || cursor) drawRect(argb(backColor), origin, Size(width * cells, height))
                var ink = argb(fore)
                if (effect and CellStyle.CHARACTER_ATTRIBUTE_DIM != 0) ink = ink.copy(alpha = 0.66f)
                val text = chars.concatToString(from, at)
                if (text != " " && effect and CellStyle.CHARACTER_ATTRIBUTE_INVISIBLE == 0) {
                    val glyph = Glyph(text, bold, effect and CellStyle.CHARACTER_ATTRIBUTE_ITALIC != 0)
                    val layout = glyphs.getOrPut(glyph) {
                        measurer.measure(text, style.copy(fontWeight = if (glyph.bold) FontWeight.Bold else null, fontStyle = if (glyph.italic) FontStyle.Italic else null))
                    }
                    drawText(layout, ink, origin)
                }
                if (effect and CellStyle.CHARACTER_ATTRIBUTE_UNDERLINE != 0) drawRect(ink, origin + Offset(0f, height - 2f), Size(width * cells, 1f))
                if (effect and CellStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH != 0) drawRect(ink, origin + Offset(0f, height / 2f), Size(width * cells, 1f))
                column += cells
            }
        }
    }
}
