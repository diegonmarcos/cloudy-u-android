package com.diegonmarcos.superapp.appstore

import kotlinx.serialization.json.JsonObject

/**
 * #1791 THE Store's own app catalogue (assets/store-catalogue.json): one row per package, the one list every Search > Phone page filters.
 * Pure parsing, shared by the APK and the web build, so a JVM test proves nothing was dropped. A row keeps EVERY string field it was given
 * ([Entry.attrs]); the filter rows (id, field, label and values of each chip) are data too, so Kotlin names no chip label.
 */
object StoreCatalogue {
    const val ASSET = "store-catalogue.json"

    class Value(val id: String, val label: String, val meaning: String = "")
    /** One filter row: [field] is the entry attribute it tests; its chips are "all" then [values]. */
    class Row(val id: String, val field: String, val label: String, val values: List<Value>)
    class Entry(val attrs: Map<String, String>) {
        fun get(field: String): String = attrs[field].orEmpty()
        val pkg get() = get("pkg")
        val name get() = get("name").ifBlank { pkg }
        val developer get() = get("developer")
        val icon get() = get("icon")
        val storeUrl get() = get("store_url")
        val apk get() = get("apk")
    }
    class Catalogue(val rows: List<Row>, val entries: List<Entry>, val allLabel: String, val tiers: List<Value>, val problems: List<String> = emptyList())

    val EMPTY = Catalogue(emptyList(), emptyList(), "", emptyList())

    /** Parses the asset; never throws: a bad document is an empty catalogue that says why. */
    fun parse(text: String?): Catalogue {
        if (text.isNullOrBlank()) return Catalogue(emptyList(), emptyList(), "", emptyList(), listOf("empty"))
        val root = jsonDocument(text) ?: return Catalogue(emptyList(), emptyList(), "", emptyList(), listOf("not JSON"))
        val rows = ArrayList<Row>(); val entries = ArrayList<Entry>(); val problems = ArrayList<String>()
        for (o in root.objects("filters")) {
            val id = o.str("id").trim()
            val vs = o.objects("values").map { x -> Value(x.str("id"), x.str("label").ifBlank { x.str("id") }) }
            if (id.isNotEmpty() && rows.none { it.id == id }) rows += Row(id, o.str("field").ifBlank { id }, o.str("label").ifBlank { id }, vs)
        }
        root.arr("apps").forEachIndexed { i, el ->
            val o = el as? JsonObject ?: return@forEachIndexed
            val pkg = o.str("pkg").trim()
            if (pkg.isEmpty() || entries.any { it.pkg == pkg }) problems += "entry ${i + 1}: no package or duplicate"
            else entries += Entry(o.keys.associateWith { k -> o.str(k) })
        }
        val tiers = root.objects("play_integrity_tiers").map { Value(it.str("id"), it.str("label"), it.str("meaning")) }
        return Catalogue(rows, entries, root.str("all_label").ifBlank { "All" }, tiers, problems)
    }
}
