package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** #2469 data/storage_decl.json (data/gen_storage_decl.py): the fleet's storage declaration (#2473, fleet-storage/v1) and the declared container mounts. */
object StorageDecl {
    /** One declared storage unit; [facts] is every other declared field as "name: value", so a field added upstream is drawn too. */
    data class StorageUnit(val id: String, val name: String, val group: String, val host: String, val status: String, val facts: List<String>)
    /** An app or a NAS cost option: its title and every other declared field. */
    data class Item(val id: String, val title: String, val facts: List<String>)
    data class Volume(val service: String, val container: String, val host: String, val source: String, val target: String, val kind: String, val readOnly: Boolean)
    data class Decl(val units: List<StorageUnit> = emptyList(), val apps: List<Item> = emptyList(), val options: List<Item> = emptyList(), val volumes: List<Volume> = emptyList())

    /** The declared group each Storage page draws. */
    val PAGE_GROUP: Map<String, String> = mapOf(
        InfraSections.STORAGE to "object-buckets", InfraSections.ST_NAS to "nas-shares", InfraSections.ST_DRIVES to "cloud-drives",
        InfraSections.ST_KERNEL to "kernel-host-disks", InfraSections.ST_VOLUMES to "container-volumes", InfraSections.ST_ENDPOINTS to "endpoint-internal",
    )

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.objs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun shown(e: JsonElement): String = when (e) {
        is JsonNull -> "-"
        is JsonPrimitive -> e.content
        is JsonObject -> e.entries.joinToString(", ") { "${it.key} ${shown(it.value)}" }
        is JsonArray -> e.joinToString(", ") { shown(it) }
    }

    private fun JsonObject.facts(vararg skip: String) = entries.filter { it.key !in skip }.map { "${it.key}: ${shown(it.value)}" }

    private fun item(o: JsonObject) = o.s("label").ifBlank { o.s("name") }.let { Item(o.s("id"), it, o.facts("id", "label", "name")) }

    /** An unreadable document is an empty declaration, and the pages say so. */
    fun parse(text: String): Decl {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return Decl()
        return Decl(
            root.objs("units").map { StorageUnit(it.s("id"), it.s("name"), it.s("group"), it.s("host"), it.s("status"), it.facts("id", "name", "group", "status")) },
            root.objs("apps").map(::item),
            root.objs("options").map(::item),
            root.objs("volumes").map { Volume(it.s("service"), it.s("container"), it.s("host"), it.s("source"), it.s("target"), it.s("kind"), it.s("read_only") == "true") },
        )
    }
}
