package com.diegonmarcos.cloudnews

/** The page's stored choices: the same keys in the app's own store as in the page's localStorage before it. */
object PageStorage {
    const val THEME = "cn.theme"
    const val IMAGES = "cn.imagesEnabled"

    val KEYS = listOf(THEME, IMAGES, FeedKeys.VIEW, FeedKeys.DEMO, FeedKeys.RECENTS, EventsKeys.PREFS, EventsKeys.SKIPPED, EventsKeys.SOURCES)

    /** The one-time copy out of the page: a value already stored natively is newer and stays. */
    suspend fun copy(from: suspend (String) -> String?, to: PageKeys) {
        KEYS.forEach { key -> if (to.stored(key) == null) from(key)?.let { to.store(key, it) } }
    }

    /** Dark is the default; "system" follows the device. */
    fun dark(theme: String?, systemDark: Boolean): Boolean = when (theme) {
        "light" -> false
        "system" -> systemDark
        else -> true
    }

    /** On by default; only an explicit "0" turns pictures off. */
    fun images(stored: String?): Boolean = stored != "0"
}
