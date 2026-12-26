package com.termux.terminal


import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextStyleTest {

	private val ALL_EFFECTS = intArrayOf(0, TextStyle.CHARACTER_ATTRIBUTE_BOLD, TextStyle.CHARACTER_ATTRIBUTE_ITALIC,
			TextStyle.CHARACTER_ATTRIBUTE_UNDERLINE, TextStyle.CHARACTER_ATTRIBUTE_BLINK, TextStyle.CHARACTER_ATTRIBUTE_INVERSE,
			TextStyle.CHARACTER_ATTRIBUTE_INVISIBLE, TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH, TextStyle.CHARACTER_ATTRIBUTE_PROTECTED,
			TextStyle.CHARACTER_ATTRIBUTE_DIM)

	@Test
	fun testEncodingSingle() {
		for (fx in ALL_EFFECTS) {
			for (fg in 0 until TextStyle.NUM_INDEXED_COLORS) {
				for (bg in 0 until TextStyle.NUM_INDEXED_COLORS) {
					val encoded = TextStyle.encode(fg, bg, fx)
					assertEquals(fg, TextStyle.decodeForeColor(encoded))
					assertEquals(bg, TextStyle.decodeBackColor(encoded))
					assertEquals(fx, TextStyle.decodeEffect(encoded))
				}
			}
		}
	}

	@Test
	fun testEncoding24Bit() {
		val values = intArrayOf(255, 240, 127, 1, 0)
		for (red in values) {
			for (green in values) {
				for (blue in values) {
					val argb = 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
					var encoded = TextStyle.encode(argb, 0, 0)
					assertEquals(argb, TextStyle.decodeForeColor(encoded))
					encoded = TextStyle.encode(0, argb, 0)
					assertEquals(argb, TextStyle.decodeBackColor(encoded))
				}
			}
		}
	}


	@Test
	fun testEncodingCombinations() {
		for (f1 in ALL_EFFECTS) {
			for (f2 in ALL_EFFECTS) {
				val combined = f1 or f2
				assertEquals(combined, TextStyle.decodeEffect(TextStyle.encode(0, 0, combined)))
			}
		}
	}

	@Test
	fun testEncodingStrikeThrough() {
		var encoded = TextStyle.encode(TextStyle.COLOR_INDEX_FOREGROUND, TextStyle.COLOR_INDEX_BACKGROUND,
				TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH)
		assertTrue((TextStyle.decodeEffect(encoded) and TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH) != 0)
	}

	@Test
	fun testEncodingProtected() {
		var encoded = TextStyle.encode(TextStyle.COLOR_INDEX_FOREGROUND, TextStyle.COLOR_INDEX_BACKGROUND,
				TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH)
		assertEquals(0, (TextStyle.decodeEffect(encoded) and TextStyle.CHARACTER_ATTRIBUTE_PROTECTED))
		encoded = TextStyle.encode(TextStyle.COLOR_INDEX_FOREGROUND, TextStyle.COLOR_INDEX_BACKGROUND,
				TextStyle.CHARACTER_ATTRIBUTE_STRIKETHROUGH or TextStyle.CHARACTER_ATTRIBUTE_PROTECTED)
		assertTrue((TextStyle.decodeEffect(encoded) and TextStyle.CHARACTER_ATTRIBUTE_PROTECTED) != 0)
	}

}
