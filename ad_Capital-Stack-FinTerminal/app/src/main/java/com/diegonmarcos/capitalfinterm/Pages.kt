package com.diegonmarcos.capitalfinterm

import org.json.JSONObject

/**
 * One declared entry of a section's page (build.json::ui.stacks[<section>]). The page is DATA: Kotlin names no title, no
 * description and no address. `kind` selects the renderer (the kinds below); an entry names at most ONE source for its target
 * (`site` a link of the SuperApp's linktree snapshot, `registry` a code of its ui.app_urls.registry_sites, `repo` + `path` a repo
 * under ui.app_urls.repo_base), or is `planned` and drawn greyed with its note.
 */
data class Entry(
    val kind: String,
    val title: String,
    val subtitle: String,
    val site: String,
    val registry: String,
    val repo: String,
    val path: String,
    val planned: Boolean,
    val note: String,
    /** The id of the dashboard (data/dashboards.json) a `dashboard` entry opens. */
    val dashboard: String,
    /** #1399 the sub-page id of a non-dashboard entry (`page`, e.g. MARKZ's holdings, formerly MY-PM's); a dashboard's page id is its slug. */
    val page: String = "",
    /** #1478 the table (data/pm.json key) a `pm_table` entry draws. */
    val table: String = "",
    /** #1478 a dashboard that is a detail page (a row of the PM Vol table opens it), not a sub-page of the one-row nav. */
    val detail: Boolean = false,
    /** The view of a `cb_table` entry (countries | groups | predictions): the CB page's table; of a `perf_portfolio` entry, its group in data/portfolios.json. */
    val view: String = "",
    /** #1722 the entry's function mnemonic (`fn`): the word the command line opens it by; "" = none. */
    val fn: String = "",
    /** #1786 a `home_page` entry: the sub-page id the section's Homepage shows. */
    val home: String = "",
)

/** #1722 one function of the command line: its mnemonic, the section it lives in, its title, and what it opens (a dashboard id, else a sub-page id; both empty = the section's Homepage). */
data class FinFunction(val fn: String, val section: String, val title: String, val dashboard: String, val page: String, val group: String = "")

/** #1399 one card of a section's Homepage: the sub-page it opens, its declared label, icon and one-line description. */
data class HomeCard(val pageId: String, val title: String, val subtitle: String, val icon: String, val entry: Entry)

object Pages {
    /** The kinds the renderer draws; test-lnktree-app.sh holds them against the kinds build.json declares. */
    const val KIND_ENTRY = "entry"
    const val KIND_SECTION_TITLE = "section_title"
    const val KIND_HOLDINGS = "holdings"
    const val KIND_ABOUT = "about"
    const val KIND_DASHBOARD = "dashboard"
    const val KIND_SOURCES = "sources"
    const val KIND_PM_TABLE = "pm_table"
    const val KIND_CB_TABLE = "cb_table"
    const val KIND_QUOTE_BOARD = "quote_board"
    const val KIND_FUTURES_BOARD = "futures_board"
    const val KIND_HEDGE_CALC = "hedge_calc"
    /** #1722 a performance portfolio (data/portfolios.json group `view`): Table and Graphic modes over the runtime dataset perf-portfolios. */
    const val KIND_PERF_PORTFOLIO = "perf_portfolio"
    /** #1786 a section whose Homepage is one of its sub-pages (`home`: PM opens on Performance); the entry is not a sub-page itself. */
    const val KIND_HOME_PAGE = "home_page"
    /** #1786 the former card grid of a section's Homepage as a sub-page of its own (PM > Index), so nothing the old Homepage showed is lost. */
    const val KIND_HOME_GRID = "home_grid"
    /** #1832 a page of MARKZ (formerly MY-PM), the owner's portfolio-returns page (data/markz.json): `view` names its tab (home, sensy, markovitz, ...). */
    const val KIND_MARKZ = "markz"
    /** #2465 a PR or VL calculator page: `view` names it (calc/Calc.kt). */
    const val KIND_CALC = "calc"

    /** The entries declared for [sectionId] in the stacks JSON (empty when the section declares none). */
    fun entries(stacks: String, sectionId: String): List<Entry> {
        val arr = runCatching { JSONObject(stacks).optJSONArray(sectionId) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
            Entry(
                kind = o.optString("kind", KIND_ENTRY),
                title = o.optString("title"),
                subtitle = o.optString("subtitle"),
                site = o.optString("site"),
                registry = o.optString("registry"),
                repo = o.optString("repo"),
                path = o.optString("path"),
                planned = o.optBoolean("planned", false),
                note = o.optString("note"),
                dashboard = o.optString("dashboard"),
                page = o.optString("page"),
                table = o.optString("table"),
                detail = o.optBoolean("detail", false),
                view = o.optString("view"),
                fn = o.optString("fn"),
                home = o.optString("home"),
            )
        }
    }

    /**
     * Where [e] leads, read from the declared sources baked by app/build.gradle (UI_TARGETS_B64): holds no address itself.
     * A planned entry, an entry with no source, or a source that resolved to nothing answers null: the entry is greyed.
     */
    fun resolve(e: Entry, targets: String): String? {
        if (e.planned) return null
        val t = runCatching { JSONObject(targets) }.getOrNull() ?: return null
        if (e.site.isNotEmpty()) return t.optJSONObject("sites")?.optString(e.site)?.takeIf { it.isNotBlank() }
        if (e.registry.isNotEmpty()) return t.optJSONObject("registry_sites")?.optString(e.registry)?.takeIf { it.isNotBlank() }
        if (e.repo.isNotEmpty()) {
            val base = t.optString("repo_base")
            if (base.isBlank()) return null
            return base + e.repo + (if (e.path.isNotEmpty()) "/tree/main/" + e.path else "")
        }
        return null
    }

    /** #1399 the target word of ui.redirects for a section's Homepage. */
    const val PAGE_HOME = "home"

    /** #1399 every terminal section's first sub-page, the section's Homepage (page ids are unique per app: `<section>-home`). */
    fun homeId(sectionId: String): String = "$sectionId-home"

    fun isHome(sectionId: String, pageId: String): Boolean = pageId == PAGE_HOME || pageId == homeId(sectionId)

    /** The web slug of a dashboard id (scripts/gen-finterm.mjs slugOf): the dashboard's sub-page id. */
    fun slugOf(id: String): String = id.lowercase().replace('_', '-')

    /** The sub-page [e] is: its declared `page`, else its dashboard's slug; "" = not a sub-page (a section title, About, Sources, a `detail` dashboard). */
    fun pageIdOf(e: Entry): String = e.page.ifEmpty { if (e.kind == KIND_DASHBOARD && e.dashboard.isNotEmpty() && !e.detail) slugOf(e.dashboard) else "" }

    /**
     * The Homepage of a section: one card per declared sub-page after Home (ui.sections[].pages, in order), with the sub-page's
     * label and icon and its stack entry's one-line description. A declared page with no entry is left out (the guard rejects it).
     */
    fun homeCards(pages: List<Triple<String, String, String>>, entries: List<Entry>): List<HomeCard> =
        pages.drop(1).filter { !it.first.endsWith("-home") }.mapNotNull { (id, label, icon) ->
            val e = entries.firstOrNull { pageIdOf(it) == id } ?: return@mapNotNull null
            if (e.kind == KIND_HOME_GRID) return@mapNotNull null
            HomeCard(id, label.ifEmpty { e.title }, e.subtitle, icon, e)
        }

    /**
     * #1663 the Homepage's cards under the stack's `section_title` entries (EQ: Performance, then Data), in the stack's order: each group is the title
     * and the cards of the entries declared after it, up to the next title. Cards declared before any title form a first group with an empty title; a
     * stack with no title is one untitled group, a title with no card is left out. No card is dropped or repeated.
     */
    fun homeGroups(cards: List<HomeCard>, entries: List<Entry>): List<Pair<String, List<HomeCard>>> {
        val titleOf = HashMap<String, String>()
        var current = ""
        for (e in entries) {
            if (e.kind == KIND_SECTION_TITLE) { current = e.title; continue }
            val id = pageIdOf(e)
            if (id.isNotEmpty()) titleOf[id] = current
        }
        val order = ArrayList<String>()
        val byTitle = HashMap<String, ArrayList<HomeCard>>()
        for (c in cards) {
            val t = titleOf[c.pageId].orEmpty()
            if (t !in byTitle) { byTitle[t] = ArrayList(); order += t }
            byTitle.getValue(t) += c
        }
        return order.map { it to byTitle.getValue(it).toList() }
    }

    /**
     * #1722 the command line's functions: one per section (its label as the mnemonic, opening its Homepage) and one per entry that declares `fn` (a sub-page,
     * or a `detail` dashboard), in the declared order. [sections] is (id, label) of the sections that hold pages.
     */
    fun functions(stacks: String, sections: List<Pair<String, String>>): List<FinFunction> {
        val out = ArrayList<FinFunction>()
        // #2465 a section's word is its label, unless a page already has that mnemonic (News: NEWS is the News page), then its id (NW)
        val taken = sections.flatMap { entries(stacks, it.first) }.map { it.fn.uppercase(java.util.Locale.ROOT) }.toSet()
        for ((id, label) in sections) {
            val word = label.uppercase(java.util.Locale.ROOT).let { if (it in taken) id.uppercase(java.util.Locale.ROOT) else it }
            out += FinFunction(word, id, label, "", "")
            var group = ""
            for (e in entries(stacks, id)) {
                if (e.kind == KIND_SECTION_TITLE) { group = e.title; continue }
                if (e.fn.isEmpty()) continue
                out += FinFunction(e.fn.uppercase(java.util.Locale.ROOT), id, e.title, if (e.kind == KIND_DASHBOARD) e.dashboard else "", if (e.kind == KIND_DASHBOARD) "" else e.page, group)
            }
        }
        return out
    }

    /** What the command line's [input] opens: the function whose mnemonic it is (case and blanks ignored, a trailing GO dropped), or null. */
    fun function(functions: List<FinFunction>, input: String): FinFunction? {
        val word = commandWord(input)
        if (word.isEmpty()) return null
        return functions.firstOrNull { it.fn == word }
    }

    /**
     * #1832 a word the command line no longer names but ui.redirects does (a renamed section such as MY-PM, now MARKZ, or a removed page): the function of
     * the section and page its redirect opens, or null. A redirect to the Homepage opens the section.
     */
    fun redirected(redirects: String, input: String): FinFunction? {
        val word = commandWord(input)
        if (word.isEmpty()) return null
        val (tab, to) = redirect(redirects, word.lowercase(java.util.Locale.ROOT)) ?: return null
        return FinFunction(word, tab, "", "", if (to == PAGE_HOME) "" else to)
    }

    /** The command line's word: upper case, blanks trimmed, a typed "<GO>" or " GO" at the end dropped. */
    fun commandWord(input: String): String =
        input.trim().uppercase(java.util.Locale.ROOT).removeSuffix("<GO>").trim().let { if (it.endsWith(" GO")) it.dropLast(3).trim() else it }

    /** #1786 the sub-page a section's Homepage shows instead of its card grid (a `home_page` entry), or null (the card grid). */
    fun homeOverride(entries: List<Entry>): Entry? = entries.firstOrNull { it.kind == KIND_HOME_PAGE }?.home?.takeIf { it.isNotEmpty() }?.let { entryOf(entries, it) }

    /** The entry a sub-page id opens, or null (Home, or an unknown id). */
    fun entryOf(entries: List<Entry>, pageId: String): Entry? = entries.firstOrNull { pageIdOf(it) == pageId }

    /** #1399 ui.redirects: a removed dashboard id -> (tab, sub-page) its deep links open now; null = not redirected. */
    fun redirect(redirects: String, dashboard: String): Pair<String, String>? {
        val arr = runCatching { org.json.JSONArray(redirects) }.getOrNull() ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("from") == dashboard) return o.optString("tab") to o.optString("to", PAGE_HOME)
        }
        return null
    }
}
