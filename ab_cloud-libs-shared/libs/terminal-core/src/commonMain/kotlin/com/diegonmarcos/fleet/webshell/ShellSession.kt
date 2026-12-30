// #2490 one terminal session over [Shell]: the line discipline a PTY would give (echo, editing, history, completion, Ctrl keys) between
// what the keyboard sends and what the terminal emulator shows.
package com.diegonmarcos.fleet.webshell

private const val ESC = '\u001b'

/** [screen] takes what the emulator shows; [columns] is its width now. */
class ShellSession(private val shell: Shell, private val screen: (String) -> Unit, private val columns: () -> Int) {
    private val line = StringBuilder()
    private var cursor = 0
    private val history = ArrayList<String>()
    private var recalled = 0
    /** Terminal rows between the prompt's first row and the cursor, as last drawn. */
    private var cursorRow = 0

    val running: Boolean get() = !shell.exited

    val title: String get() = shell.cwd

    val exitStatus: Int get() = shell.status

    fun start() = draw()

    private fun prompt(): String {
        val home = shell.env["HOME"].orEmpty()
        val at = if (home.isNotEmpty() && (shell.cwd == home || shell.cwd.startsWith("$home/"))) "~" + shell.cwd.removePrefix(home) else shell.cwd
        return "$at $ "
    }

    private fun draw() {
        val width = columns().coerceAtLeast(1)
        val prompt = prompt()
        val out = StringBuilder()
        if (cursorRow > 0) out.append("$ESC[${cursorRow}A")
        out.append('\r').append("$ESC[J").append(prompt).append(line)
        val end = prompt.length + line.length
        if (end % width == 0) out.append("\r\n")
        val target = prompt.length + cursor
        val up = end / width - target / width
        if (up > 0) out.append("$ESC[${up}A")
        out.append('\r')
        if (target % width > 0) out.append("$ESC[${target % width}C")
        cursorRow = target / width
        screen(out.toString())
    }

    /** Leaves the line being edited behind: the cursor goes below it. */
    private fun leaveLine(mark: String) {
        cursor = line.length
        draw()
        screen("$mark\r\n")
        line.clear()
        cursor = 0
        cursorRow = 0
        recalled = history.size
    }

    private fun enter() {
        val typed = line.toString()
        leaveLine("")
        if (typed.isNotBlank() && history.lastOrNull() != typed) history.add(typed)
        recalled = history.size
        var atStart = true
        shell.execute(typed) { bytes ->
            if (bytes.isNotEmpty()) {
                val text = bytes.decodeToString().replace("\r\n", "\n")
                atStart = text.endsWith("\n")
                screen(text.replace("\n", "\r\n"))
            }
        }
        if (!atStart) screen("\r\n")
        if (shell.exited) screen("[Process completed (code ${shell.status})]\r\n") else draw()
    }

    private fun recall(step: Int) {
        val at = (recalled + step).coerceIn(0, history.size)
        if (at == recalled) return
        recalled = at
        line.clear()
        line.append(history.getOrElse(at) { "" })
        cursor = line.length
    }

    private fun complete() {
        val start = line.substring(0, cursor).lastIndexOfAny(charArrayOf(' ', '|', ';', '&', '>', '<')) + 1
        val word = line.substring(start, cursor)
        val command = line.substring(0, start).trimEnd().let { it.isEmpty() || it.last() in "|;&" }
        val found = if (command && '/' !in word) {
            shell.commandNames().filter { it.startsWith(word) }.map { "$it " }
        } else {
            shell.fileCompletions(word)
        }
        if (found.isEmpty()) return
        var common = found.first()
        for (f in found) common = common.commonPrefixWith(f)
        if (common.length > word.length) {
            line.insert(cursor, common.substring(word.length))
            cursor += common.length - word.length
        } else if (found.size > 1) {
            val listing = found.joinToString("  ") { it.trimEnd() }
            val at = cursor
            cursor = line.length
            draw()
            screen("\r\n$listing\r\n")
            cursorRow = 0
            cursor = at
        }
    }

    /** What the keyboard sends: text, control characters and the terminal's escape sequences. */
    fun input(data: String) {
        var i = 0
        while (i < data.length && running) {
            val c = data[i]
            if (c == ESC) {
                var j = i + 1
                if (data.getOrNull(j) == '[' || data.getOrNull(j) == 'O') {
                    j++
                    while (j < data.length && data[j] !in '@'..'~') j++
                    key(data.substring(i + 2, (j + 1).coerceAtMost(data.length)))
                }
                i = j + 1
                continue
            }
            i++
            when (c) {
                '\r', '\n' -> { enter(); continue }
                '\u007f', '\b' -> if (cursor > 0) line.deleteAt(--cursor)
                '\t' -> complete()
                '\u0001' -> cursor = 0
                '\u0005' -> cursor = line.length
                '\u0015' -> { line.deleteRange(0, cursor); cursor = 0 }
                '\u000b' -> line.deleteRange(cursor, line.length)
                '\u0017' -> {
                    var from = cursor
                    while (from > 0 && line[from - 1] == ' ') from--
                    while (from > 0 && line[from - 1] != ' ') from--
                    line.deleteRange(from, cursor)
                    cursor = from
                }
                '\u000c' -> { screen("$ESC[H$ESC[2J"); cursorRow = 0 }
                '\u0003' -> leaveLine("^C")
                '\u0004' -> if (line.isEmpty()) { line.append("exit"); cursor = line.length; enter(); continue }
                else -> if (c >= ' ') line.insert(cursor++, c)
            }
            draw()
        }
    }

    private fun key(sequence: String) {
        when (sequence) {
            "A" -> recall(-1)
            "B" -> recall(1)
            "C" -> if (cursor < line.length) cursor++
            "D" -> if (cursor > 0) cursor--
            "H", "1~" -> cursor = 0
            "F", "4~" -> cursor = line.length
            "3~" -> if (cursor < line.length) line.deleteAt(cursor)
            else -> return
        }
        draw()
    }
}
