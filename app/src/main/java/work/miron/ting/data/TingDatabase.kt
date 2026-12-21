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
        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN isRead INTEGER NOT NULL DEFAULT 0")
                }
            }

        val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                            `source` TEXT NOT NULL,
                            `mutedUntilEpochMs` INTEGER,
                            PRIMARY KEY(`source`)
                        )
                        """.trimIndent(),
                    )
                    db.execSQL("ALTER TABLE alerts ADD COLUMN imageUrl TEXT NOT NULL DEFAULT ''")
                }
            }

        val MIGRATION_3_4 =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN snoozedUntilEpochMs INTEGER")
                }
            }

        val MIGRATION_4_5 =
            object : Migration(4, 5) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN dedupeKey TEXT")
                    db.execSQL("ALTER TABLE alerts ADD COLUMN updateCount INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE alerts ADD COLUMN updatedAtEpochMs INTEGER")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)")
                }
            }

        val MIGRATION_5_6 =
            object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN isResolved INTEGER NOT NULL DEFAULT 0")
                }
            }

        val MIGRATION_6_7 =
            object : Migration(6, 7) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN label TEXT NOT NULL DEFAULT ''")
                }
            }

        val MIGRATION_7_8 =
            object : Migration(7, 8) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN topic TEXT NOT NULL DEFAULT ''")
                }
            }

        val MIGRATION_8_9 =
            object : Migration(8, 9) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE alerts ADD COLUMN archivedAtEpochMs INTEGER")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_alerts_archived` ON `alerts` (`archived`)")
                }
            }

        val MIGRATION_9_10 =
            object : Migration(9, 10) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE alerts ADD COLUMN sentAtEpochMs INTEGER")
                }
            }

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
