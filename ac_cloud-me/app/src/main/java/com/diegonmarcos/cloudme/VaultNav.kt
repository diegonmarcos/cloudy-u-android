package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2475 the Tasks chip bar, built on the phone: app/build.gradle bakes each vault row with ONE placeholder page (`vr-<row>`) and no
 * folder name; [expand] puts the rows cloud-me-api served in its place, or labels it with the state there is no data in.
 */
object VaultNav {
    const val PREFIX = "vr-"

    /** [sections] is the baked blob (not modified); the answer is the blob to draw and the vault path of every chip page id. */
    fun expand(sections: JSONArray, rows: List<VaultRow>, state: VaultData): Pair<JSONArray, Map<String, String>> {
        val out = JSONArray(sections.toString())
        val paths = LinkedHashMap<String, String>()
        for (s in (0 until out.length()).map { out.getJSONObject(it) }) {
            val pages = s.optJSONArray("pages")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: continue
            if (pages.none { it.optString("id").startsWith(PREFIX) }) continue
            val next = JSONArray()
            val chipIds = LinkedHashMap<String, List<String>>()
            for (p in pages) {
                val id = p.optString("id")
                if (!id.startsWith(PREFIX)) { next.put(p); continue }
                val chips = rows.firstOrNull { PREFIX + it.id == id }?.chips.orEmpty()
                if (chips.isEmpty()) { next.put(p.put("label", state.chip)); continue }
                chips.forEachIndexed { i, c ->
                    val q = JSONObject().put("id", c.page).put("label", c.label).put("icon", p.optString("icon"))
                    if (i == 0 && p.optBoolean("separator_before")) q.put("separator_before", true)
                    next.put(q); paths[c.page] = c.path
                }
                chipIds[id] = chips.map { it.page }
            }
            s.put("pages", next)
            val groups = s.optJSONArray("groups") ?: continue
            for (g in (0 until groups.length()).map { groups.getJSONObject(it) }) {
                val ids = g.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) } }
                g.put("pages", JSONArray(ids.flatMap { chipIds[it] ?: listOf(it) }))
            }
        }
        return out to paths
    }
}
