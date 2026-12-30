package com.diegonmarcos.cloudme

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

// The outline, the declaration and the open/closed model are commonMain (RepoTreeModel.kt); this is what only Android has.

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun RepoTreeConfig.Companion.parse(o: JSONObject): RepoTreeConfig = parse(parseJson(o.toString()) as kotlinx.serialization.json.JsonObject)

/** The baked declaration (BuildConfig.UI_REPO_TREE_B64); fail-soft to "no Proj tree". */
val RepoTreeConfig.Companion.baked: RepoTreeConfig by lazy {
    runCatching { RepoTreeConfig.parse(JSONObject(String(Base64.decode(BuildConfig.UI_REPO_TREE_B64, Base64.DEFAULT)))) }
        .getOrDefault(RepoTreeConfig("", "repos.outline.json", emptyList(), emptyMap()))
}

/** The persisted expansion state: one string set in the SharedPreferences store `repo_tree` (declared in fleet-config.json). */
class RepoTreeStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("repo_tree", Context.MODE_PRIVATE)
    fun load(): Set<String> = prefs.getStringSet(KEY, emptySet())?.toSet() ?: emptySet()
    fun save(expanded: Set<String>) { prefs.edit().putStringSet(KEY, expanded.toSet()).apply() }
    companion object { const val KEY = "expanded" }
}
