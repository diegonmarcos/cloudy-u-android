package com.diegonmarcos.cloudlib.pdf

/**
 * #2059 a drawn signature as plain Kotlin: strokes captured on a pad ([padW] by [padH], y down) are fitted into a box on the page
 * (PDF space, y up), keeping their proportions and centred, so a wide scrawl never gets squashed into a tall box.
 */
object PdfSignature {
    const val DEFAULT_RGB = 0x0D47A1

    /** The strokes' own bounding box on the pad: left, top, right, bottom. Null when nothing was drawn. */
    fun inkBounds(strokes: List<List<PdfPoint>>): FloatArray? {
        val all = strokes.flatten()
        if (all.isEmpty()) return null
        return floatArrayOf(all.minOf { it.x }, all.minOf { it.y }, all.maxOf { it.x }, all.maxOf { it.y })
    }

    /**
     * Maps [strokes] into the page box ([x], [y] lower-left, [w] by [h]): the drawn ink (not the empty pad around it) is scaled by
     * one factor to fit, centred, and flipped so the pad's top is the box's top. A single dot stays a dot at the centre.
     */
    fun fit(strokes: List<List<PdfPoint>>, x: Float, y: Float, w: Float, h: Float): List<List<PdfPoint>> {
        val b = inkBounds(strokes) ?: return emptyList()
        val iw = b[2] - b[0]; val ih = b[3] - b[1]
        val scale = when {
            iw <= 0f && ih <= 0f -> 0f
            iw <= 0f -> h / ih
            ih <= 0f -> w / iw
            else -> minOf(w / iw, h / ih)
        }
        val ox = x + (w - iw * scale) / 2
        val oy = y + (h - ih * scale) / 2
        return strokes.filter { it.isNotEmpty() }.map { s -> s.map { p -> PdfPoint(ox + (p.x - b[0]) * scale, oy + (b[3] - p.y) * scale) } }
    }

    /** The box a signature takes when placed at [cx], [cy] (its centre) on a page [pageW] wide: 30% of the width, pad proportions. */
    fun placement(cx: Float, cy: Float, pageW: Float, padW: Float, padH: Float): FloatArray {
        val w = pageW * 0.3f
        val h = if (padW > 0f) w * padH / padW else w / 3
        return floatArrayOf(cx - w / 2, cy - h / 2, w, h)
    }
}
