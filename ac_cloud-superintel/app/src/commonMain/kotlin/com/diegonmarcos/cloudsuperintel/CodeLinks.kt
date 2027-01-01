package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.json.*

/** #2503 One declared deep link of the Code section: a Cloud Code page, and its sub-pages in [children]. */
data class CodeLink(val id: String, val label: String, val icon: String, val link: String, val children: List<CodeLink>)

/** #2503 The Code section: [app] is Cloud Code's application id, [pages] one link per Cloud Code top-nav entry. */
data class CodeLinks(val app: String, val pages: List<CodeLink>) {
    companion object {
        /** From the baked ui.sections array; empty when unreadable. */
        fun fromSections(sectionsJson: String): CodeLinks = runCatching {
            val sections = JSONArray(sectionsJson)
            val code = (0 until sections.length()).map { sections.getJSONObject(it) }.first { it.optString("id") == Decl.SECTION_CODE }
            CodeLinks(code.getString("link_app"), links(code, "pages"))
        }.getOrDefault(CodeLinks("", emptyList()))

        private fun links(o: JSONObject, key: String): List<CodeLink> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }.map {
                CodeLink(it.getString("id"), it.getString("label"), it.getString("icon"), it.getString("link"), links(it, "links"))
            }
        }
    }
}
