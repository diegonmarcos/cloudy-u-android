package com.termux.terminal

// terminal-emulator (Apache 2.0, see ac_cloud-termux/LICENSE.md), one copy for both terminals and for wasm (#2490).

/** A client which receives callbacks from events triggered by feeding input to a [TerminalEmulator]. */
abstract class TerminalOutput {

    /** Write a string using the UTF-8 encoding to the terminal client. */
    fun write(data: String?) {
        if (data == null) return
        val bytes = data.encodeToByteArray()
        write(bytes, 0, bytes.size)
    }

    /** Write bytes to the terminal client. */
    abstract fun write(data: ByteArray, offset: Int, count: Int)

    /** Notify the terminal client that the terminal title has changed. */
    abstract fun titleChanged(oldTitle: String?, newTitle: String?)

    /** Notify the terminal client that text should be copied to clipboard. */
    abstract fun onCopyTextToClipboard(text: String)

    /** Notify the terminal client that text should be pasted from clipboard. */
    abstract fun onPasteTextFromClipboard()

    /** Notify the terminal client that a bell character (ASCII 7, bell, BEL, \a, ^G)) has been received. */
    abstract fun onBell()

    abstract fun onColorsChanged()

    /**
     * Whether a decoded code point is a character (not unassigned, not a surrogate). The common tables only know the Basic Multilingual
     * Plane and the wholly unassigned planes 4 to 13; a host with fuller Unicode data overrides it (the Android TerminalSession does).
     */
    open fun isAssigned(codePoint: Int): Boolean {
        if (codePoint > 0xFFFF) return codePoint !in 0x40000..0xDFFFF
        val category = codePoint.toChar().category
        return category != CharCategory.UNASSIGNED && category != CharCategory.SURROGATE
    }
}
