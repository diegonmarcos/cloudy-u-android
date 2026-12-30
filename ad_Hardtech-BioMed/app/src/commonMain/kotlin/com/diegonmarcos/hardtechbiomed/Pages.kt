package com.diegonmarcos.hardtechbiomed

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
    /** #1777 a `scene` entry: the id of the scene (a tab of the served content, data/fleet/biomed/content.json) it draws. */
    val scene: String = "",
)

object Pages {
    /** The kinds the renderer draws; test-lnktree-app.sh holds them against the kinds build.json declares. */
    const val KIND_ENTRY = "entry"
    const val KIND_SECTION_TITLE = "section_title"
    const val KIND_HOLDINGS = "holdings"
    const val KIND_ABOUT = "about"
    /** #1777 a 3D scene: the viewer of libs:cad-core with the topics of one tab (BioContent), loaded at run time. */
    const val KIND_SCENE = "scene"

    /** The entries declared for [sectionId] in the stacks JSON (empty when the section declares none). */
    fun entries(stacks: String, sectionId: String): List<Entry> {
        return parseObject(stacks)?.objects(sectionId).orEmpty().map { o ->
            Entry(
                kind = if ("kind" in o) o.str("kind") else KIND_ENTRY,
                title = o.str("title"),
                subtitle = o.str("subtitle"),
                site = o.str("site"),
                registry = o.str("registry"),
                repo = o.str("repo"),
                path = o.str("path"),
                planned = o.bool("planned"),
                note = o.str("note"),
                scene = o.str("scene"),
            )
        }
    }

    /**
     * Where [e] leads, read from the declared sources baked by app/build.gradle (UI_TARGETS_B64): holds no address itself.
     * A planned entry, an entry with no source, or a source that resolved to nothing answers null: the entry is greyed.
     */
    fun resolve(e: Entry, targets: String): String? {
        if (e.planned) return null
        val t = parseObject(targets) ?: return null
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
