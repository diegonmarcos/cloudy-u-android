package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2482 the fleet's one category tree (data/category_tree.json, a copy of cloudy-u-containers _shared/category-tree.json, baked inside
 * CONTAINER_PROJECTS under "category_tree"). No category is named here.
 */
class CategoryTree(
    val nodes: Map<String, Node>,
    /** taxonomy.category -> node id, in the declared order. */
    val categories: Map<String, String>,
    private val leaf: Map<String, String>,
    private val external: List<Rule>,
    private val jobs: List<Rule>,
) {
    data class Node(val label: String, val parent: String)
    data class Rule(val name: String, val host: String, val image: String, val node: String)

    /** The labels from the root down to node [id]; empty for an unknown id. */
    fun labels(id: String?): List<String> {
        val out = ArrayDeque<String>()
        var at = nodes[id]
        while (at != null && out.size <= nodes.size) { out.addFirst(at.label); at = nodes[at.parent] }
        return out
    }

    /** The path of a declared container: its own leaf, else the node its category maps to. */
    fun path(name: String, category: String): List<String> = labels(leaf[name] ?: categories[category])

    /** A running container no build.json declares that the tree names: an external one (name + host), else a throwaway job (name glob, or image when docker made up the name). */
    fun undeclared(name: String, host: Set<String>, image: String): Rule? =
        external.firstOrNull { it.name == name && it.host in host } ?: jobs.firstOrNull { j ->
            if (j.name.isNotBlank()) name.startsWith(j.name.removeSuffix("*")) && (j.name.endsWith("*") || name == j.name)
            else DOCKER_NAME.matches(name) && image.substringBefore(':') == j.image
        }

    /** The categories whose path goes through [label], in the declared order. */
    fun categoriesUnder(label: String): List<String> = categories.filter { label in labels(it.value) }.keys.toList()

    companion object {
        private val DOCKER_NAME = Regex("[a-z]+_[a-z]+")
        val EMPTY = CategoryTree(emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyList())

        val current: CategoryTree by lazy {
            parse((runCatching { Json.parseToJsonElement(C3Data.document(C3Doc.CONTAINER_PROJECTS)) }.getOrNull() as? JsonObject)?.get("category_tree") as? JsonObject)
        }

        fun parse(text: String): CategoryTree = parse(runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull())

        fun parse(o: JsonObject?): CategoryTree {
            if (o == null) return EMPTY
            fun obj(v: Any?) = v as? JsonObject
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            fun list(k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { obj(it) }
            fun rules(k: String) = list(k).map { Rule(it.s("name"), it.s("host"), it.s("image"), it.s("node")) }
            fun map(k: String) = obj(obj(o["containers"])?.get(k)).orEmpty().mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull.orEmpty() }
            return CategoryTree(list("nodes").associate { it.s("id") to Node(it.s("label"), it.s("parent")) }, map("map"), map("leaf"), rules("external"), rules("jobs"))
        }
    }
}
