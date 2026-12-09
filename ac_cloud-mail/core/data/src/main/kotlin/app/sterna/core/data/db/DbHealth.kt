package app.sterna.core.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * #2064 step 1: the health of `sterna.db`, recorded where a rebuilt database cannot erase it (SharedPreferences
 * `mail_db_health`), and the salvage that replaces Room's "delete the file" on damage.
 *
 * Every line also goes to logcat (tag [TAG]) and to the #1925 mail log ring, without message data.
 */
object DbHealth {
    const val TAG = "MailDbHealth"
    const val PREFS = "mail_db_health"

    /** #2064 step 11: the weekly integrity check's report line (counts only), next to the open-time checks. */
    fun recordWeekly(context: android.content.Context, line: String) {
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString("weekly_check", line)
            .putLong("weekly_check_at", System.currentTimeMillis())
            .apply()
    }
    const val DB_NAME = "sterna.db"
    const val SALVAGE_PREFIX = "intent-salvage-"
    const val QUARANTINE_DIR = "quarantine"
    /** Set when the open-time quick_check failed: the next process start salvages before Room opens the file. */
    const val KEY_SALVAGE_NEXT_OPEN = "salvage_next_open"
    /** quick_check runs this long after the open, so it never competes with the first paint (#1952). */
    const val QUICK_CHECK_DELAY_MS = 5_000L

    fun log(message: String) {
        runCatching { android.util.Log.i(TAG, message) }
        runCatching { com.diegonmarcos.superapp.fleetendpoints.errors.ErrorLog.shared.log("db", message) }
    }

    fun record(context: Context, key: String, value: String) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(key, value).putLong("${key}_ms", System.currentTimeMillis()).commit()
        }
    }

    fun read(context: Context): Map<String, String> = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapValues { it.value.toString() }
    }.getOrDefault(emptyMap())

    /**
     * WAL + `synchronous=FULL` on the connection Room writes through (this file holds unsent mail and, from #2064
     * step 3, pending actions). Read back and recorded, so the walk can prove what the platform kept.
     */
    fun applyDurability(context: Context, db: SupportSQLiteDatabase) {
        runCatching { db.query("PRAGMA synchronous = FULL").use { it.moveToFirst() } }
        val sync = runCatching { db.query("PRAGMA synchronous").use { if (it.moveToFirst()) it.getInt(0) else -1 } }.getOrDefault(-1)
        val journal = runCatching { db.query("PRAGMA journal_mode").use { if (it.moveToFirst()) it.getString(0) else "?" } }.getOrDefault("?")
        record(context, "synchronous", sync.toString())
        record(context, "journal_mode", journal)
        log("open synchronous=$sync journal_mode=$journal")
    }

    /** `PRAGMA quick_check(1)` off the opening thread, after the first paint; a failure arms the salvage of the next start. */
    fun scheduleQuickCheck(context: Context, db: SupportSQLiteDatabase) {
        val t = Thread({
            runCatching { Thread.sleep(QUICK_CHECK_DELAY_MS) }
            val started = System.nanoTime()
            val result = runCatching { db.query("PRAGMA quick_check(1)").use { if (it.moveToFirst()) it.getString(0) else "?" } }
                .getOrElse { "error:${it.javaClass.simpleName}" }
            val ms = (System.nanoTime() - started) / 1_000_000
            record(context, "quick_check", result)
            record(context, "quick_check_ms_taken", ms.toString())
            log("quick_check result=$result ms=$ms")
            if (result != "ok" && !result.startsWith("error:IllegalState")) {
                runCatching {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SALVAGE_NEXT_OPEN, true).commit()
                }
            }
        }, "mail-db-quick-check")
        t.isDaemon = true
        t.priority = Thread.MIN_PRIORITY
        t.start()
    }

    /**
     * Run before Room opens the file: decide with [DbOpenPlanner] and salvage when no safe path exists. Returns the
     * plan taken. Never deletes a file it could not first copy aside.
     */
    fun guardBeforeOpen(context: Context, head: Int, steps: List<Pair<Int, Int>>): DbOpenPlan {
        val file = context.getDatabasePath(DB_NAME)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val armed = prefs.getBoolean(KEY_SALVAGE_NEXT_OPEN, false)
        if (!file.exists()) return DbOpenPlan.CREATE
        var corrupt = false
        val version: Int? = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
        } catch (e: SQLiteDatabaseCorruptException) {
            corrupt = true; null
        } catch (e: RuntimeException) {
            // Locked, no permission, transient: not a reason to touch the file. Room opens it as usual.
            log("guard could not read the version: ${e.javaClass.simpleName}")
            return DbOpenPlan.OPEN
        }
        val plan = if (armed) DbOpenPlan.SALVAGE else DbOpenPlanner.plan(version, head, steps, corrupt)
        if (plan == DbOpenPlan.SALVAGE) {
            val reason = when {
                armed -> "quick_check"
                corrupt -> "corrupt"
                version != null && version > head -> "downgrade:$version>$head"
                else -> "no-migration-path:$version->$head"
            }
            if (salvage(context, file, version, reason)) {
                prefs.edit().putBoolean(KEY_SALVAGE_NEXT_OPEN, false).commit()
            }
        }
        return plan
    }

    /**
     * Copy `sterna.db*` to `databases/quarantine/<ts>/`, export the intent rows from the COPY to
     * `files/intent-salvage-<ts>.json`, then remove the original so Room creates a fresh file. The import happens in
     * the open callback ([importPending]). Returns false (and leaves the file alone) if the copy failed.
     */
    fun salvage(context: Context, file: File, version: Int?, reason: String): Boolean {
        val ts = System.currentTimeMillis()
        val qdir = File(file.parentFile, "$QUARANTINE_DIR/$ts")
        val copied = runCatching {
            qdir.mkdirs()
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                val src = File(file.path + suffix)
                if (src.exists()) src.copyTo(File(qdir, src.name), overwrite = true)
            }
            true
        }.getOrDefault(false)
        if (!copied) { log("salvage aborted: copy to quarantine failed, reason=$reason"); return false }
        val copy = File(qdir, file.name)
        val exported = runCatching {
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                IntentSalvage.export(PlatformPort(db), version, reason, ts)
            }
        }.getOrElse {
            log("salvage export failed: ${it.javaClass.simpleName}")
            IntentSalvage.Exported(kotlinx.serialization.json.buildJsonObject {
                put("format", kotlinx.serialization.json.JsonPrimitive(1)); put("reason", kotlinx.serialization.json.JsonPrimitive(reason))
                put("exportError", kotlinx.serialization.json.JsonPrimitive(it.javaClass.simpleName))
            }, 0, 0, IntentSalvage.INTENT_TABLES)
        }
        File(context.filesDir, "$SALVAGE_PREFIX$ts.json").writeText(IntentSalvage.encode(exported.json))
        SQLiteDatabase.deleteDatabase(file)
        record(context, "last_salvage", "$reason rows=${exported.rows} unread=${exported.unreadRows} tables_unread=${exported.unreadTables.joinToString(",")}")
        log("salvage reason=$reason version=$version rows=${exported.rows} unreadRows=${exported.unreadRows} quarantine=${qdir.name}")
        return true
    }

    /** Import every pending salvage file into the fresh database; the file is kept, renamed by outcome (nothing is lost). */
    fun importPending(context: Context, db: SupportSQLiteDatabase) {
        val files = context.filesDir.listFiles { f -> f.name.startsWith(SALVAGE_PREFIX) && f.name.endsWith(".json") &&
            !f.name.endsWith(".imported.json") && !f.name.endsWith(".partial.json") } ?: return
        for (f in files.sortedBy { it.name }) {
            val result = runCatching { IntentSalvage.import(SupportPort(db), IntentSalvage.decode(f.readText())) }
            val outcome = result.getOrNull()
            val suffix = if (outcome != null && outcome.failed == 0) ".imported.json" else ".partial.json"
            f.renameTo(File(f.parentFile, f.name.removeSuffix(".json") + suffix))
            record(context, "last_import", outcome?.toString() ?: "error:${result.exceptionOrNull()?.javaClass?.simpleName}")
            log("salvage import ${f.name} -> $outcome")
        }
    }

    /** [IntentSalvage.Port] over the platform API, for the quarantined copy. */
    private class PlatformPort(private val db: SQLiteDatabase) : IntentSalvage.Port {
        override fun tables(): Set<String> = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        override fun columns(table: String): List<String> = db.rawQuery("PRAGMA table_info(`$table`)", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        override fun rowIds(table: String): List<Long> = db.rawQuery("SELECT rowid FROM `$table`", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
        override fun row(table: String, rowId: Long): Map<String, Any?>? =
            db.rawQuery("SELECT * FROM `$table` WHERE rowid = ?", arrayOf(rowId.toString())).use { cursorRow(it) }
        override fun insertOrIgnore(table: String, row: Map<String, Any?>): Boolean = error("the quarantined copy is read only")
    }

    /** [IntentSalvage.Port] over the fresh Room database, for the import. */
    private class SupportPort(private val db: SupportSQLiteDatabase) : IntentSalvage.Port {
        override fun tables(): Set<String> = db.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        override fun columns(table: String): List<String> = db.query("PRAGMA table_info(`$table`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        override fun rowIds(table: String): List<Long> = db.query("SELECT rowid FROM `$table`").use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
        override fun row(table: String, rowId: Long): Map<String, Any?>? =
            db.query("SELECT * FROM `$table` WHERE rowid = ?", arrayOf<Any?>(rowId)).use { cursorRow(it) }
        override fun insertOrIgnore(table: String, row: Map<String, Any?>): Boolean {
            if (row.isEmpty()) return false
            val cols = row.keys.toList()
            val sql = IntentSalvage.insertSql(table, cols)
            val before = db.query("SELECT total_changes()").use { it.moveToFirst(); it.getLong(0) }
            db.execSQL(sql, cols.map { row[it] }.toTypedArray())
            val after = db.query("SELECT total_changes()").use { it.moveToFirst(); it.getLong(0) }
            return after > before
        }
    }

    private fun cursorRow(c: android.database.Cursor): Map<String, Any?>? {
        if (!c.moveToFirst()) return null
        return buildMap {
            for (i in 0 until c.columnCount) {
                put(c.getColumnName(i), when (c.getType(i)) {
                    android.database.Cursor.FIELD_TYPE_NULL -> null
                    android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    android.database.Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                    android.database.Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                    else -> c.getString(i)
                })
            }
        }
    }
}
