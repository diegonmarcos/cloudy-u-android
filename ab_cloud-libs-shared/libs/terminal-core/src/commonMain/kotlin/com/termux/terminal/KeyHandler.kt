package com.termux.terminal

// terminal-emulator (Apache 2.0, see ac_cloud-termux/LICENSE.md), one copy for both terminals and for wasm (#2357). No kotlin.jvm annotation: the web
// builds compile this directory as wasmJsMain, where they are refused, so Java calls through INSTANCE, Companion and the getters.

/** The bytes a key sends. The KEYCODE_ values are android.view.KeyEvent's, so the Android view passes its own key codes straight in. */
object KeyHandler {

    const val KEYMOD_ALT = Int.MIN_VALUE // 0x80000000
    const val KEYMOD_CTRL = 0x40000000
    const val KEYMOD_SHIFT = 0x20000000
    const val KEYMOD_NUM_LOCK = 0x10000000

    const val KEYCODE_BACK = 4
    const val KEYCODE_DPAD_UP = 19
    const val KEYCODE_DPAD_DOWN = 20
    const val KEYCODE_DPAD_LEFT = 21
    const val KEYCODE_DPAD_RIGHT = 22
    const val KEYCODE_DPAD_CENTER = 23
    const val KEYCODE_TAB = 61
    const val KEYCODE_SPACE = 62
    const val KEYCODE_ENTER = 66
    const val KEYCODE_DEL = 67
    const val KEYCODE_PAGE_UP = 92
    const val KEYCODE_PAGE_DOWN = 93
    const val KEYCODE_ESCAPE = 111
    const val KEYCODE_FORWARD_DEL = 112
    const val KEYCODE_SYSRQ = 120
    const val KEYCODE_BREAK = 121
    const val KEYCODE_MOVE_HOME = 122
    const val KEYCODE_MOVE_END = 123
    const val KEYCODE_INSERT = 124
    const val KEYCODE_F1 = 131
    const val KEYCODE_F2 = 132
    const val KEYCODE_F3 = 133
    const val KEYCODE_F4 = 134
    const val KEYCODE_F5 = 135
    const val KEYCODE_F6 = 136
    const val KEYCODE_F7 = 137
    const val KEYCODE_F8 = 138
    const val KEYCODE_F9 = 139
    const val KEYCODE_F10 = 140
    const val KEYCODE_F11 = 141
    const val KEYCODE_F12 = 142
    const val KEYCODE_NUM_LOCK = 143
    const val KEYCODE_NUMPAD_0 = 144
    const val KEYCODE_NUMPAD_1 = 145
    const val KEYCODE_NUMPAD_2 = 146
    const val KEYCODE_NUMPAD_3 = 147
    const val KEYCODE_NUMPAD_4 = 148
    const val KEYCODE_NUMPAD_5 = 149
    const val KEYCODE_NUMPAD_6 = 150
    const val KEYCODE_NUMPAD_7 = 151
    const val KEYCODE_NUMPAD_8 = 152
    const val KEYCODE_NUMPAD_9 = 153
    const val KEYCODE_NUMPAD_DIVIDE = 154
    const val KEYCODE_NUMPAD_MULTIPLY = 155
    const val KEYCODE_NUMPAD_SUBTRACT = 156
    const val KEYCODE_NUMPAD_ADD = 157
    const val KEYCODE_NUMPAD_DOT = 158
    const val KEYCODE_NUMPAD_COMMA = 159
    const val KEYCODE_NUMPAD_ENTER = 160
    const val KEYCODE_NUMPAD_EQUALS = 161

    // terminfo: http://pubs.opengroup.org/onlinepubs/7990989799/xcurses/terminfo.html
    // termcap: http://man7.org/linux/man-pages/man5/termcap.5.html
    private val TERMCAP_TO_KEYCODE: Map<String, Int> = mapOf(
        "%i" to (KEYMOD_SHIFT or KEYCODE_DPAD_RIGHT),
        "#2" to (KEYMOD_SHIFT or KEYCODE_MOVE_HOME), // Shifted home
        "#4" to (KEYMOD_SHIFT or KEYCODE_DPAD_LEFT),
        "*7" to (KEYMOD_SHIFT or KEYCODE_MOVE_END), // Shifted end key
        "k1" to KEYCODE_F1,
        "k2" to KEYCODE_F2,
        "k3" to KEYCODE_F3,
        "k4" to KEYCODE_F4,
        "k5" to KEYCODE_F5,
        "k6" to KEYCODE_F6,
        "k7" to KEYCODE_F7,
        "k8" to KEYCODE_F8,
        "k9" to KEYCODE_F9,
        "k;" to KEYCODE_F10,
        "F1" to KEYCODE_F11,
        "F2" to KEYCODE_F12,
        "F3" to (KEYMOD_SHIFT or KEYCODE_F1),
        "F4" to (KEYMOD_SHIFT or KEYCODE_F2),
        "F5" to (KEYMOD_SHIFT or KEYCODE_F3),
        "F6" to (KEYMOD_SHIFT or KEYCODE_F4),
        "F7" to (KEYMOD_SHIFT or KEYCODE_F5),
        "F8" to (KEYMOD_SHIFT or KEYCODE_F6),
        "F9" to (KEYMOD_SHIFT or KEYCODE_F7),
        "FA" to (KEYMOD_SHIFT or KEYCODE_F8),
        "FB" to (KEYMOD_SHIFT or KEYCODE_F9),
        "FC" to (KEYMOD_SHIFT or KEYCODE_F10),
        "FD" to (KEYMOD_SHIFT or KEYCODE_F11),
        "FE" to (KEYMOD_SHIFT or KEYCODE_F12),
        "kb" to KEYCODE_DEL, // backspace key
        "kd" to KEYCODE_DPAD_DOWN, // terminfo=kcud1, down-arrow key
        "kh" to KEYCODE_MOVE_HOME,
        "kl" to KEYCODE_DPAD_LEFT,
        "kr" to KEYCODE_DPAD_RIGHT, // K1=Upper left of keypad:
        "K1" to KEYCODE_MOVE_HOME,
        "K3" to KEYCODE_PAGE_UP,
        "K4" to KEYCODE_MOVE_END,
        "K5" to KEYCODE_PAGE_DOWN,
        "ku" to KEYCODE_DPAD_UP,
        "kB" to (KEYMOD_SHIFT or KEYCODE_TAB), // termcap=kB, terminfo=kcbt: Back-tab
        "kD" to KEYCODE_FORWARD_DEL, // terminfo=kdch1, delete-character key
        "kDN" to (KEYMOD_SHIFT or KEYCODE_DPAD_DOWN), // non-standard shifted arrow down
        "kF" to (KEYMOD_SHIFT or KEYCODE_DPAD_DOWN), // terminfo=kind, scroll-forward key
        "kI" to KEYCODE_INSERT,
        "kN" to KEYCODE_PAGE_UP,
        "kP" to KEYCODE_PAGE_DOWN,
        "kR" to (KEYMOD_SHIFT or KEYCODE_DPAD_UP), // terminfo=kri, scroll-backward key
        "kUP" to (KEYMOD_SHIFT or KEYCODE_DPAD_UP), // non-standard shifted up
        "@7" to KEYCODE_MOVE_END,
        "@8" to KEYCODE_NUMPAD_ENTER,
    )

    fun getCodeFromTermcap(termcap: String, cursorKeysApplication: Boolean, keypadApplication: Boolean): String? {
        var keyCode = TERMCAP_TO_KEYCODE[termcap] ?: return null
        var keyMod = 0
        for (mod in intArrayOf(KEYMOD_SHIFT, KEYMOD_CTRL, KEYMOD_ALT, KEYMOD_NUM_LOCK)) {
            if (keyCode and mod != 0) {
                keyMod = keyMod or mod
                keyCode = keyCode and mod.inv()
            }
        }
        return getCode(keyCode, keyMod, cursorKeysApplication, keypadApplication)
    }

    fun getCode(keyCode: Int, keyMode: Int, cursorApp: Boolean, keypadApplication: Boolean): String? =
        getCode(keyCode, keyMode, cursorApp, keypadApplication, false)

    /** [pageKeyModifiers]: Page Up/Down carry the modifiers (Nix-on-Droid); Cloud Termux sends them bare. */
    fun getCode(keyCode: Int, keyMode: Int, cursorApp: Boolean, keypadApplication: Boolean, pageKeyModifiers: Boolean): String? {
        @Suppress("NAME_SHADOWING")
        var keyMode = keyMode
        val numLockOn = keyMode and KEYMOD_NUM_LOCK != 0
        keyMode = keyMode and KEYMOD_NUM_LOCK.inv()
        when (keyCode) {
            KEYCODE_DPAD_CENTER -> {
                return "\r"
            }

            KEYCODE_DPAD_UP -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOA" else "\u001b[A") else transformForModifiers("\u001b[1", keyMode, 'A')
            }
            KEYCODE_DPAD_DOWN -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOB" else "\u001b[B") else transformForModifiers("\u001b[1", keyMode, 'B')
            }
            KEYCODE_DPAD_RIGHT -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOC" else "\u001b[C") else transformForModifiers("\u001b[1", keyMode, 'C')
            }
            KEYCODE_DPAD_LEFT -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOD" else "\u001b[D") else transformForModifiers("\u001b[1", keyMode, 'D')
            }

            // Note that KEYCODE_HOME is handled by the system and never delivered to applications.
            // On a Logitech k810 keyboard KEYCODE_MOVE_HOME is sent by FN+LeftArrow.
            KEYCODE_MOVE_HOME -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOH" else "\u001b[H") else transformForModifiers("\u001b[1", keyMode, 'H')
            }
            KEYCODE_MOVE_END -> {
                return if (keyMode == 0) (if (cursorApp) "\u001bOF" else "\u001b[F") else transformForModifiers("\u001b[1", keyMode, 'F')
            }

            // An xterm can send function keys F1 to F4 in two modes: vt100 compatible or
            // not. Because Vim may not know what the xterm is sending, both types of keys
            // are recognized. The same happens for the <Home> and <End> keys.
            // normal vt100 ~
            // <F1> t_k1 <Esc>[11~ <xF1> <Esc>OP *<xF1>-xterm*
            // <F2> t_k2 <Esc>[12~ <xF2> <Esc>OQ *<xF2>-xterm*
            // <F3> t_k3 <Esc>[13~ <xF3> <Esc>OR *<xF3>-xterm*
            // <F4> t_k4 <Esc>[14~ <xF4> <Esc>OS *<xF4>-xterm*
            // <Home> t_kh <Esc>[7~ <xHome> <Esc>OH *<xHome>-xterm*
            // <End> t_@7 <Esc>[4~ <xEnd> <Esc>OF *<xEnd>-xterm*
            KEYCODE_F1 -> {
                return if (keyMode == 0) "\u001bOP" else transformForModifiers("\u001b[1", keyMode, 'P')
            }
            KEYCODE_F2 -> {
                return if (keyMode == 0) "\u001bOQ" else transformForModifiers("\u001b[1", keyMode, 'Q')
            }
            KEYCODE_F3 -> {
                return if (keyMode == 0) "\u001bOR" else transformForModifiers("\u001b[1", keyMode, 'R')
            }
            KEYCODE_F4 -> {
                return if (keyMode == 0) "\u001bOS" else transformForModifiers("\u001b[1", keyMode, 'S')
            }
            KEYCODE_F5 -> {
                return transformForModifiers("\u001b[15", keyMode, '~')
            }
            KEYCODE_F6 -> {
                return transformForModifiers("\u001b[17", keyMode, '~')
            }
            KEYCODE_F7 -> {
                return transformForModifiers("\u001b[18", keyMode, '~')
            }
            KEYCODE_F8 -> {
                return transformForModifiers("\u001b[19", keyMode, '~')
            }
            KEYCODE_F9 -> {
                return transformForModifiers("\u001b[20", keyMode, '~')
            }
            KEYCODE_F10 -> {
                return transformForModifiers("\u001b[21", keyMode, '~')
            }
            KEYCODE_F11 -> {
                return transformForModifiers("\u001b[23", keyMode, '~')
            }
            KEYCODE_F12 -> {
                return transformForModifiers("\u001b[24", keyMode, '~')
            }

            KEYCODE_SYSRQ -> {
                return "\u001b[32~" // Sys Request / Print
            }
            // Is this Scroll lock? case Cancel: return "\u001b[33~"
            KEYCODE_BREAK -> {
                return "\u001b[34~" // Pause/Break
            }

            KEYCODE_ESCAPE, KEYCODE_BACK -> {
                return "\u001b"
            }

            KEYCODE_INSERT -> {
                return transformForModifiers("\u001b[2", keyMode, '~')
            }
            KEYCODE_FORWARD_DEL -> {
                return transformForModifiers("\u001b[3", keyMode, '~')
            }

            KEYCODE_PAGE_UP -> {
                return if (pageKeyModifiers) transformForModifiers("\u001b[5", keyMode, '~') else "\u001b[5~"
            }
            KEYCODE_PAGE_DOWN -> {
                return if (pageKeyModifiers) transformForModifiers("\u001b[6", keyMode, '~') else "\u001b[6~"
            }
            KEYCODE_DEL -> {
                val prefix = if (((keyMode and KEYMOD_ALT) == 0)) "" else "\u001b"
                // Just do what xterm and gnome-terminal does:
                return prefix + (if (((keyMode and KEYMOD_CTRL) == 0)) "\u007F" else "\u0008")
            }
            KEYCODE_NUM_LOCK -> {
                if (keypadApplication) {
                    return "\u001bOP"
                } else {
                    return null
                }
            }
            // If ctrl is not down, return null so that it goes through normal input processing (which may e.g. cause a
            // combining accent to be written):
            KEYCODE_SPACE -> {
                return if (((keyMode and KEYMOD_CTRL) == 0)) null else "\u0000"
            }
            // This is back-tab when shifted:
            KEYCODE_TAB -> {
                return if ((keyMode and KEYMOD_SHIFT) == 0) "\t" else "\u001b[Z"
            }
            KEYCODE_ENTER -> {
                return if (((keyMode and KEYMOD_ALT) == 0)) "\r" else "\u001b\r"
            }

            KEYCODE_NUMPAD_ENTER -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'M') else "\n"
            }
            KEYCODE_NUMPAD_MULTIPLY -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'j') else "*"
            }
            KEYCODE_NUMPAD_ADD -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'k') else "+"
            }
            KEYCODE_NUMPAD_COMMA -> {
                return ","
            }
            KEYCODE_NUMPAD_DOT -> {
                if (numLockOn) {
                    return if (keypadApplication) "\u001bOn" else "."
                } else {
                    // DELETE
                    return transformForModifiers("\u001b[3", keyMode, '~')
                }
            }
            KEYCODE_NUMPAD_SUBTRACT -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'm') else "-"
            }
            KEYCODE_NUMPAD_DIVIDE -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'o') else "/"
            }
            KEYCODE_NUMPAD_0 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'p') else "0"
                } else {
                    // INSERT
                    return transformForModifiers("\u001b[2", keyMode, '~')
                }
            }
            KEYCODE_NUMPAD_1 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'q') else "1"
                } else {
                    // END
                    return if (keyMode == 0) (if (cursorApp) "\u001bOF" else "\u001b[F") else transformForModifiers("\u001b[1", keyMode, 'F')
                }
            }
            KEYCODE_NUMPAD_2 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'r') else "2"
                } else {
                    // DOWN
                    return if (keyMode == 0) (if (cursorApp) "\u001bOB" else "\u001b[B") else transformForModifiers("\u001b[1", keyMode, 'B')
                }
            }
            KEYCODE_NUMPAD_3 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 's') else "3"
                } else {
                    // PGDN
                    return "\u001b[6~"
                }
            }
            KEYCODE_NUMPAD_4 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 't') else "4"
                } else {
                    // LEFT
                    return if (keyMode == 0) (if (cursorApp) "\u001bOD" else "\u001b[D") else transformForModifiers("\u001b[1", keyMode, 'D')
                }
            }
            KEYCODE_NUMPAD_5 -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'u') else "5"
            }
            KEYCODE_NUMPAD_6 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'v') else "6"
                } else {
                    // RIGHT
                    return if (keyMode == 0) (if (cursorApp) "\u001bOC" else "\u001b[C") else transformForModifiers("\u001b[1", keyMode, 'C')
                }
            }
            KEYCODE_NUMPAD_7 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'w') else "7"
                } else {
                    // HOME
                    return if (keyMode == 0) (if (cursorApp) "\u001bOH" else "\u001b[H") else transformForModifiers("\u001b[1", keyMode, 'H')
                }
            }
            KEYCODE_NUMPAD_8 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'x') else "8"
                } else {
                    // UP
                    return if (keyMode == 0) (if (cursorApp) "\u001bOA" else "\u001b[A") else transformForModifiers("\u001b[1", keyMode, 'A')
                }
            }
            KEYCODE_NUMPAD_9 -> {
                if (numLockOn) {
                    return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'y') else "9"
                } else {
                    // PGUP
                    return "\u001b[5~"
                }
            }
            KEYCODE_NUMPAD_EQUALS -> {
                return if (keypadApplication) transformForModifiers("\u001bO", keyMode, 'X') else "="
            }
        }

        return null
    }

    private fun transformForModifiers(start: String, keymod: Int, lastChar: Char): String {
        val modifier = when (keymod) {
            KEYMOD_SHIFT -> 2
            KEYMOD_ALT -> 3
            KEYMOD_SHIFT or KEYMOD_ALT -> 4
            KEYMOD_CTRL -> 5
            KEYMOD_SHIFT or KEYMOD_CTRL -> 6
            KEYMOD_ALT or KEYMOD_CTRL -> 7
            KEYMOD_SHIFT or KEYMOD_ALT or KEYMOD_CTRL -> 8
            else -> return start + lastChar
        }
        return "$start;$modifier$lastChar"
    }
}
