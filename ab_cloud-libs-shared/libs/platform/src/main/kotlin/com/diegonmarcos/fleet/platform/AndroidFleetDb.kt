package com.diegonmarcos.fleet.platform

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2279 [FleetDb] on Android: one SQLite file per database name, one table of (table, key, value) rows. */
class AndroidFleetDb(context: Context, name: String) : FleetDb {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, "fleetdb-$name.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) { db.execSQL("CREATE TABLE r (t TEXT NOT NULL, k TEXT NOT NULL, v TEXT NOT NULL, PRIMARY KEY (t, k))") }
        override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit
    }

    private suspend fun <T> io(block: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) { block(helper.writableDatabase) }

    override suspend fun get(table: String, key: String): String? = io { db ->
        db.rawQuery("SELECT v FROM r WHERE t = ? AND k = ?", arrayOf(table, key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }

    override suspend fun rows(table: String, prefix: String): List<Pair<String, String>> = io { db ->
        db.rawQuery("SELECT k, v FROM r WHERE t = ?", arrayOf(table)).use { c ->
            buildList { while (c.moveToNext()) if (c.getString(0).startsWith(prefix)) add(c.getString(0) to c.getString(1)) }
        }.sortedBy { it.first }
    }

    override suspend fun put(table: String, rows: Map<String, String>) = io { db ->
        db.beginTransaction()
        try {
            rows.forEach { (key, value) ->
                val row = ContentValues().apply { put("t", table); put("k", key); put("v", value) }
                db.insertWithOnConflict("r", null, row, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun delete(table: String, key: String) { io { db -> db.delete("r", "t = ? AND k = ?", arrayOf(table, key)) } }

    override suspend fun clear(table: String) { io { db -> db.delete("r", "t = ?", arrayOf(table)) } }
}
