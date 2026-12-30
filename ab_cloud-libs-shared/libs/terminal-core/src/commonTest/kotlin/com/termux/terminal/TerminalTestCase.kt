package com.termux.terminal

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

// The upstream terminal-emulator tests (Apache 2.0, see ac_cloud-termux/LICENSE.md), ported to kotlin.test so they run on the JVM and on wasm.
// The message-first assertions keep the upstream (JUnit) argument order.
abstract class TerminalTestCase {

    class MockTerminalOutput : TerminalOutput() {
        private val bytes = ArrayList<Byte>()
        val titleChanges = ArrayList<ChangedTitle>()
        val clipboardPuts = ArrayList<String>()
        var bellsRung = 0
        var colorsChanged = 0

        override fun write(data: ByteArray, offset: Int, count: Int) {
            for (i in offset until offset + count) bytes.add(data[i])
        }

        fun getOutputAndClear(): String {
            val result = bytes.toByteArray().decodeToString()
            bytes.clear()
            return result
        }

        override fun titleChanged(oldTitle: String?, newTitle: String?) {
            titleChanges.add(ChangedTitle(oldTitle, newTitle))
        }

        override fun onCopyTextToClipboard(text: String) {
            clipboardPuts.add(text)
        }

        override fun onPasteTextFromClipboard() {}

        override fun onBell() {
            bellsRung++
        }

        override fun onColorsChanged() {
            colorsChanged++
        }
    }

    data class ChangedTitle(val oldTitle: String?, val newTitle: String?)

    class EffectLine(val styles: IntArray)

    lateinit var mTerminal: TerminalEmulator
    var mOutput = MockTerminalOutput()

    fun assertEquals(message: String, expected: Any?, actual: Any?) = kotlin.test.assertEquals(expected, actual, message)

    fun assertTrue(message: String, condition: Boolean) = kotlin.test.assertTrue(condition, message)

    fun assertFalse(message: String, condition: Boolean) = kotlin.test.assertFalse(condition, message)

    fun enterString(s: String): TerminalTestCase {
        val bytes = s.encodeToByteArray()
        mTerminal.append(bytes, bytes.size)
        assertInvariants()
        return this
    }

    fun assertEnteringStringGivesResponse(input: String, expectedResponse: String) {
        enterString(input)
        assertEquals(expectedResponse, mOutput.getOutputAndClear())
    }

    fun withTerminalSized(columns: Int, rows: Int): TerminalTestCase {
        // The tests aren't currently using the client, so a null client will suffice
        mTerminal = TerminalEmulator(mOutput, columns, rows, INITIAL_CELL_WIDTH_PIXELS, INITIAL_CELL_HEIGHT_PIXELS, rows * 2, null)
        return this
    }

    fun assertHistoryStartsWith(vararg rows: String) {
        val history = mTerminal.getScreen().getActiveTranscriptRows()
        assertTrue("About to check ${rows.size} lines, but only $history in history", history >= rows.size)
        for (i in rows.indices) assertLineIs(-i - 1, rows[i])
    }

    fun assertInvariants(): TerminalTestCase {
        val screen = mTerminal.getScreen()
        val lines = screen.mLines

        // TerminalRow does not override equals, so the set holds identities. Messages are built only on failure: this runs after every input, over up
        // to 2000 history rows, and a slow test makes the headless browser's test runner drop the connection.
        val seen = HashSet<TerminalRow>()
        for (i in lines.indices) {
            val line = lines[i] ?: continue
            if (!seen.add(line)) fail("Line exists at multiple places: $i")
            val text = line.mText
            val usedChars = line.getSpaceUsed()
            var currentColumn = 0
            var j = 0
            while (j < usedChars) {
                val c = text[j]
                val codePoint: Int
                if (c.isHighSurrogate()) {
                    val lowSurrogate = text[++j]
                    if (!lowSurrogate.isLowSurrogate()) fail("High surrogate without following low surrogate")
                    codePoint = 0x10000 + ((c.code - 0xD800) shl 10) + (lowSurrogate.code - 0xDC00)
                } else {
                    if (c.isLowSurrogate()) fail("Low surrogate without preceding high surrogate")
                    codePoint = c.code
                }
                if (!mOutput.isAssigned(codePoint)) fail("Screen should never contain unassigned characters")
                val width = WcWidth.width(codePoint)
                if (currentColumn == 0 && width < 0) fail("The first column should not start with combining character")
                if (width > 0) currentColumn += width
                j++
            }
            if (screen.mColumns != currentColumn)
                fail("Line whose width does not match screens: $currentColumn, not ${screen.mColumns}. line=" + text.concatToString(0, usedChars))
        }

        assertEquals("The alt buffer should have have no history", mTerminal.mAltBuffer.mTotalRows, mTerminal.mAltBuffer.mScreenRows)
        if (mTerminal.isAlternateBufferActive())
            assertEquals("The alt buffer should be the same size as the screen", mTerminal.mRows, mTerminal.mAltBuffer.mTotalRows)
        return this
    }

    fun assertLineIs(line: Int, expected: String) {
        val l = mTerminal.getScreen().allocateFullLineIfNecessary(mTerminal.getScreen().externalToInternalRow(line))
        val chars = l.mText
        val textLen = l.getSpaceUsed()
        val was = chars.concatToString(0, textLen)
        if (textLen != expected.length) fail("Expected '$expected' (len=${expected.length}), was='$was' (len=$textLen)")
        for (i in 0 until textLen)
            if (expected[i] != chars[i]) fail("Expected '$expected', was='$was' - first different at index=$i")
    }

    fun assertLinesAre(vararg lines: String): TerminalTestCase {
        assertEquals(lines.size, mTerminal.getScreen().mScreenRows)
        for (i in lines.indices)
            try {
                assertLineIs(i, lines[i])
            } catch (e: AssertionError) {
                throw AssertionError("Line: $i - ${e.message}")
            }
        return this
    }

    fun resize(cols: Int, rows: Int): TerminalTestCase {
        mTerminal.resize(cols, rows, INITIAL_CELL_WIDTH_PIXELS, INITIAL_CELL_HEIGHT_PIXELS)
        assertInvariants()
        return this
    }

    fun assertLineWraps(vararg lines: Boolean): TerminalTestCase {
        for (i in lines.indices)
            assertEquals("line=$i", lines[i], mTerminal.getScreen().mLines[mTerminal.getScreen().externalToInternalRow(i)]!!.mLineWrap)
        return this
    }

    fun assertLineStartsWith(line: Int, vararg codePoints: Int): TerminalTestCase {
        val chars = mTerminal.getScreen().mLines[mTerminal.getScreen().externalToInternalRow(line)]!!.mText
        var charIndex = 0
        for (i in codePoints.indices) {
            var lineCodePoint = chars[charIndex++].code
            if (lineCodePoint.toChar().isHighSurrogate())
                lineCodePoint = 0x10000 + ((lineCodePoint - 0xD800) shl 10) + (chars[charIndex++].code - 0xDC00)
            assertEquals("Differing a code point index=$i", codePoints[i], lineCodePoint)
        }
        return this
    }

    fun placeCursorAndAssert(row: Int, col: Int): TerminalTestCase {
        // +1 due to escape sequence being one based.
        enterString("\u001b[" + (row + 1) + ";" + (col + 1) + "H")
        assertCursorAt(row, col)
        return this
    }

    fun assertCursorAt(row: Int, col: Int): TerminalTestCase {
        val actualRow = mTerminal.getCursorRow()
        val actualCol = mTerminal.getCursorCol()
        if (!(row == actualRow && col == actualCol)) fail("Expected cursor at (row,col)=($row, $col) but was ($actualRow, $actualCol)")
        return this
    }

    /** For testing only. Encoded style according to [TextStyle]. */
    fun getStyleAt(externalRow: Int, column: Int): Long = mTerminal.getScreen().getStyleAt(externalRow, column)

    fun effectLine(vararg bits: Int): EffectLine = EffectLine(bits)

    fun assertEffectAttributesSet(vararg lines: EffectLine): TerminalTestCase {
        assertEquals(lines.size, mTerminal.getScreen().mScreenRows)
        for (i in lines.indices) {
            val line = lines[i].styles
            for (j in line.indices) {
                val effectsAtCell = TextStyle.decodeEffect(getStyleAt(i, j))
                val attributes = line[j]
                if ((effectsAtCell and attributes) != attributes)
                    fail("Line=$i, column=$j, expected ${describeStyle(attributes)} set, was ${describeStyle(effectsAtCell)}")
            }
        }
        return this
    }

    fun assertForegroundIndices(vararg lines: EffectLine): TerminalTestCase {
        assertEquals(lines.size, mTerminal.getScreen().mScreenRows)
        for (i in lines.indices) {
            val line = lines[i].styles
            for (j in line.indices) {
                val actualColor = TextStyle.decodeForeColor(getStyleAt(i, j))
                if (actualColor != line[j])
                    fail("Line=$i, column=$j, expected color ${line[j].toString(16)} set, was ${actualColor.toString(16)}")
            }
        }
        return this
    }

    private fun describeStyle(styleBits: Int): String = listOf(
        "BLINK" to TextStyle.CHARACTER_ATTRIBUTE_BLINK, "BOLD" to TextStyle.CHARACTER_ATTRIBUTE_BOLD,
        "INVERSE" to TextStyle.CHARACTER_ATTRIBUTE_INVERSE, "INVISIBLE" to TextStyle.CHARACTER_ATTRIBUTE_INVISIBLE,
        "ITALIC" to TextStyle.CHARACTER_ATTRIBUTE_ITALIC, "PROTECTED" to TextStyle.CHARACTER_ATTRIBUTE_PROTECTED,
        "STRIKETHROUGH" to TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH, "UNDERLINE" to TextStyle.CHARACTER_ATTRIBUTE_UNDERLINE,
    ).filter { (styleBits and it.second) != 0 }.joinToString("", "'", "'") { ":${it.first}:" }

    fun assertForegroundColorAt(externalRow: Int, column: Int, color: Int) {
        val style = mTerminal.getScreen().mLines[mTerminal.getScreen().externalToInternalRow(externalRow)]!!.getStyle(column)
        assertEquals(color, TextStyle.decodeForeColor(style))
    }

    fun assertBackgroundColorAt(externalRow: Int, column: Int, color: Int) {
        val style = mTerminal.getScreen().mLines[mTerminal.getScreen().externalToInternalRow(externalRow)]!!.getStyle(column)
        assertEquals(color, TextStyle.decodeBackColor(style))
    }

    fun assertColor(colorIndex: Int, expected: Int): TerminalTestCase {
        val actual = mTerminal.mColors.mCurrentColors[colorIndex]
        if (expected != actual) fail("Color index=$colorIndex, expected=${expected.toString(16)}, was=${actual.toString(16)}")
        return this
    }

    companion object {
        const val INITIAL_CELL_WIDTH_PIXELS = 13
        const val INITIAL_CELL_HEIGHT_PIXELS = 15
    }
}
