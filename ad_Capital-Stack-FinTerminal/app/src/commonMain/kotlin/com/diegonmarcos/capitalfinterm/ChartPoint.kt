package com.diegonmarcos.capitalfinterm

/** A point of a chart: [label] names it, [x] is its position on a line chart, [y] its value. */
data class ChartPoint(val label: String, val x: Double, val y: Double)
