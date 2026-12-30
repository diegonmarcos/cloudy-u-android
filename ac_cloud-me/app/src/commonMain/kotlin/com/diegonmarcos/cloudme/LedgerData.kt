package com.diegonmarcos.cloudme

// The ledger records and their pure changes; parsing, JSON and money arithmetic are Android-side extensions (LedgerModel.kt).

/** One typed field of a ledger. [type] is text | money | date | choice | number (plain, e.g. cm or kg) | image (a local photo path). */
data class LedgerField(val id: String, val label: String, val type: String, val options: List<String>, val required: Boolean)

/** One collection of a ledger block: its records are `LedgerData.rows(collection)`. */
data class LedgerDef(
    val collection: String, val title: String, val fields: List<LedgerField>, val empty: String,
    /** Declared read-only rows shown with the user's (the page's own facts); never stored. */
    val builtin: List<Rec> = emptyList(),
    /** Declared proposals: Accept stores one as the user's own record (editable); accepted ones stop showing. */
    val suggestions: List<Rec> = emptyList(),
    /** Non-blank: collection a record can be moved to ("Mark done"), with [moveLabel] on the button. */
    val moveTo: String = "", val moveLabel: String = "",
    /** Non-blank: field set to today's date by the move when the record has none ("Mark done" stamps the done date). */
    val moveStamp: String = "",
    /** #1367 declared records copied into the store ONCE (see [LedgerSeed]); from then on they are the owner's. */
    val seed: List<Rec> = emptyList(),
) {
    companion object
}

/** Every collection of one store. Immutable: each change returns a new value that the caller saves. */
class LedgerData(internal val data: Map<String, List<Rec>> = emptyMap()) {
    fun rows(collection: String): List<Rec> = data[collection].orEmpty()

    fun collections(): Set<String> = data.keys

    /** Adds [values] as a new record with the next free `id` (never reused within a collection). */
    fun added(collection: String, values: Rec): LedgerData {
        val rows = rows(collection)
        val next = (rows.mapNotNull { it["id"]?.removePrefix("r")?.toLongOrNull() }.maxOrNull() ?: 0L) + 1
        return LedgerData(data + (collection to rows + (values + ("id" to "r$next"))))
    }

    fun removed(collection: String, id: String): LedgerData =
        LedgerData(data + (collection to rows(collection).filterNot { it["id"] == id }))

    /** Replaces the record [id] of [collection] with [values] (same id); an unknown id changes nothing. */
    fun replaced(collection: String, id: String, values: Rec): LedgerData =
        LedgerData(data + (collection to rows(collection).map { if (it["id"] == id) values + ("id" to id) else it }))

    /** Moves the record [id] from [from] to the end of [to] (new id there). A non-blank [stampField] that the record
     *  leaves blank gets [today]: marking an item done records when. */
    fun moved(from: String, id: String, to: String, stampField: String = "", today: String = ""): LedgerData {
        val rec = rows(from).firstOrNull { it["id"] == id } ?: return this
        val stamped = if (stampField.isNotBlank() && today.isNotBlank() && rec[stampField].isNullOrBlank()) rec + (stampField to today) else rec
        return removed(from, id).added(to, stamped - "id")
    }

    /** Every collection but [collection]. */
    fun without(collection: String): LedgerData = LedgerData(data - collection)

    companion object
}
