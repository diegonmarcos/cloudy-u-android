package app.sterna.core.data.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * #2064 step 1: the rows of `sterna.db` that cannot be fetched from the server again, carried across a database that
 * has to be rebuilt (a damaged page, a hole in the migration ladder, a downgrade).
 *
 * Export reads each row on its own (`WHERE rowid = ?`), so one damaged page costs the rows on it, not the table, and
 * a table that cannot be read at all costs that table, not the others. Import intersects the exported columns with the
 * columns of the fresh table (an older file has fewer columns; the fresh table's defaults fill the rest) and inserts
 * with `OR IGNORE`, so a second import of the same file adds nothing.
 */
object IntentSalvage {
    /** The intent tables, in import order. The server mirror (emails, bodies, mailboxes, FTS) is re-projected instead. */
    val INTENT_TABLES: List<String> = listOf(
        "outbox", "local_drafts", "scheduled_sends", "snoozed", "purge_snapshot", "mailbox_uidvalidity", "recent_contacts",
        // #2064 step 3: user actions not yet on the server are intent too.
        "pending_ops",
    )

    /** The plain SQLite access salvage needs; the app binds it to the platform API, the JVM tests to JDBC. */
    interface Port {
        fun tables(): Set<String>
        fun columns(table: String): List<String>
        fun rowIds(table: String): List<Long>
        /** One row by rowid, or null when it cannot be read. */
        fun row(table: String, rowId: Long): Map<String, Any?>?
        /** True when a row was inserted (false for a duplicate ignored by `OR IGNORE`). */
        fun insertOrIgnore(table: String, row: Map<String, Any?>): Boolean
    }

    data class Exported(val json: JsonObject, val rows: Int, val unreadRows: Int, val unreadTables: List<String>)
    data class Imported(val inserted: Int, val duplicates: Int, val failed: Int)

    private val json = Json { prettyPrint = false }

    fun export(port: Port, fileVersion: Int?, reason: String, nowMs: Long): Exported {
        var rows = 0
        var unread = 0
        val unreadTables = mutableListOf<String>()
        val present = runCatching { port.tables() }.getOrElse { emptySet() }
        val tables = buildJsonObject {
            for (table in INTENT_TABLES) {
                if (table !in present) continue
                val ids = runCatching { port.rowIds(table) }.getOrNull()
                if (ids == null) { unreadTables += table; continue }
                put(table, buildJsonArray {
                    for (id in ids) {
                        val r = runCatching { port.row(table, id) }.getOrNull()
                        if (r == null) { unread++; continue }
                        add(rowToJson(r)); rows++
                    }
                })
            }
        }
        val out = buildJsonObject {
            put("format", 1)
            fileVersion?.let { put("fileVersion", it) }
            put("reason", reason)
            put("exportedMs", nowMs)
            put("tables", tables)
        }
        return Exported(out, rows, unread, unreadTables)
    }

    fun import(port: Port, salvage: JsonObject): Imported {
        var inserted = 0
        var dupes = 0
        var failed = 0
        val tables = salvage["tables"]?.jsonObject ?: return Imported(0, 0, 0)
        val present = port.tables()
        for (table in INTENT_TABLES) {
            val rows = tables[table]?.jsonArray ?: continue
            if (table !in present) { failed += rows.size; continue }
            val cols = port.columns(table).toSet()
            for (r in rows) {
                val row = jsonToRow(r.jsonObject).filterKeys { it in cols }
                val ok = runCatching { port.insertOrIgnore(table, row) }
                when {
                    ok.isFailure -> failed++
                    ok.getOrThrow() -> inserted++
                    else -> dupes++
                }
            }
        }
        return Imported(inserted, dupes, failed)
    }

    /** The one insert both ports run: `OR IGNORE`, so a second import of the same salvage adds nothing. */
    fun insertSql(table: String, cols: List<String>): String =
        "INSERT OR IGNORE INTO `$table` (${cols.joinToString(", ") { "`$it`" }}) VALUES (${cols.joinToString(", ") { "?" }})"

    fun encode(o: JsonObject): String = json.encodeToString(JsonObject.serializer(), o)
    fun decode(s: String): JsonObject = json.parseToJsonElement(s).jsonObject

    private const val BLOB_KEY = "\$b64"

    private fun rowToJson(r: Map<String, Any?>): JsonObject = buildJsonObject {
        for ((k, v) in r) put(k, valueToJson(v))
    }

    private fun valueToJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is ByteArray -> buildJsonObject { put(BLOB_KEY, Base64.getEncoder().encodeToString(v)) }
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(if (v) 1 else 0)
        else -> JsonPrimitive(v.toString())
    }

    private fun jsonToRow(o: JsonObject): Map<String, Any?> = o.mapValues { (_, v) -> jsonToValue(v) }

    private fun jsonToValue(v: JsonElement): Any? = when (v) {
        is JsonNull -> null
        is JsonObject -> v[BLOB_KEY]?.jsonPrimitive?.contentOrNull?.let { Base64.getDecoder().decode(it) }
        is JsonArray -> v.toString()
        is JsonPrimitive -> when {
            v.isString -> v.content
            v.longOrNull != null -> v.longOrNull
            v.doubleOrNull != null -> v.doubleOrNull
            v.booleanOrNull != null -> if (v.booleanOrNull == true) 1L else 0L
            else -> v.content
        }
    }
}
