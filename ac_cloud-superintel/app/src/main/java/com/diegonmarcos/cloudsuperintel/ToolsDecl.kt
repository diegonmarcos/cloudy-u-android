package com.diegonmarcos.cloudsuperintel

import org.json.JSONArray
import org.json.JSONObject

/** #2503 One page of the Tools section: [kind] is the Cloud Tools section it draws, or "link" for one that opens in Cloud Tools. */
data class ToolsEntry(val id: String, val kind: String, val label: String, val icon: String, val link: CodeLink)

/**
 * #2503 The Tools section, generated from Cloud Tools' own nav declaration (tools/derive-tools-pages.py): [app] is Cloud Tools'
 * application id, [mlPages] which Cloud Store group each MLs page lists, [entries] one per Cloud Tools bar page.
 */
data class ToolsDecl(val app: String, val mlPages: Map<String, String>, val entries: List<ToolsEntry>) {
    /** The pages that open in Cloud Tools, as links with their sub-pages. */
    val links: CodeLinks get() = CodeLinks(app, entries.filter { it.kind == KIND_LINK }.map { it.link })

    companion object {
        const val KIND_MODELS = "models"
        const val KIND_MLS = "mls"
        const val KIND_APPS = "apps"
        const val KIND_LINK = "link"

        /** From the baked ui.sections array; empty when unreadable. */
        fun fromSections(sectionsJson: String): ToolsDecl = runCatching {
            val sections = JSONArray(sectionsJson)
            val tools = (0 until sections.length()).map { sections.getJSONObject(it) }.first { it.optString("id") == Decl.SECTION_TOOLS }
            val groups = tools.getJSONObject("ml_pages")
            ToolsDecl(
                tools.getString("link_app"),
                groups.keys().asSequence().associateWith { groups.getString(it) },
                objects(tools, "pages").map { p ->
                    ToolsEntry(p.getString("id"), p.getString("kind"), p.getString("label"), p.getString("icon"), link(p, objects(p, "links").map { link(it, emptyList()) }))
                },
            )
        }.getOrDefault(ToolsDecl("", emptyMap(), emptyList()))

        private fun link(o: JSONObject, children: List<CodeLink>) = CodeLink(o.getString("id"), o.getString("label"), o.getString("icon"), o.getString("link"), children)

        private fun objects(o: JSONObject, key: String): List<JSONObject> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
    }
}
