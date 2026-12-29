package com.diegonmarcos.capitalfinterm

/**
 * #2465 one bottom-nav section drawn as labelled rows of other declared sections (build.json ui.rows: PM holds Fixed Income, Equity, Hedge and
 * Portfolios, i.e. the sections fi, eq, hg and pm). The row sections stay declared, with their pages and stacks, so nothing is retyped and every
 * old id, deep link and mnemonic still names them; only the bar, the second top row and the shown stack belong to [into].
 */
data class NavRow(val section: String, val label: String)

data class NavRows(val into: String = "", val rows: List<NavRow> = emptyList()) {
    /** The section whose bar item and back stack show [section]. */
    fun host(section: String): String = if (rows.any { it.section == section }) into else section

    /**
     * The declared section a page or dashboard asked of [section] belongs to: for [into], the row section whose declared sub-pages hold [pageId]
     * ([pagesOf]: a section's sub-page ids), else [section] itself. An id of no row (a detail page, a quote) stays where it was asked.
     */
    fun owner(section: String, pageId: String, pagesOf: (String) -> List<String>): String =
        if (section != into) section else rows.firstOrNull { pageId in pagesOf(it.section) }?.section ?: section

    companion object {
        fun parse(json: String): NavRows {
            val o = runCatching { Js.obj(json) }.getOrNull() ?: return NavRows()
            val rows = o.optArr("rows")?.objects.orEmpty().map { NavRow(it.optString("section"), it.optString("label")) }.filter { it.section.isNotEmpty() }
            return NavRows(o.optString("into"), rows)
        }
    }
}
