package com.diegonmarcos.cloudsearch.core

import kotlin.math.PI
import kotlin.math.floor

/** Java's Math.round. */
internal fun roundHalfUp(v: Double): Long = floor(v + 0.5).toLong()

internal fun radians(degrees: Double): Double = degrees / 180.0 * PI
