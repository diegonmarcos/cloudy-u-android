package com.termux.terminal

import kotlin.test.Test
import kotlin.test.assertEquals

class TerminalColorsTest {

    @Test fun testParseColor() {
        assertEquals(0xFF0000FA.toInt(), TerminalColors.parse("#0000FA"))
        assertEquals(0xFF000000.toInt(), TerminalColors.parse("#000000"))
        assertEquals(0xFF000000.toInt(), TerminalColors.parse("#000"))
        assertEquals(0xFF000000.toInt(), TerminalColors.parse("#000000000"))
        assertEquals(0xFF53186f.toInt(), TerminalColors.parse("#53186f"))

        assertEquals(0xFFFF00FF.toInt(), TerminalColors.parse("rgb:F/0/F"))
        assertEquals(0xFF0000FA.toInt(), TerminalColors.parse("rgb:00/00/FA"))
        assertEquals(0xFF53186f.toInt(), TerminalColors.parse("rgb:53/18/6f"))

        assertEquals(0, TerminalColors.parse("invalid_0000FA"))
        assertEquals(0, TerminalColors.parse("#3456"))
    }

    // the theme file, and the cursor colour chosen from the background when the theme names none
    @Test fun testColorSchemeUpdate() {
        val scheme = TerminalColorScheme()
        scheme.updateWith(mapOf("background" to "#ffffff", "color1" to "#010203"))
        assertEquals(0xff010203.toInt(), scheme.mDefaultColors[1])
        assertEquals(0xff000000.toInt(), scheme.mDefaultColors[TextStyle.COLOR_INDEX_CURSOR])
    }
}
