package com.diegonmarcos.cloudme

import android.os.Bundle

/**
 * #1980 what the shell keeps across an activity recreation: the section AND the page on screen. Only the section was kept, so a
 * recreated activity reopened the section on its first page (page:pers/personal came back as Pers' first page, the Personal hub).
 * Both ids go through LegacyRoutes on the way back in, as every route does (an id saved by an older layout lands where it moved).
 */
object MeRouteState {
    const val SECTION = "section"
    const val PAGE = "page"

    fun save(out: Bundle, section: String?, page: String?) {
        out.putString(SECTION, section)
        out.putString(PAGE, page)
    }

    /** The saved section and page, resolved; null when no section was saved. */
    fun restore(saved: Bundle?): Pair<String, String?>? {
        val section = saved?.getString(SECTION) ?: return null
        return LegacyRoutes.resolve(section, saved.getString(PAGE)?.takeIf { it.isNotBlank() })
    }
}
