package com.diegonmarcos.superapp.fleetdata

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2336 the fleet dataset `ml-catalog` (data/fleet/ml-catalog.json): the ONE row model Cloud SI's Specialists and Cloud C3's
 * AGI > Models pages both draw, so the two can never list different models. Plain Kotlin; no data of its own.
 */
data class MlRow(
    val id: String, val tier: String, val category: String, val kind: String, val label: String, val description: String,
    val task: String, val sizeBytes: Long?, val runtime: String, val licence: String, val where: String, val group: String,
    val role: String, val apps: List<String>, val source: String, val pkg: String, val asset: String, val version: String,
) {
    val kindLabel: String get() = when (kind) {
        GATEWAY -> "Gateway expert"
        LOCAL -> "Local lib"
        BUILD_TIME -> "Build-time"
        REFERENCE -> "Reference"
        else -> kind
    }
    val runsOn: String get() = when (where) { "both" -> "gateway + phone"; else -> where }

    companion object {
        const val GATEWAY = "gateway-expert"
        const val LOCAL = "local-lib"
        const val BUILD_TIME = "build-time"
        const val REFERENCE = "reference"
    }
}

data class MlEndpoint(val id: String, val mesh: String, val public: String, val policy: String, val health: String)

class MlCatalog(val categories: List<String>, val endpoints: List<MlEndpoint>, val rows: List<MlRow>) {
    fun tier(tier: String): List<MlRow> = rows.filter { it.tier == tier }

    /**
     * The page's groups: the catalogue's categories in their declared order, then the build-time libs under their own group;
     * an empty group is not listed, and a row of an undeclared category keeps a group of its own (nothing is dropped).
     */
    fun groups(rows: List<MlRow>): List<Pair<String, List<MlRow>>> {
        val (built, rest) = rows.partition { it.kind == MlRow.BUILD_TIME }
        val order = categories + rest.map { it.category }.filter { it !in categories }.distinct()
        return (order.map { c -> c to rest.filter { it.category == c } } + (BUILD_TIME_GROUP to built)).filter { it.second.isNotEmpty() }
    }

    companion object {
        const val DATASET = "ml-catalog"
        const val BUILD_TIME_GROUP = "Build-time libs"

        fun parse(text: String): MlCatalog {
            val o = Json.parseToJsonElement(text) as JsonObject
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty()
            val rows = o.list("rows").map { it as JsonObject }.map { r ->
                val install = r["install"] as? JsonObject ?: JsonObject(emptyMap())
                MlRow(
                    id = r.s("id"), tier = r.s("tier"), category = r.s("category"), kind = r.s("kind"), label = r.s("label"),
                    description = r.s("description"), task = r.s("task"), sizeBytes = (r["size_bytes"] as? JsonPrimitive)?.longOrNull,
                    runtime = r.s("runtime"), licence = r.s("licence"), where = r.s("where"), group = r.s("group"), role = r.s("role"),
                    apps = r.list("apps").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                    source = install.s("source"), pkg = install.s("package"), asset = install.s("asset"), version = install.s("version_name"),
                )
            }
            require(rows.isNotEmpty()) { "ml-catalog has no rows" }
            return MlCatalog(
                o.list("categories").mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                o.list("endpoints").map { it as JsonObject }.map { MlEndpoint(it.s("id"), it.s("mesh"), it.s("public"), it.s("policy"), it.s("health")) },
                rows,
            )
        }
    }
}
