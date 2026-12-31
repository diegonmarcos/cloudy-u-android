package com.diegonmarcos.cgomniverse

/**
 * Which worlds the web page cannot show in its frame: a third-party site whose headers refuse framing. Our own sites (the list's
 * [GalaxyList.GALAXYS] group) always stay framed. Pure, so the JVM suite covers it.
 */
object Framing {
    /** The verdict of a response's X-Frame-Options and Content-Security-Policy; a frame-ancestors directive overrides X-Frame-Options. */
    fun refuses(xFrameOptions: String, csp: String): Boolean {
        val ancestors = csp.split(';', ',').map { it.trim().lowercase().split(Regex("\\s+")) }.filter { it.first() == "frame-ancestors" }
        if (ancestors.isNotEmpty()) return ancestors.any { a -> a.none { it == "*" || it == "https:" } }
        return xFrameOptions.trim().isNotEmpty()
    }

    /** [refused] = headers read in this browser said no (cached); [World.framable] = the declared probe's verdict. */
    fun unframable(w: World, own: Boolean, refused: Boolean = false): Boolean = !own && (!w.framable || refused)
}
