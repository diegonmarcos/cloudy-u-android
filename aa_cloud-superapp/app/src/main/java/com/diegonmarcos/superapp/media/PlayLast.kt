package com.diegonmarcos.superapp.media

/**
 * #2145 the Quick Actions "Play" button: resume the last Tidal or Spotify session. The player is read from the app's own record
 * ([LastMediaSession], written from the live MediaSession with its time), never guessed; with none recorded the button is
 * disabled and says why. Pure: the Android parts (the transport, the key event, the launch) stay in [LastMediaSession.resume].
 */
object PlayLast {
    /** The declared target of the Play action in build.json ui.floating_nav.actions (routed to MediaProxy's Play last). */
    const val TARGET = "media:playlast"
    const val NONE = "Nothing played yet in Tidal or Spotify"

    data class Plan(val pkg: String?, val label: String, val enabled: Boolean, val note: String)

    fun appName(pkg: String?): String? = when (pkg) {
        MediaLaunchers.TIDAL_PKG -> "Tidal"
        MediaLaunchers.SPOTIFY_PKG -> "Spotify"
        else -> null
    }

    /** [base] is the declared label ("Play"); [lastPkg] the persisted last player of the two (or null). */
    fun plan(base: String, lastPkg: String?): Plan {
        val app = appName(lastPkg)
        return if (app != null) Plan(lastPkg, "$base $app", true, "resumes $app")
        else Plan(null, base, false, NONE)
    }
}
