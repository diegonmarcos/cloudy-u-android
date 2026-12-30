package com.diegonmarcos.cloudnews

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** data/source-decl.json and the user's switches over it (sd.prefs), as sources-decl.js reads them. */

data class SourceDeclRow(
    val id: String, val area: String, val label: String, val method: String, val actor: String, val enabled: Boolean, val how: String,
)

data class SourceDecls(val sources: List<SourceDeclRow>, val errors: List<String>) {
    fun section(area: String, method: String) = sources.filter { it.area == area && it.method == method }
}

private val AREAS = listOf("media", "events", "news")
private val METHODS = listOf("apify", "direct")
val ACTOR_ID = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

/** A bad row is an error and is dropped, never half-used. */
fun parseSourceDecls(json: String): SourceDecls {
    val errors = mutableListOf<String>()
    val rows = mutableListOf<SourceDeclRow>()
    val raw = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return SourceDecls(rows, listOf("not JSON"))
    val list = raw.asObject()["sources"].arr()
    if (list.isEmpty()) return SourceDecls(rows, listOf("no sources[]"))
    val seen = mutableSetOf<String>()
    list.forEachIndexed { i, element ->
        val s = element.asObject()
        val id = s["id"].str()
        val where = "sources[$i]" + if (id.isEmpty()) "" else " $id"
        val area = s["area"].str()
        val method = s["method"].str()
        val why = when {
            id.isEmpty() -> "no id"
            area !in AREAS -> "area $area is not ${AREAS.joinToString("|")}"
            method !in METHODS -> "method $method is not ${METHODS.joinToString("|")}"
            method == "apify" && !ACTOR_ID.matches(s["actor"].str()) -> "an apify source needs an actor id user/name"
            !seen.add("$area:$id") -> "declared twice in $area"
            else -> null
        }
        if (why != null) errors += "$where: $why"
        else rows += SourceDeclRow(id, area, s["label"].str().ifEmpty { id }, method, s["actor"].str(), s["enabled"].str() != "false", s["how"].str())
    }
    return SourceDecls(rows, errors)
}

private fun prefsOf(stored: String?): JsonObject = runCatching { Json.parseToJsonElement(stored.orEmpty()).asObject() }.getOrDefault(JsonObject(emptyMap()))

fun sourceActor(stored: String?, id: String): String = prefsOf(stored)["actors"].asObject()[id].str()

fun sourceOn(stored: String?, row: SourceDeclRow): Boolean = prefsOf(stored)["enabled"].asObject()[row.id].str().toBooleanStrictOrNull() ?: row.enabled

/** May a picker offer this source? Declared enabled and switched on; an undeclared id stays offered. */
fun sourceOffered(decls: SourceDecls, stored: String?, area: String, id: String): Boolean {
    val row = decls.sources.firstOrNull { it.area == area && it.id == id } ?: return true
    return row.enabled && sourceOn(stored, row)
}

private fun prefsWith(stored: String?, key: String, change: (MutableMap<String, kotlinx.serialization.json.JsonElement>) -> Unit): String {
    val all = prefsOf(stored).toMutableMap()
    all.getOrPut("enabled") { JsonObject(emptyMap()) }
    all.getOrPut("actors") { JsonObject(emptyMap()) }
    all[key] = JsonObject(all[key].asObject().toMutableMap().also(change))
    return JsonObject(all).toString()
}

fun sourceSwitched(stored: String?, id: String, on: Boolean): String = prefsWith(stored, "enabled") { it[id] = JsonPrimitive(on) }

/** A blank actor removes the override. */
fun sourceActorSet(stored: String?, id: String, actor: String): String =
    prefsWith(stored, "actors") { if (actor.isEmpty()) it.remove(id) else it[id] = JsonPrimitive(actor) }
