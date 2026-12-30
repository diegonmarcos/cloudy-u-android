package com.diegonmarcos.cloudcalc.audio

import com.diegonmarcos.cloudcalc.calcLocked

/**
 * The waterfall: the newest [rows] rows of log bands (dB), newest first, as pixels between three
 * theme colours (quiet, mid, loud) — the screen draws it, and "What is it?" sends it as a PNG to a
 * decision model that takes images. Colours come from the caller (res/values/colors.xml), never
 * from here.
 */
class Spectrogram(val rows: Int, val bands: Int) {
    private val data = ArrayDeque<DoubleArray>()

    fun push(row: DoubleArray): Unit = calcLocked(data) {
        data.addFirst(row)
        while (data.size > rows) data.removeLast()
    }

    fun count(): Int = calcLocked(data) { data.size }

    /** rows × bands ARGB, newest row on top; rows not yet filled are [quiet]. */
    fun pixels(quiet: Int, mid: Int, loud: Int, floorDb: Double): IntArray = calcLocked(data) {
        val px = IntArray(rows * bands) { quiet }
        data.forEachIndexed { r, row -> for (b in 0 until minOf(bands, row.size)) px[r * bands + b] = colour(row[b], floorDb, quiet, mid, loud) }
        px
    }

    companion object {
        /** [db] from [floorDb]..0 as a colour on quiet → mid → loud. */
        fun colour(db: Double, floorDb: Double, quiet: Int, mid: Int, loud: Int): Int {
            val t = ((db - floorDb) / -floorDb).coerceIn(0.0, 1.0)
            return if (t < 0.5) lerp(quiet, mid, t * 2) else lerp(mid, loud, (t - 0.5) * 2)
        }

        private fun lerp(a: Int, b: Int, t: Double): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xff) + (((b shr shift) and 0xff) - ((a shr shift) and 0xff)) * t).toInt() and 0xff
            return (0xff shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
