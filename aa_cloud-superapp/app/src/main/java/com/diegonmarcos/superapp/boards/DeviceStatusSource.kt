package com.diegonmarcos.superapp.boards

import android.content.Context

/**
 * #2017 THE one table behind Network, Device, Battery and Data: Notify > Boards owns it, and the home status bar's tap dropdowns
 * (system/StatusDropdowns.kt) read it from here, so no surface keeps a second field list. A section's rows are the Resources
 * rows ([ResourcesProvider], the board's historic fields) first, then every row the status bar dropdown group of the same
 * name carries that has no row of that label yet (nothing the dropdown showed is lost in the move, nothing is listed twice).
 * Pure merge ([merge]) is unit-tested; the reads are the platform's and never a placeholder.
 */
object DeviceStatusSource {
    /** The Boards pages and the table sections each one draws, in order. The union is every section of the old Resources board plus the dropdown's. */
    val BOARDS: Map<String, List<String>> = linkedMapOf(
        "battery" to listOf("battery", "capacity"),
        "network" to listOf("network"),
        "device" to listOf("device", "soc", "gpu", "display", "memory", "cpu", "sensors"),
        "data" to listOf("storage", "data"),
    )

    /** Dropdown group ids that name a section under another id. */
    val DROPDOWN_ALIAS: Map<String, String> = mapOf("battery_live" to "battery")

    /** Every section the table answers. */
    val SECTIONS: List<String> = (ResourcesProvider.SECTIONS + BOARDS.values.flatten() + "graphics").distinct()

    fun sectionOf(id: String): String = DROPDOWN_ALIAS[id] ?: id

    /** The board a section is drawn on (null: only the dropdown draws it). */
    fun boardOf(section: String): String? = BOARDS.entries.firstOrNull { section in it.value }?.key

    /** [primary] rows, then each of [extra] whose label (case-insensitive) is not in it yet. */
    fun merge(primary: List<ResRow>, extra: List<ResRow>): List<ResRow> {
        val seen = primary.map { it.label.lowercase() }.toMutableSet()
        return primary + extra.filter { seen.add(it.label.lowercase()) }
    }

    /** The system dropdown's own lines of [section] (empty for a section only the board has). */
    internal fun dropdownRows(ctx: Context, section: String): List<ResRow> = runCatching {
        val g = com.diegonmarcos.superapp.system.SystemGroups
        when (section) {
            "memory" -> g.memory(ctx); "storage" -> g.storage(ctx); "cpu" -> g.cpu(ctx); "graphics" -> g.graphics(ctx)
            "device" -> g.device(ctx); "soc" -> g.soc(ctx); "gpu" -> g.gpu(ctx); "display" -> g.display(ctx)
            "capacity" -> g.capacity(ctx); "battery" -> g.battery(ctx)
            else -> emptyList()
        }.map { ResRow(it.label, it.value) }
    }.getOrDefault(emptyList())

    /** The rows of [id] (a section, or a dropdown group id): ONE answer for the board card and the dropdown group. */
    fun read(ctx: Context, id: String): List<ResRow> {
        val section = sectionOf(id)
        return merge(ResourcesProvider.read(ctx, section), dropdownRows(ctx, section)).filter { it.value.isNotBlank() }
    }
}
