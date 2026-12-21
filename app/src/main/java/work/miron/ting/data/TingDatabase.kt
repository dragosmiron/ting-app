package work.miron.ting.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [AlertEntity::class, MutedSourceEntity::class],
    version = 10,
    exportSchema = false,
)
abstract class TingDatabase : RoomDatabase() {
    abstract fun alertDao(): AlertDao

    abstract fun mutedSourceDao(): MutedSourceDao

    companion object {
        private fun migration(
            from: Int,
            to: Int,
            vararg sql: String,
        ): Migration =
            object : Migration(from, to) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    sql.forEach(db::execSQL)
                }
            }

        val MIGRATION_1_2 =
            migration(1, 2, "ALTER TABLE alerts ADD COLUMN isRead INTEGER NOT NULL DEFAULT 0")

        val MIGRATION_2_3 =
            migration(
                2,
                3,
                """
                CREATE TABLE IF NOT EXISTS `muted_sources` (
                    `source` TEXT NOT NULL,
                    `mutedUntilEpochMs` INTEGER,
                    PRIMARY KEY(`source`)
                )
                """.trimIndent(),
                "ALTER TABLE alerts ADD COLUMN imageUrl TEXT NOT NULL DEFAULT ''",
            )

        val MIGRATION_3_4 =
            migration(3, 4, "ALTER TABLE alerts ADD COLUMN snoozedUntilEpochMs INTEGER")

        val MIGRATION_4_5 =
            migration(
                4,
                5,
                "ALTER TABLE alerts ADD COLUMN dedupeKey TEXT",
                "ALTER TABLE alerts ADD COLUMN updateCount INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE alerts ADD COLUMN updatedAtEpochMs INTEGER",
                "CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)",
            )

        val MIGRATION_5_6 =
            migration(5, 6, "ALTER TABLE alerts ADD COLUMN isResolved INTEGER NOT NULL DEFAULT 0")

        val MIGRATION_6_7 =
            migration(6, 7, "ALTER TABLE alerts ADD COLUMN label TEXT NOT NULL DEFAULT ''")

        val MIGRATION_7_8 =
            migration(7, 8, "ALTER TABLE alerts ADD COLUMN topic TEXT NOT NULL DEFAULT ''")

        val MIGRATION_8_9 =
            migration(
                8,
                9,
                "ALTER TABLE alerts ADD COLUMN archived INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE alerts ADD COLUMN archivedAtEpochMs INTEGER",
                "CREATE INDEX IF NOT EXISTS `index_alerts_archived` ON `alerts` (`archived`)",
            )

        val MIGRATION_9_10 =
            migration(9, 10, "ALTER TABLE alerts ADD COLUMN sentAtEpochMs INTEGER")

        @Volatile
        private var instance: TingDatabase? = null

        fun getInstance(context: Context): TingDatabase =
            instance ?: synchronized(this) {
                instance ?: Room
                    .databaseBuilder(
                        context.applicationContext,
                        TingDatabase::class.java,
                        "ting_alerts.db",
                    ).addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                    ).build()
                    .also { instance = it }
            }
    }
}
