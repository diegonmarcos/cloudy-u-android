package app.sterna.core.data.db

import android.database.Cursor
import androidx.room.RoomDatabase
import androidx.sqlite.db.SimpleSQLiteQuery
import app.sterna.core.data.mail.PendingOps

/**
 * #2064 step 3: [PendingOps.Sql] on Room's own connection. [tx] is Room's transaction, so the visible change and the
 * op commit together and Room's invalidation tracker re-runs the observed list queries when it ends. Called off the main
 * thread only (Room asserts it).
 */
class RoomOpsSql(private val db: RoomDatabase) : PendingOps.Sql {
    override fun <T> tx(block: () -> T): T = db.runInTransaction(java.util.concurrent.Callable { block() })

    override fun exec(sql: String, vararg args: Any?) {
        db.openHelper.writableDatabase.execSQL(sql, args.map(::bindable).toTypedArray())
    }

    override fun rows(sql: String, vararg args: Any?): List<Map<String, Any?>> =
        db.query(SimpleSQLiteQuery(sql, args.map(::bindable).toTypedArray())).use { c ->
            val out = ArrayList<Map<String, Any?>>(c.count.coerceAtLeast(0))
            while (c.moveToNext()) {
                val row = HashMap<String, Any?>(c.columnCount * 2)
                for (i in 0 until c.columnCount) {
                    row[c.getColumnName(i)] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> c.getString(i)
                    }
                }
                out += row
            }
            out
        }

    private fun bindable(v: Any?): Any? = when (v) {
        is Boolean -> if (v) 1L else 0L
        is Int -> v.toLong()
        else -> v
    }
}
