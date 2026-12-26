package com.termux.terminal

// terminal-emulator (Apache 2.0, see ac_cloud-termux/LICENSE.md), one copy for both terminals and for wasm (#2357). No kotlin.jvm annotation: the web
// builds compile this directory as wasmJsMain, where they are refused, so Java calls through the getters.

/**
 * A row in a terminal, composed of a fixed number of cells.
 *
 * The text in the row is stored in a char[] array, [mText], for quick access during rendering.
 */
class TerminalRow(
    /** The number of columns in this terminal row. */
    private val mColumns: Int,
    style: Long,
) {
    /** The text filling this terminal row. */
    var mText = CharArray((SPARE_CAPACITY_FACTOR * mColumns).toInt())

    /** The number of UTF-16 chars used in [mText]. */
    private var mSpaceUsed = 0

    /** If this row has been line wrapped due to text output at the end of line. */
    var mLineWrap = false

    /** The style bits of each cell in the row. See [TextStyle]. */
    val mStyle = LongArray(mColumns)

    /** If this row might contain chars with width != 1, used for deactivating fast path */
    private var mHasNonOneWidthOrSurrogateChars = false

    init {
        clear(style)
    }

    /** NOTE: The sourceX2 is exclusive. */
    fun copyInterval(line: TerminalRow, sourceX1: Int, sourceX2: Int, destinationX: Int) {
        var sourceColumn = sourceX1
        var destinationColumn = destinationX
        mHasNonOneWidthOrSurrogateChars = mHasNonOneWidthOrSurrogateChars or line.mHasNonOneWidthOrSurrogateChars
        val x1 = line.findStartOfColumn(sourceX1)
        val x2 = line.findStartOfColumn(sourceX2)
        var startingFromSecondHalfOfWideChar = sourceX1 > 0 && line.wideDisplayCharacterStartingAt(sourceX1 - 1)
        val sourceChars = if (this === line) line.mText.copyOf() else line.mText
        var latestNonCombiningWidth = 0
        var i = x1
        while (i < x2) {
            val sourceChar = sourceChars[i]
            var codePoint = if (sourceChar.isHighSurrogate()) codePointOf(sourceChar, sourceChars[++i]) else sourceChar.code
            if (startingFromSecondHalfOfWideChar) {
                // Just treat copying second half of wide char as copying whitespace.
                codePoint = ' '.code
                startingFromSecondHalfOfWideChar = false
            }
            val w = WcWidth.width(codePoint)
            if (w > 0) {
                destinationColumn += latestNonCombiningWidth
                sourceColumn += latestNonCombiningWidth
                latestNonCombiningWidth = w
            }
            setChar(destinationColumn, codePoint, line.getStyle(sourceColumn))
            i++
        }
    }

    fun getSpaceUsed(): Int = mSpaceUsed

    /** Note that the column may end of second half of wide character. */
    fun findStartOfColumn(column: Int): Int {
        if (column == mColumns) return getSpaceUsed()

        var currentColumn = 0
        var currentCharIndex = 0
        while (true) { // 0<2 1 < 2
            var newCharIndex = currentCharIndex
            val c = mText[newCharIndex++] // cci=1, cci=2
            val codePoint = if (c.isHighSurrogate()) codePointOf(c, mText[newCharIndex++]) else c.code
            val wcwidth = WcWidth.width(codePoint) // 1, 2
            if (wcwidth > 0) {
                currentColumn += wcwidth
                if (currentColumn == column) {
                    while (newCharIndex < mSpaceUsed) {
                        // Skip combining chars.
                        if (mText[newCharIndex].isHighSurrogate()) {
                            if (WcWidth.width(codePointOf(mText[newCharIndex], mText[newCharIndex + 1])) <= 0) {
                                newCharIndex += 2
                            } else {
                                break
                            }
                        } else if (WcWidth.width(mText[newCharIndex].code) <= 0) {
                            newCharIndex++
                        } else {
                            break
                        }
                    }
                    return newCharIndex
                } else if (currentColumn > column) {
                    // Wide column going past end.
                    return currentCharIndex
                }
            }
            currentCharIndex = newCharIndex
        }
    }

    private fun wideDisplayCharacterStartingAt(column: Int): Boolean {
        var currentCharIndex = 0
        var currentColumn = 0
        while (currentCharIndex < mSpaceUsed) {
            val c = mText[currentCharIndex++]
            val codePoint = if (c.isHighSurrogate()) codePointOf(c, mText[currentCharIndex++]) else c.code
            val wcwidth = WcWidth.width(codePoint)
            if (wcwidth > 0) {
                if (currentColumn == column && wcwidth == 2) return true
                currentColumn += wcwidth
                if (currentColumn > column) return false
            }
        }
        return false
    }

    fun clear(style: Long) {
        mText.fill(' ')
        mStyle.fill(style)
        mSpaceUsed = mColumns
        mHasNonOneWidthOrSurrogateChars = false
    }

    // https://github.com/steven676/Android-Terminal-Emulator/commit/9a47042620bec87617f0b4f5d50568535668fe26
    fun setChar(columnToSet: Int, codePoint: Int, style: Long) {
        var column = columnToSet
        if (column < 0 || column >= mStyle.size)
            throw IllegalArgumentException("TerminalRow.setChar(): columnToSet=$column, codePoint=$codePoint, style=$style")

        mStyle[column] = style

        val newCodePointDisplayWidth = WcWidth.width(codePoint)

        // Fast path when we don't have any chars with width != 1
        if (!mHasNonOneWidthOrSurrogateChars) {
            if (codePoint >= MIN_SUPPLEMENTARY_CODE_POINT || newCodePointDisplayWidth != 1) {
                mHasNonOneWidthOrSurrogateChars = true
            } else {
                mText[column] = codePoint.toChar()
                return
            }
        }

        val newIsCombining = newCodePointDisplayWidth <= 0

        val wasExtraColForWideChar = column > 0 && wideDisplayCharacterStartingAt(column - 1)

        if (newIsCombining) {
            // When standing at second half of wide character and inserting combining:
            if (wasExtraColForWideChar) column--
        } else {
            // Check if we are overwriting the second half of a wide character starting at the previous column:
            if (wasExtraColForWideChar) setChar(column - 1, ' '.code, style)
            // Check if we are overwriting the first half of a wide character starting at the next column:
            val overwritingWideCharInNextColumn = newCodePointDisplayWidth == 2 && wideDisplayCharacterStartingAt(column + 1)
            if (overwritingWideCharInNextColumn) setChar(column + 1, ' '.code, style)
        }

        var text = mText
        val oldStartOfColumnIndex = findStartOfColumn(column)
        val oldCodePointDisplayWidth = WcWidth.width(text, oldStartOfColumnIndex)

        // Get the number of elements in the mText array this column uses now
        val oldCharactersUsedForColumn = if (column + oldCodePointDisplayWidth < mColumns) {
            findStartOfColumn(column + oldCodePointDisplayWidth) - oldStartOfColumnIndex
        } else {
            // Last character.
            mSpaceUsed - oldStartOfColumnIndex
        }

        // If MAX_COMBINING_CHARACTERS_PER_COLUMN already exist in column, then ignore adding additional combining characters.
        if (newIsCombining) {
            val combiningCharsCount = WcWidth.zeroWidthCharsCount(mText, oldStartOfColumnIndex, oldStartOfColumnIndex + oldCharactersUsedForColumn)
            if (combiningCharsCount >= MAX_COMBINING_CHARACTERS_PER_COLUMN)
                return
        }

        // Find how many chars this column will need
        var newCharactersUsedForColumn = if (codePoint >= MIN_SUPPLEMENTARY_CODE_POINT) 2 else 1
        if (newIsCombining) {
            // Combining characters are added to the contents of the column instead of overwriting them, so that they
            // modify the existing contents.
            // FIXME: Unassigned characters also get width=0.
            newCharactersUsedForColumn += oldCharactersUsedForColumn
        }

        val oldNextColumnIndex = oldStartOfColumnIndex + oldCharactersUsedForColumn
        val newNextColumnIndex = oldStartOfColumnIndex + newCharactersUsedForColumn

        val charDifference = newCharactersUsedForColumn - oldCharactersUsedForColumn
        if (charDifference > 0) {
            // Shift the rest of the line right.
            if (mSpaceUsed + charDifference > text.size) {
                // We need to grow the array
                val newText = CharArray(text.size + mColumns)
                text.copyInto(newText, 0, 0, oldNextColumnIndex)
                text.copyInto(newText, newNextColumnIndex, oldNextColumnIndex, mSpaceUsed)
                mText = newText
                text = newText
            } else {
                text.copyInto(text, newNextColumnIndex, oldNextColumnIndex, mSpaceUsed)
            }
        } else if (charDifference < 0) {
            // Shift the rest of the line left.
            text.copyInto(text, newNextColumnIndex, oldNextColumnIndex, mSpaceUsed)
        }
        mSpaceUsed += charDifference

        // Store char. A combining character is stored at the end of the existing contents so that it modifies them:
        val at = oldStartOfColumnIndex + (if (newIsCombining) oldCharactersUsedForColumn else 0)
        if (codePoint >= MIN_SUPPLEMENTARY_CODE_POINT) {
            text[at] = (0xD800 + ((codePoint - MIN_SUPPLEMENTARY_CODE_POINT) shr 10)).toChar()
            text[at + 1] = (0xDC00 + (codePoint and 0x3FF)).toChar()
        } else {
            text[at] = codePoint.toChar()
        }

        if (oldCodePointDisplayWidth == 2 && newCodePointDisplayWidth == 1) {
            // Replace second half of wide char with a space. Which mean that we actually add a ' ' char.
            if (mSpaceUsed + 1 > text.size) {
                val newText = CharArray(text.size + mColumns)
                text.copyInto(newText, 0, 0, newNextColumnIndex)
                text.copyInto(newText, newNextColumnIndex + 1, newNextColumnIndex, mSpaceUsed)
                mText = newText
                text = newText
            } else {
                text.copyInto(text, newNextColumnIndex + 1, newNextColumnIndex, mSpaceUsed)
            }
            text[newNextColumnIndex] = ' '

            ++mSpaceUsed
        } else if (oldCodePointDisplayWidth == 1 && newCodePointDisplayWidth == 2) {
            if (column == mColumns - 1) {
                throw IllegalArgumentException("Cannot put wide character in last column")
            } else if (column == mColumns - 2) {
                // Truncate the line to the second part of this wide char:
                mSpaceUsed = newNextColumnIndex
            } else {
                // Overwrite the contents of the next column, which mean we actually remove chars. Due to the
                // check at the beginning of this method we know that we are not overwriting a wide char.
                val newNextNextColumnIndex = newNextColumnIndex + (if (mText[newNextColumnIndex].isHighSurrogate()) 2 else 1)
                val nextLen = newNextNextColumnIndex - newNextColumnIndex

                // Shift the array leftwards.
                text.copyInto(text, newNextColumnIndex, newNextNextColumnIndex, mSpaceUsed)
                mSpaceUsed -= nextLen
            }
        }
    }

    fun isBlank(): Boolean {
        for (charIndex in 0 until getSpaceUsed())
            if (mText[charIndex] != ' ') return false
        return true
    }

    fun getStyle(column: Int): Long = mStyle[column]

    private fun codePointOf(high: Char, low: Char): Int = MIN_SUPPLEMENTARY_CODE_POINT + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)

    private companion object {
        const val SPARE_CAPACITY_FACTOR = 1.5f
        const val MIN_SUPPLEMENTARY_CODE_POINT = 0x10000

        /**
         * Max combining characters that can exist in a column, that are separate from the base character
         * itself. Any additional combining characters will be ignored and not added to the column.
         *
         * There does not seem to be limit in unicode standard for max number of combination characters
         * that can be combined but such characters are primarily under 10.
         *
         * "Section 3.6 Combination" of unicode standard contains combining characters info.
         * - https://www.unicode.org/versions/Unicode15.0.0/ch03.pdf
         * - https://en.wikipedia.org/wiki/Combining_character#Unicode_ranges
         * - https://stackoverflow.com/questions/71237212/what-is-the-maximum-number-of-unicode-combined-characters-that-may-be-needed-to
         *
         * UAX15-D3 Stream-Safe Text Format limits to max 30 combining characters.
         * > The value of 30 is chosen to be significantly beyond what is required for any linguistic or technical usage.
         * > While it would have been feasible to chose a smaller number, this value provides a very wide margin,
         * > yet is well within the buffer size limits of practical implementations.
         * - https://unicode.org/reports/tr15/#Stream_Safe_Text_Format
         * - https://stackoverflow.com/a/11983435/14686958
         *
         * We choose the value 15 because it should be enough for terminal based applications and keep
         * the memory usage low for a terminal row, won't affect performance or cause terminal to
         * lag or hang, and will keep malicious applications from causing harm. The value can be
         * increased if ever needed for legitimate applications.
         */
        const val MAX_COMBINING_CHARACTERS_PER_COLUMN = 15
    }
}
