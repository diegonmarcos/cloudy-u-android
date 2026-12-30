package com.diegonmarcos.superapp.appstore

/**
 * #1791 Search > Phone's filter rows over the central catalogue ([StoreCatalogue]), pure and JVM-testable. Each row starts with All
 * and holds one pick; the rows combine with AND. The rows themselves (which field, which chips) are the catalogue's `filters`.
 *
 * A live search hit that is not in the catalogue has no category, Play Integrity tier or dimension, so it only passes a row left on All
 * (or a row it can answer: licence from the sources that found it, source from the source that found it).
 */
object StorePhoneFilter {
    const val ALL = "all"

    /** The picks: row id -> value id; a row absent (or [ALL]) is unfiltered. */
    class State(val picks: Map<String, String> = emptyMap()) {
        fun of(row: String): String = picks[row] ?: ALL
        fun with(row: String, value: String): State = State(if (value == ALL) picks - row else picks + (row to value))
        val active: Boolean get() = picks.isNotEmpty()
    }

    fun tag(row: String, value: String) = "store-search:phone-filter:$row:$value"

    /** Does [e] pass every row. */
    fun matches(cat: StoreCatalogue.Catalogue, e: StoreCatalogue.Entry, s: State): Boolean =
        cat.rows.all { r -> val v = s.of(r.id); v == ALL || e.get(r.field) == v }

    fun apply(cat: StoreCatalogue.Catalogue, s: State, exclude: Set<String> = emptySet()): List<StoreCatalogue.Entry> =
        cat.entries.filter { it.pkg !in exclude && matches(cat, it, s) }

    /** The entries a chip would leave given the other rows as they are (the count drawn on the chip). */
    fun count(cat: StoreCatalogue.Catalogue, s: State, row: String, value: String, exclude: Set<String> = emptySet()): Int =
        apply(cat, s.with(row, value), exclude).size

    /** Free-text query over the catalogue itself (name, developer, package), so a listed app is found with no network. */
    fun matchQuery(list: List<StoreCatalogue.Entry>, query: String): List<StoreCatalogue.Entry> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) emptyList() else list.filter { q in it.name.lowercase() || q in it.developer.lowercase() || q in it.pkg.lowercase() }
    }

    /** Entries grouped by the value of the row's field in its declared order, an empty group dropped unless [keepEmpty] (the tiers page keeps every tier), a value no row declares last. */
    fun groupBy(cat: StoreCatalogue.Catalogue, row: String, list: List<StoreCatalogue.Entry>, keepEmpty: Boolean = false): List<Pair<StoreCatalogue.Value, List<StoreCatalogue.Entry>>> {
        val r = cat.rows.firstOrNull { it.id == row } ?: return emptyList()
        val declared = r.values + list.map { it.get(r.field) }.filter { v -> r.values.none { it.id == v } }.distinct().map { StoreCatalogue.Value(it, it.ifBlank { "?" }) }
        return declared.mapNotNull { v -> list.filter { it.get(r.field) == v.id }.takeIf { keepEmpty || it.isNotEmpty() }?.let { v to it } }
    }

    /** The detail line of an entry's tier: what the catalogue says and how sure it is. */
    fun tierLine(cat: StoreCatalogue.Catalogue, e: StoreCatalogue.Entry): String {
        val label = cat.tiers.firstOrNull { it.id == e.get("play_integrity") }?.label ?: e.get("play_integrity")
        return "Play Integrity: $label (${e.get("play_integrity_basis").ifBlank { "unverified" }})" + e.get("note").takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
    }
}
