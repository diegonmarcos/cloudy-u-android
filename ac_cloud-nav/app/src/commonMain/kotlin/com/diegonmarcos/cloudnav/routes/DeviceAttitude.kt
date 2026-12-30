package com.diegonmarcos.cloudnav.routes

// A browser reports the device's Euler angles against its natural (portrait) axes; the cockpit wants them against the screen,
// as CockpitSensors gives them on Android: nose up positive, right wing down positive.

/** (pitch, roll) in degrees from DeviceOrientation `beta`/`gamma`; [screenAngle] is `screen.orientation.angle`. */
fun attitudeOf(beta: Double, gamma: Double, screenAngle: Int): Pair<Float, Float> {
    val (pitch, roll) = when (screenAngle) {
        90 -> -gamma to beta
        180 -> -beta to -gamma
        270 -> gamma to -beta
        else -> beta to gamma
    }
    return pitch.toFloat() to roll.toFloat()
}

/**
 * Compass heading 0..360 of the screen's top, or null when the browser has no north reference. [compass] is Safari's
 * `webkitCompassHeading` (clockwise from north); [alpha] counts anticlockwise and means north only when [absolute].
 */
fun headingOf(alpha: Double?, absolute: Boolean, compass: Double?, screenAngle: Int): Float? {
    val natural = compass ?: alpha?.takeIf { absolute }?.let { 360.0 - it } ?: return null
    return ((natural + screenAngle) % 360.0).toFloat()
}
