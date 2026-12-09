package app.sterna.core.data.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * #2064 step 1: the open helper of `sterna.db`. It is the framework helper with three additions:
 * 1. before the first open, [DbHealth.guardBeforeOpen] salvages a file no migration chain can reach (instead of Room's
 *    destructive fallback, which is no longer configured);
 * 2. on a damaged file, [DbHealth.salvage] copies and exports the intent rows BEFORE the default handler deletes it;
 * 3. on every open: durability pragmas, the import of a pending salvage, the deferred quick_check.
 */
class SalvagingOpenHelperFactory(
    private val head: Int,
    private val steps: List<Pair<Int, Int>>,
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val context = configuration.context.applicationContext
        val wrapped = SupportSQLiteOpenHelper.Configuration(
            configuration.context,
            configuration.name,
            Callback(context, configuration.callback),
            configuration.useNoBackupDirectory,
            configuration.allowDataLossOnRecovery,
        )
        return GuardedHelper(context, delegate.create(wrapped), head, steps)
    }

    private class Callback(
        private val context: Context,
        private val inner: SupportSQLiteOpenHelper.Callback,
    ) : SupportSQLiteOpenHelper.Callback(inner.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = inner.onConfigure(db)
        override fun onCreate(db: SupportSQLiteDatabase) = inner.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onDowngrade(db, oldVersion, newVersion)
        override fun onOpen(db: SupportSQLiteDatabase) {
            DbHealth.applyDurability(context, db)
            inner.onOpen(db)
            runCatching { DbHealth.importPending(context, db) }.onFailure { DbHealth.log("salvage import failed: ${it.javaClass.simpleName}") }
            DbHealth.scheduleQuickCheck(context, db)
        }
        override fun onCorruption(db: SupportSQLiteDatabase) {
            val path = runCatching { db.path }.getOrNull()
            if (path != null) {
                runCatching { DbHealth.salvage(context, java.io.File(path), runCatching { db.version }.getOrNull(), "corruption") }
                    .onFailure { DbHealth.log("salvage on corruption failed: ${it.javaClass.simpleName}") }
            }
            inner.onCorruption(db)
        }
    }

    private class GuardedHelper(
        private val context: Context,
        private val inner: SupportSQLiteOpenHelper,
        private val head: Int,
        private val steps: List<Pair<Int, Int>>,
    ) : SupportSQLiteOpenHelper by inner {
        @Volatile private var guarded = false

        private fun guardOnce() {
            if (guarded) return
            synchronized(this) {
                if (guarded) return
                runCatching { DbHealth.guardBeforeOpen(context, head, steps) }
                    .onSuccess { DbHealth.log("open plan=$it") }
                    .onFailure { DbHealth.log("open guard failed: ${it.javaClass.simpleName}") }
                guarded = true
            }
        }

        override val writableDatabase: SupportSQLiteDatabase
            get() { guardOnce(); return inner.writableDatabase }
        override val readableDatabase: SupportSQLiteDatabase
            get() { guardOnce(); return inner.readableDatabase }
    }
}
