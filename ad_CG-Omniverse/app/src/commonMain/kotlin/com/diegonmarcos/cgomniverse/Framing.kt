package com.diegonmarcos.cgomniverse

/**
 * Which worlds the web page cannot show in its frame: a third-party site whose headers refuse framing. Our own github.io worlds
 * always stay framed. Pure, so the JVM suite covers it.
 */
object Framing {
    private const val OURS = "diegonmarcos.github.io"   // our Pages host

    /** The verdict of a response's X-Frame-Options and Content-Security-Policy; a frame-ancestors directive overrides X-Frame-Options. */
    fun refuses(xFrameOptions: String, csp: String): Boolean {
        val ancestors = csp.split(';', ',').map { it.trim().lowercase().split(Regex("\\s+")) }.filter { it.first() == "frame-ancestors" }
        if (ancestors.isNotEmpty()) return ancestors.any { a -> a.none { it == "*" || it == "https:" || it.endsWith("//$OURS") } }
        return xFrameOptions.trim().isNotEmpty()
    }

    /** [refused] = headers read in this browser said no (cached); [World.framable] = the declared probe's verdict. */
    fun unframable(w: World, refused: Boolean = false): Boolean = w.url.substringAfter("://").substringBefore('/') != OURS && (!w.framable || refused)
}
