package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavGroup
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.chat.json.*

/**
 * #2083 CGCs moved from the bottom bar to a child page of Context (build.json::ui, section `context`, page `cgcs`). The page is a
 * container: its own `pages` are the persona chats and its `groups` + `nav_mode` are the former section's two-row grouping, which
 * libs:bottomnav does not read on a page. This pure function rebuilds the old section from that page, so the app can hand it to
 * the same NavSectionLayout and keep the six rows (and the user's per-section nav mode, keyed by the same id).
 */
object CgcLayout {
    const val SECTION = "context"
    const val PAGE = "cgcs"

    /** The CGCs section as the page declares it, or null when the declaration has no such page. [sectionsJson] is the ui.sections array text. */
    fun section(sectionsJson: String): NavSection? {
        val page = NavDecl.parse(sectionsJson).section(SECTION)?.path(PAGE)?.firstOrNull() ?: return null
        val raw = (0 until JSONArray(sectionsJson).length()).map { JSONArray(sectionsJson).getJSONObject(it) }
            .firstOrNull { it.optString("id") == SECTION }?.optJSONArray("pages")
            ?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }?.firstOrNull { it.optString("id") == PAGE } ?: return null
        val byId = page.pages.associateBy { it.id }
        val groups = raw.optJSONArray("groups")?.let { g ->
            (0 until g.length()).map { g.getJSONObject(it) }.map { o ->
                val ids = o.getJSONArray("pages")
                NavGroup(o.getString("id"), o.optString("label", o.getString("id")), (0 until ids.length()).mapNotNull { byId[ids.getString(it)] }, o.optString("icon"))
            }
        }.orEmpty()
        val mode = SecondRowMode.of(raw.optString("nav_mode")) ?: SecondRowMode.OneRow
        return NavSection(page.id, page.label, page.icon, page.pages, rows = mode, groups = groups)
    }
}
