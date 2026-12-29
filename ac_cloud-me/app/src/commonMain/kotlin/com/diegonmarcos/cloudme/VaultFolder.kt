package com.diegonmarcos.cloudme

import kotlinx.serialization.json.JsonObject

/** One vault folder as a Tasks chip (#1398): its cleaned [label], its [notes] (note names, never content) and, on a `sub` row (Library), its own sub-folders. */
data class VaultFolder(val page: String, val num: String, val label: String, val path: String, val notes: List<String>, val children: List<VaultFolder>)

/** One row of the Tasks bar: Inboxes, Backlogs, RoadMaps, Library (Projects is Lnktree's Proj group, baked by app/build.gradle). */
data class VaultRow(val id: String, val label: String, val chips: List<VaultFolder>)

/** #2475 where the private vault documents stand: they are fetched at runtime from cloud-me-api and never ship in the app. */
enum class VaultData(val chip: String, val note: String) {
    LOADING("Loading…", "Loading your vault folders from cloud-me-api."),
    READY("No folders", "The vault has no folder for this row."),
    EMPTY("Not synced", "cloud-me-api holds no vault folders yet. Nothing is shown until it does."),
    ERROR("Unavailable", "The vault folders could not be read from cloud-me-api. Check Cloud Account and the network, then retry."),
}

/**
 * #1398 the Tasks rows, read from repos-vault-rows.json (cloud-me-api; rendered by data/regen-vault-rows.py from the notes vault's
 * folder numbers, schema cloud-me-vault-rows/v1). Pure: parse, and find the folder a chip page opens.
 */
object VaultRows {
    const val SCHEMA = "cloud-me-vault-rows/v1"

    /** A wrong schema or malformed text is no rows, never a crash. */
    fun parse(text: String): List<VaultRow> = runCatching {
        val o = parseJson(text) as JsonObject
        if (o.str("_schema") != SCHEMA) return emptyList()
        o.objs("rows").map { r -> VaultRow(r.str("id"), r.str("label"), r.objs("chips").map(::folder)) }
    }.getOrDefault(emptyList())

    private fun folder(o: JsonObject): VaultFolder = VaultFolder(o.str("page"), o.str("num"), o.str("label"), o.str("path"),
        o.list("notes").map { it.text }, o.objs("children").map(::folder))

    /** The chip (or a chip's sub-folder) whose vault path is [path]; null when the vault no longer has it. */
    fun find(rows: List<VaultRow>, path: String): VaultFolder? {
        fun walk(f: VaultFolder): VaultFolder? = if (f.path == path) f else f.children.firstNotNullOfOrNull(::walk)
        return rows.asSequence().flatMap { it.chips }.firstNotNullOfOrNull(::walk)
    }
}
