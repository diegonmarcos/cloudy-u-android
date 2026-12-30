package com.diegonmarcos.cgomniverse

/**
 * Where the app opens: the launcher intent may carry `section` (a declared section id, e.g. store or galaxy) and `world` (a Store
 * world id, opened (or focused) as a tab in Galaxy). The emulator proof uses them to open Store and Galaxy directly (`am start -e section store`).
 * Anything absent or unknown falls back to the declared default page, so a bad extra can never open a page that does not exist.
 */
object Launch {
    const val EXTRA_SECTION = "section"
    const val EXTRA_WORLD = "world"

    /** The deep link `cgomniverse://world/<store id>` names a world the same way the `world` extra does. */
    const val SCHEME = "cgomniverse"
    const val HOST_WORLD = "world"

    fun worldFromLink(scheme: String?, host: String?, path: String?): String? =
        if (scheme == SCHEME && host == HOST_WORLD) path?.trim('/')?.takeIf { it.isNotEmpty() } else null

    /** [page] = the sub-page asked for by its id (#2501: galaxys, favs), else null. */
    data class Start(val section: String, val worldId: String?, val page: String? = null)

    /** [pages] = sub-page id to the section that declares it; a sub-page id names its section. */
    fun resolve(section: String?, world: String?, sections: Set<String>, worlds: Set<String>, default: String, pages: Map<String, String> = emptyMap()): Start {
        val w = world?.takeIf { it in worlds }
        val page = section?.takeIf { w == null && it !in sections && it in pages }
        val s = when {
            w != null -> Decl.SECTION_GALAXY
            section != null && section in sections -> section
            page != null -> pages.getValue(page)
            else -> default
        }
        return Start(s, w, page)
    }
}
