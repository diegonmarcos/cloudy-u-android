package com.diegonmarcos.cloudcanvas.board

/* Quickdraw's visual constants (MIT port): colours per theme, stroke sizes, dash and fill styles, grids, shape kinds. */

data class Swatch(val stroke: Long, val fill: Long, val note: Long)

class BoardTheme(
    val id: String,
    val background: Long,
    val colors: Map<String, Swatch>,
    val noteText: Long,
    val selection: Long,
    val selectionFill: Long,
    val handleFill: Long,
    val scribble: Long,
    val semi: Long,
    val lineMinor: Long,
    val lineMajor: Long,
    val dotMinor: Long,
    val dotMajor: Long,
    val trail: Long,
) {
    fun swatch(color: String?): Swatch = colors[color] ?: colors.getValue("black")
}

object BoardPalette {
    val COLORS = listOf("black", "grey", "light-violet", "violet", "blue", "light-blue", "yellow", "orange", "green", "light-green", "light-red", "red")
    val SIZE_IDS = listOf("s", "m", "l", "xl")
    val DASH_IDS = listOf("draw", "solid", "dashed", "dotted")
    val FILL_IDS = listOf("none", "semi", "solid", "pattern")
    val GEO_IDS = listOf("rectangle", "ellipse", "triangle", "diamond", "hexagon", "star", "cloud")
    val GRID_IDS = listOf("none", "lines", "ruled", "dots", "crosses", "iso")
    val GRID_LABELS = listOf("None", "Lines", "Ruled", "Dots", "Crosses", "Isometric")
    const val GRID_STEP = 80.0
    const val GRID_BAND = 40.0
    const val GRID_MAJOR = 5
    const val HIGHLIGHT_ALPHA = 0.55f
    const val HIGHLIGHT_SCALE = 4.5

    fun size(id: String?): Double = when (id) { "s" -> 2.5; "l" -> 6.5; "xl" -> 10.0; else -> 4.0 }
    fun inkSize(id: String?): Double = when (id) { "s" -> 3.4; "l" -> 6.5; "xl" -> 10.0; else -> 5.2 }
    fun fontSize(id: String?): Double = when (id) { "s" -> 20.0; "l" -> 36.0; "xl" -> 48.0; else -> 26.0 }
    fun noteFontSize(id: String?): Double = when (id) { "s" -> 16.0; "l" -> 26.0; "xl" -> 32.0; else -> 20.0 }

    private fun colors(vararg v: LongArray): Map<String, Swatch> =
        COLORS.indices.associate { COLORS[it] to Swatch(0xFF000000 or v[it][0], 0xFF000000 or v[it][1], 0xFF000000 or v[it][2]) }

    private fun s(stroke: Long, fill: Long, note: Long) = longArrayOf(stroke, fill, note)

    val LIGHT = BoardTheme(
        "light", 0xFFFBF9F4,
        colors(
            s(0x1d1d1d, 0xe8e8e8, 0xfdf0a8), s(0x9fa8b2, 0xeceef0, 0xeff0f2), s(0xe085f4, 0xf9ebfc, 0xf5d9fb), s(0xae3ec9, 0xf0dcf5, 0xe5b9ef),
            s(0x4263eb, 0xdfe5fb, 0xc0cdf8), s(0x4dabf7, 0xe0f0fe, 0xc6e5fd), s(0xf1ac4b, 0xfcefdc, 0xfbe5c0), s(0xe16919, 0xfae5d5, 0xf8cfae),
            s(0x099268, 0xd3ebe3, 0xb5e0d1), s(0x4cb05e, 0xdff0e2, 0xc5e7cc), s(0xf87777, 0xfde4e4, 0xfbcece), s(0xe03131, 0xf9dcdc, 0xf4b8b8),
        ),
        noteText = 0xFF1D1D1D, selection = 0xFF2F80EC, selectionFill = 0x122F80EC, handleFill = 0xFFFFFFFF, scribble = 0xFFF2555A,
        semi = 0xD9F9F7F1, lineMinor = 0x4D3C321E, lineMajor = 0x853C321E, dotMinor = 0x853C321E, dotMajor = 0xB83C321E, trail = 0x40000000,
    )

    val DARK = BoardTheme(
        "dark", 0xFF191713,
        colors(
            s(0xe1e1e1, 0x2c2c2c, 0xfcf089), s(0x93a1ad, 0x26292c, 0xe2e5e8), s(0xe085f4, 0x3b2a40, 0xf2cbfa), s(0xbd63d3, 0x352138, 0xe3aeef),
            s(0x6285f5, 0x20263e, 0xb4c4f8), s(0x4dabf7, 0x1c2c3a, 0xb9defc), s(0xf1ac4b, 0x382e1e, 0xfbdda9), s(0xe8833a, 0x392619, 0xf8c69c),
            s(0x12a67c, 0x172e27, 0xa6dcc9), s(0x5cbd6e, 0x1d3120, 0xbde4c5), s(0xf87777, 0x3b2222, 0xfac1c1), s(0xe55959, 0x382020, 0xf3aaaa),
        ),
        noteText = 0xFF1D1D1D, selection = 0xFF4F96F6, selectionFill = 0x174F96F6, handleFill = 0xFF26231C, scribble = 0xFFF2555A,
        semi = 0xD9201E19, lineMinor = 0x61FFF6E0, lineMajor = 0x94FFF6E0, dotMinor = 0x8FFFF6E0, dotMajor = 0xC2FFF6E0, trail = 0x59FFFFFF,
    )

    fun theme(id: String): BoardTheme = if (id == "dark") DARK else LIGHT
}
