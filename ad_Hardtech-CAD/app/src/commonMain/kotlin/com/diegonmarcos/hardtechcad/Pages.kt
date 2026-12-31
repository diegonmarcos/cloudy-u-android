package com.diegonmarcos.hardtechcad

import com.diegonmarcos.superapp.bottomnav.NavSection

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
    /** #1404 a `library` entry: the id of ui.libraries it opens. */
    val library: String = "",
    /** #1777 a `nav` entry: the section and the sub-page of this app it opens. */
    val section: String = "",
    val page: String = "",
    /** #2511 the named view of the page this entry is on ("" = the page has no views). */
    val tab: String = "",
    /** #2511 a `models` entry held to one category of models.json ("" = every model). */
    val category: String = "",
)

object Pages {
    /** The kinds the renderer draws; test-lnktree-app.sh holds them against the kinds build.json declares. */
    const val KIND_ENTRY = "entry"
    const val KIND_SECTION_TITLE = "section_title"
    const val KIND_HOLDINGS = "holdings"
    const val KIND_ABOUT = "about"
    /** #1404 a model-library sub-page (ui.libraries[library]). */
    const val KIND_LIBRARY = "library"
    /** #1542 the models table (filters, sortable rows) and the model page a row opens. */
    const val KIND_MODELS = "models"
    /** #1777 a card with a title and a description: no target, not greyed (the planned-integration pages of Sim2Real). */
    const val KIND_INFO = "info"
    /** #1777 a card that opens another section / sub-page of this app (the Home overview). */
    const val KIND_NAV = "nav"
    /** #2511 a chosen model drawn in 3D on the page itself. */
    const val KIND_VIEWER = "viewer"
    /** #2511 its resolved target drawn inside the app (no browser hand-off). */
    const val KIND_WEB = "web"

    /** The entries declared for [sectionId] in the stacks JSON (empty when the section declares none). */
    fun entries(stacks: String, sectionId: String): List<Entry> {
        return jsonOrNull(stacks)?.arr(sectionId).objects().map { o ->
            Entry(
                kind = o.str("kind", KIND_ENTRY),
                title = o.str("title"),
                subtitle = o.str("subtitle"),
                site = o.str("site"),
                registry = o.str("registry"),
                repo = o.str("repo"),
                path = o.str("path"),
                planned = o.bool("planned"),
                note = o.str("note"),
                library = o.str("library"),
                section = o.str("section"),
                page = o.str("page"),
                tab = o.str("tab"),
                category = o.str("category"),
            )
        }
    }

    /** #2511 the views a page declares, in order of first use; empty when its entries name none. */
    fun tabs(entries: List<Entry>): List<String> = entries.map { it.tab }.filter { it.isNotEmpty() }.distinct()

    /**
     * #2511 [section] with every page that lists models labelled with how many it lists: [categories] is the category of each model of
     * models.json. Pages without a models table keep their label.
     */
    fun counted(section: NavSection, stacks: String, categories: List<String>): NavSection {
        val labels = section.pages.associate { p ->
            val e = entries(stacks, p.id).firstOrNull { it.kind == KIND_MODELS }
            p.id to if (e == null) p.label else p.label + " (" + categories.count { e.category.isEmpty() || it == e.category } + ")"
        }
        return section.copy(
            pages = section.pages.map { it.copy(label = labels.getValue(it.id)) },
            groups = section.groups.map { g -> g.copy(pages = g.pages.map { it.copy(label = labels[it.id] ?: it.label) }) },
        )
    }

    /**
     * Where [e] leads, read from the declared sources baked by app/build.gradle (UI_TARGETS_B64): holds no address itself.
     * A planned entry, an entry with no source, or a source that resolved to nothing answers null: the entry is greyed.
     */
    fun resolve(e: Entry, targets: String): String? {
        if (e.planned) return null
        val t = jsonOrNull(targets) ?: return null
        if (e.site.isNotEmpty()) return t.obj("sites")?.str(e.site)?.takeIf { it.isNotBlank() }
        if (e.registry.isNotEmpty()) return t.obj("registry_sites")?.str(e.registry)?.takeIf { it.isNotBlank() }
        if (e.repo.isNotEmpty()) {
            val base = t.str("repo_base")
            if (base.isBlank()) return null
            return base + e.repo + (if (e.path.isNotEmpty()) "/tree/main/" + e.path else "")
        }
        return null
    }
}
