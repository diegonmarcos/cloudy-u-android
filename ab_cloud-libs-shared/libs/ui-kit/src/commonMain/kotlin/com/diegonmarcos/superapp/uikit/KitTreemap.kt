package com.diegonmarcos.superapp.uikit

import kotlin.math.max
import kotlin.math.min

/**
 * The fleet's treemap layout (#2062, shared since #2466): the Cloud Drive storage map and the Cloud C3 container maps draw
 * their blocks with this one squarified layout.
 */
/** One rectangle, in any unit (the view uses dp). */
data class MapRect(val x: Double, val y: Double, val w: Double, val h: Double) {
    val area: Double get() = w * h
}

object Squarify {
    /**
     * Bruls, Huizing and van Wijk's squarified layout of [values] (positive, best sorted largest first) in [bounds]: each
     * rectangle's area is its value's share of the bounds' area, rows are added while the worst aspect ratio improves.
     * Returns one rectangle per value, in the same order.
     */
    fun layout(values: List<Double>, bounds: MapRect): List<MapRect> {
        val total = values.sum()
        if (values.isEmpty() || total <= 0.0 || bounds.area <= 0.0) return values.map { MapRect(bounds.x, bounds.y, 0.0, 0.0) }
        val scale = bounds.area / total
        val areas = values.map { it * scale }
        val out = ArrayList<MapRect>(values.size)
        var r = bounds
        var i = 0
        while (i < areas.size) {
            val side = min(r.w, r.h)
            var j = i + 1
            while (j < areas.size && worst(areas.subList(i, j + 1), side) <= worst(areas.subList(i, j), side)) j++
            val row = areas.subList(i, j)
            val sum = row.sum()
            if (j == areas.size) {
                // the last row takes what is left exactly, so rounding never leaves a sliver or spills out
                if (r.w >= r.h) { var y = r.y; row.forEachIndexed { k, a -> val h = if (k == row.size - 1) r.y + r.h - y else a / sum * r.h; out += MapRect(r.x, y, r.w, h.coerceAtLeast(0.0)); y += h } }
                else { var x = r.x; row.forEachIndexed { k, a -> val w = if (k == row.size - 1) r.x + r.w - x else a / sum * r.w; out += MapRect(x, r.y, w.coerceAtLeast(0.0), r.h); x += w } }
            } else if (r.w >= r.h) {
                val colW = sum / r.h
                var y = r.y
                row.forEach { a -> val h = a / colW; out += MapRect(r.x, y, colW, h); y += h }
                r = MapRect(r.x + colW, r.y, max(0.0, r.w - colW), r.h)
            } else {
                val rowH = sum / r.w
                var x = r.x
                row.forEach { a -> val w = a / rowH; out += MapRect(x, r.y, w, rowH); x += w }
                r = MapRect(r.x, r.y + rowH, r.w, max(0.0, r.h - rowH))
            }
            i = j
        }
        return out
    }

    /** The worst aspect ratio of [row] laid along a side of length [side]. */
    fun worst(row: List<Double>, side: Double): Double {
        val s = row.sum(); if (s <= 0.0 || side <= 0.0) return Double.MAX_VALUE
        val hi = row.max(); val lo = row.min(); if (lo <= 0.0) return Double.MAX_VALUE
        return max(side * side * hi / (s * s), s * s / (side * side * lo))
    }
}
