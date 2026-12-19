package app.sterna.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/** Schema version Room opens, named since `@Database` isn't readable at runtime. Bumping without a step in
 *  [ALL_MIGRATIONS] no longer drops every table (#2064): the open salvages the intent rows into a fresh file
 *  ([DbHealth.guardBeforeOpen]); `MigrationLadder2064Test` keeps the ladder complete so that never happens. */
internal const val SCHEMA_VERSION = 44

@Database(
    entities = [
        EmailEntity::class, EmailFtsEntity::class, EmailBodyEntity::class, MailboxEntity::class,
        ScheduledSendEntity::class, SnoozedEntity::class, RecentContactEntity::class, OutboxEntity::class,
        PurgeSnapshotEntity::class, MailboxUidValidityEntity::class, LocalDraftEntity::class, MessageTextCacheEntity::class,
        EmailMailboxEntity::class, EmailPartEntity::class,
        // #2064 step 2 (v36)
        JmapSessionEntity::class,
        // #2064 step 3 (v37)
        PendingOpEntity::class, ProjectionCursorEntity::class,
        // #2064 step 4 (v38)
        LinkStatsEntity::class,
        // #2064 step 5 (v39)
        ContentLedgerEntity::class, AccountUsageEntity::class, EvictionLogEntity::class,
        // #2064 step 8 (v41)
        EmailKeywordEntity::class, ThreadEntity::class, FetchQueueEntity::class,
        // #2078 (v42): fetch_queue.priority
    ],
    version = SCHEMA_VERSION,
    // #2064 step 1: the schema of every version is exported to core/data/schemas/ and committed; the ladder test reads it.
    exportSchema = true,
)
abstract class SternaDatabase : RoomDatabase() {
    abstract fun emailDao(): EmailDao
    abstract fun emailFtsDao(): EmailFtsDao
    abstract fun emailBodyDao(): EmailBodyDao
    abstract fun mailboxDao(): MailboxDao
    abstract fun scheduledSendDao(): ScheduledSendDao
    abstract fun snoozedDao(): SnoozedDao
    abstract fun recentContactDao(): RecentContactDao
    abstract fun outboxDao(): OutboxDao
    abstract fun purgeSnapshotDao(): PurgeSnapshotDao
    abstract fun mailboxUidValidityDao(): MailboxUidValidityDao
    abstract fun localDraftDao(): LocalDraftDao
    abstract fun messageTextCacheDao(): MessageTextCacheDao
    abstract fun emailPartDao(): EmailPartDao
    abstract fun jmapSessionDao(): JmapSessionDao
    abstract fun pendingOpDao(): PendingOpDao
    abstract fun localReadsDao(): LocalReadsDao

    companion object {
        /**
         * The migrations Room is actually handed — absent here means it never runs, and
         */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_9_10, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14,
            MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18,
            MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22,
            MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26,
            MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31, MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35,
            MIGRATION_35_36, MIGRATION_36_37, MIGRATION_37_38, MIGRATION_38_39, MIGRATION_39_40, MIGRATION_40_41, MIGRATION_41_42, MIGRATION_42_43, MIGRATION_43_44,
        )

        fun build(context: Context): SternaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SternaDatabase::class.java,
                "sterna.db",
            )
                .addMigrations(*ALL_MIGRATIONS)
                // #1952 a store that grew since its last statistics (a fresh install's first sync) is analysed when the database opens,
                // approximately and only where SQLite finds it worth it: the planner needs statistics to use the list's covering index.
                .addCallback(object : RoomDatabase.Callback() {
                    // #2064 step 8: a fresh file gets the triggers that keep `threads` and `email_keywords` with `emails`
                    // (Room creates tables, not triggers; an upgraded file got them from MIGRATION_40_41).
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        LOCAL_READS_TRIGGERS_SQL.forEach { db.execSQL(it) }
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        val started = System.nanoTime()
                        runCatching { db.query(EMAILS_ANALYSIS_LIMIT_SQL).close(); db.query("PRAGMA optimize").close() }
                        // timed: this runs on every open, before the first query (the walk reads it per cold start, tag MailMigration)
                        runCatching { android.util.Log.i("MailMigration", "open optimize ms=${(System.nanoTime() - started) / 1_000_000}") }
                    }
                })
                // #2064 step 1: this file is NOT a disposable mirror only: it holds outbox, local_drafts, snoozed,
                // scheduled_sends and purge_snapshot, which no server can give back. So no destructive fallback is
                // configured; a file no migration chain reaches, a downgrade or a damaged file goes through the salvage
                // (intent rows exported, file quarantined, fresh file, rows imported), see SalvagingOpenHelperFactory.
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                .openHelperFactory(SalvagingOpenHelperFactory(SCHEMA_VERSION, migrationSteps()))
                .build()

        /** The registered steps as (start, end), for [DbOpenPlanner]. */
        internal fun migrationSteps(): List<Pair<Int, Int>> = ALL_MIGRATIONS.map { it.startVersion to it.endVersion }
    }
}
