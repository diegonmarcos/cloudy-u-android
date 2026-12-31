package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2210 the classification of every declared action (GitHub workflow or Dagu DAG) into Group > Category, READ from the CI taxonomy the CI agent declares
 * (1_cicd/src/data/ci-taxonomy.json, baked as data/ci_taxonomy.json): `groups` (the ordered groups and their categories), `workflows` (repo -> file -> "GROUP/Category"),
 * `dagu` (dag file -> {category, group}). The app never classifies: an action with no entry is [Placed.unclassified], shown as such, and the parity test fails on it.
 */
object ActionTaxonomy {
    data class Placed(val group: String, val category: String, val sub: String = "") {
        val unclassified: Boolean get() = group.isEmpty()
        /** "PIPELINE" -> "Pipeline". */
        val groupWord: String get() = if (group.isEmpty()) UNCLASSIFIED else group.lowercase().replaceFirstChar { it.uppercase() }
    }

    data class Taxonomy(val groups: List<Pair<String, List<String>>>, val workflows: Map<String, Map<String, String>>, val dagu: Map<String, Placed>, val apps: Map<String, Map<String, String>> = emptyMap()) {
        /** The app a per-app Ship or Tests workflow belongs to (the app folder id), "" for a cross-app workflow. */
        fun app(repo: String, file: String): String = apps[repo]?.get(file).orEmpty()
        fun workflow(repo: String, file: String): Placed = workflows[repo]?.get(file)?.let { place(it) } ?: NONE
        fun dag(file: String): Placed = dagu[file] ?: NONE
        private fun place(s: String): Placed = Placed(s.substringBefore('/'), s.substringAfter('/', ""))
        /** The group ids in the declared order. */
        val groupIds: List<String> get() = groups.map { it.first }
    }

    const val UNCLASSIFIED = "Unclassified"
    val NONE = Placed("", UNCLASSIFIED)
    val EMPTY = Taxonomy(emptyList(), emptyMap(), emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String?): Taxonomy {
        val root = runCatching { json.parseToJsonElement(text.orEmpty()) as? JsonObject }.getOrNull() ?: return EMPTY
        fun s(e: kotlinx.serialization.json.JsonElement?) = (e as? JsonPrimitive)?.contentOrNull.orEmpty()
        val groups = (root["groups"] as? JsonObject).orEmpty().map { (g, cats) -> g to (cats as? kotlinx.serialization.json.JsonArray).orEmpty().map { s(it) } }
        val workflows = (root["workflows"] as? JsonObject).orEmpty().mapValues { (_, files) -> (files as? JsonObject).orEmpty().mapValues { s(it.value) } }
        val dagu = (root["dagu"] as? JsonObject).orEmpty().mapValues { (_, v) ->
            val o = v as? JsonObject
            val cat = s(o?.get("category"))
            Placed(cat.substringBefore('/'), cat.substringAfter('/', ""), s(o?.get("group")))
        }
        val apps = (root["apps"] as? JsonObject).orEmpty().mapValues { (_, files) -> (files as? JsonObject).orEmpty().mapValues { s(it.value) } }
        return Taxonomy(groups, workflows, dagu, apps)
    }
}
