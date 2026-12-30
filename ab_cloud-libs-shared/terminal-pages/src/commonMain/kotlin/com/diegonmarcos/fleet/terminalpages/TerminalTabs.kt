// #2490 the web terminals' sessions: each one a screen (the emulator both APKs run) and a shell of its own, as the drawer lists them.
package com.diegonmarcos.fleet.terminalpages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.webshell.Shell
import com.diegonmarcos.fleet.webshell.ShellHost
import com.diegonmarcos.fleet.webshell.ShellSession
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalEmulatorClient
import com.termux.terminal.TerminalOutput

private const val TRANSCRIPT_ROWS = 2000

class TerminalTab(host: ShellHost, unavailable: Map<String, String>, private val changed: () -> Unit) {
    var name by mutableStateOf("")

    private val output = object : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) {}
        override fun titleChanged(oldTitle: String?, newTitle: String?) {}
        override fun onCopyTextToClipboard(text: String) {}
        override fun onPasteTextFromClipboard() {}
        override fun onBell() {}
        override fun onColorsChanged() {}
    }

    private val client = object : TerminalEmulatorClient {
        override fun onTerminalCursorStateChange(state: Boolean) {}
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String?, message: String?) {}
        override fun logWarn(tag: String?, message: String?) {}
    }

    val emulator = TerminalEmulator(output, 80, 24, 8, 16, TRANSCRIPT_ROWS, client)

    val session = ShellSession(Shell(host, unavailable), ::show, { emulator.mColumns })

    private fun show(text: String) {
        val bytes = text.encodeToByteArray()
        emulator.append(bytes, bytes.size)
        changed()
    }

    fun resize(columns: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
        if (columns == emulator.mColumns && rows == emulator.mRows) return
        emulator.resize(columns, rows, cellWidth, cellHeight)
        changed()
    }
}

class TerminalTabs(private val host: ShellHost, private val unavailable: Map<String, String>) {
    val tabs = mutableStateListOf<TerminalTab>()
    var current by mutableStateOf(0)
    /** Grows whenever a screen changed: what the drawing reads. */
    var revision by mutableStateOf(0)
        private set
    var onChanged: (TerminalTab) -> Unit = {}

    val tab: TerminalTab get() = tabs[current]

    fun add() {
        lateinit var added: TerminalTab
        added = TerminalTab(host, unavailable) { revision++; onChanged(added) }
        tabs.add(added)
        current = tabs.lastIndex
        added.session.start()
    }

    fun input(data: String) {
        val on = tab
        if (on.session.running) {
            on.session.input(data)
            revision++
        } else if (data.contains('\r')) {
            // as the APK: Enter on a finished session closes it
            tabs.removeAt(current)
            current = current.coerceAtMost(tabs.lastIndex).coerceAtLeast(0)
            if (tabs.isEmpty()) add() else revision++
        }
    }
}
