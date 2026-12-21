package work.miron.ting.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TingDatabaseMigrationTest {
    private val dbName = "ting_migration_test.db"

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `migrates v1 alerts to v2 preserving existing rows as unread`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(1) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v1Db ->
                v1Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertFalse(alert.isRead)
                assertEquals(1, migratedDb.alertDao().observeUnreadCount().first())

                assertFalse(alert.archived)
                assertNull(alert.archivedAtEpochMs)

                migratedDb.alertDao().markRead(1L)
                assertTrue(migratedDb.alertDao().getById(1L)!!.isRead)
                assertEquals(0, migratedDb.alertDao().observeUnreadCount().first())
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v2 alerts to v3 preserving existing rows and enabling muted_sources table`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(2) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v2Db ->
                v2Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 1)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertTrue(alert.isRead)
                assertEquals("", alert.imageUrl)

                val mutedSource = MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null)
                migratedDb.mutedSourceDao().upsert(mutedSource)
                assertEquals(mutedSource, migratedDb.mutedSourceDao().getBySource("gatus"))
                assertEquals(listOf(mutedSource), migratedDb.mutedSourceDao().observeAll().first())

                migratedDb.mutedSourceDao().deleteBySource("gatus")
                assertEquals(emptyList<MutedSourceEntity>(), migratedDb.mutedSourceDao().observeAll().first())
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v2 alerts to v3 preserving existing rows with empty imageUrl`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(2) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v2Db ->
                v2Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`)
                    VALUES (1, 'Snapshot', 'Camera alert', 'normal', 'frigate', 'https://frigate.example.com', 1700000000000, 1)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Snapshot", alert!!.title)
                assertTrue(alert.isRead)
                assertEquals("", alert.imageUrl)
                assertNull(alert.snoozedUntilEpochMs)

                val insertedId =
                    migratedDb.alertDao().insert(
                        AlertEntity(
                            title = "Front Door",
                            body = "Person detected",
                            priority = "high",
                            source = "frigate",
                            url = "https://frigate.example.com/events/1",
                            receivedAtEpochMs = 1700000005000L,
                            imageUrl = "https://frigate.example.com/events/1/snapshot.jpg",
                        ),
                    )
                val withImage = migratedDb.alertDao().getById(insertedId)
                assertEquals("https://frigate.example.com/events/1/snapshot.jpg", withImage?.imageUrl)
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v3 alerts to v4 preserving existing rows with null snoozedUntilEpochMs`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(3) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0,
                                            `imageUrl` TEXT NOT NULL DEFAULT ''
                                        )
                                        """.trimIndent(),
                                    )
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                                            `source` TEXT NOT NULL,
                                            `mutedUntilEpochMs` INTEGER,
                                            PRIMARY KEY(`source`)
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v3Db ->
                v3Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`, `imageUrl`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '')
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertFalse(alert.isRead)
                assertNull(alert.snoozedUntilEpochMs)

                migratedDb.alertDao().setSnoozedUntil(1L, 1700000900000L)
                assertEquals(1700000900000L, migratedDb.alertDao().getById(1L)?.snoozedUntilEpochMs)

                migratedDb.alertDao().markRead(1L)
                val afterRead = migratedDb.alertDao().getById(1L)
                assertTrue(afterRead!!.isRead)
                assertNull(afterRead.snoozedUntilEpochMs)
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v4 alerts to v5 preserving existing rows and adding dedupe columns`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(4) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0,
                                            `imageUrl` TEXT NOT NULL DEFAULT '',
                                            `snoozedUntilEpochMs` INTEGER
                                        )
                                        """.trimIndent(),
                                    )
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                                            `source` TEXT NOT NULL,
                                            `mutedUntilEpochMs` INTEGER,
                                            PRIMARY KEY(`source`)
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v4Db ->
                v4Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`, `imageUrl`, `snoozedUntilEpochMs`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '', NULL)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertNull(alert.dedupeKey)
                assertEquals(0, alert.updateCount)
                assertNull(alert.updatedAtEpochMs)

                val insertedId =
                    migratedDb.alertDao().insert(
                        AlertEntity(
                            title = "CPU High",
                            body = "Load 9.5",
                            priority = "high",
                            source = "gatus",
                            url = "",
                            receivedAtEpochMs = 1700000005000L,
                            dedupeKey = "cpu-neo2",
                            updateCount = 2,
                            updatedAtEpochMs = 1700000010000L,
                        ),
                    )
                val lookedUp = migratedDb.alertDao().getLatestByDedupeKey("cpu-neo2")
                assertNotNull(lookedUp)
                assertEquals(insertedId, lookedUp!!.id)
                assertEquals(2, lookedUp.updateCount)
                assertEquals(1700000010000L, lookedUp.updatedAtEpochMs)
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v5 alerts to v6 preserving existing rows and adding isResolved column`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(5) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0,
                                            `imageUrl` TEXT NOT NULL DEFAULT '',
                                            `snoozedUntilEpochMs` INTEGER,
                                            `dedupeKey` TEXT,
                                            `updateCount` INTEGER NOT NULL DEFAULT 0,
                                            `updatedAtEpochMs` INTEGER
                                        )
                                        """.trimIndent(),
                                    )
                                    db.execSQL(
                                        "CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)",
                                    )
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                                            `source` TEXT NOT NULL,
                                            `mutedUntilEpochMs` INTEGER,
                                            PRIMARY KEY(`source`)
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v5Db ->
                v5Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`, `imageUrl`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, `updatedAtEpochMs`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 1, '', NULL, 'disk-neo2', 1, 1700000005000)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertTrue(alert.isRead)
                assertFalse(alert.isResolved)
                assertEquals("disk-neo2", alert.dedupeKey)
                assertEquals(1, alert.updateCount)
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v6 alerts to v7 preserving existing rows with empty label`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(6) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0,
                                            `imageUrl` TEXT NOT NULL DEFAULT '',
                                            `snoozedUntilEpochMs` INTEGER,
                                            `dedupeKey` TEXT,
                                            `updateCount` INTEGER NOT NULL DEFAULT 0,
                                            `updatedAtEpochMs` INTEGER,
                                            `isResolved` INTEGER NOT NULL DEFAULT 0
                                        )
                                        """.trimIndent(),
                                    )
                                    db.execSQL(
                                        "CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)",
                                    )
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                                            `source` TEXT NOT NULL,
                                            `mutedUntilEpochMs` INTEGER,
                                            PRIMARY KEY(`source`)
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v6Db ->
                v6Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`, `imageUrl`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, `updatedAtEpochMs`, `isResolved`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '', NULL, 'disk-neo2', 1, 1700000005000, 0)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertEquals("disk-neo2", alert.dedupeKey)
                assertEquals("", alert.label)
            } finally {
                migratedDb.close()
            }
        }

    @Test
    fun `migrates v9 alerts to v10 preserving existing rows with null sentAtEpochMs`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(dbName)

            val helper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(dbName)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(9) {
                                override fun onCreate(db: SupportSQLiteDatabase) {
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `alerts` (
                                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                            `title` TEXT NOT NULL,
                                            `body` TEXT NOT NULL,
                                            `priority` TEXT NOT NULL,
                                            `source` TEXT NOT NULL,
                                            `url` TEXT NOT NULL,
                                            `receivedAtEpochMs` INTEGER NOT NULL,
                                            `isRead` INTEGER NOT NULL DEFAULT 0,
                                            `imageUrl` TEXT NOT NULL DEFAULT '',
                                            `label` TEXT NOT NULL DEFAULT '',
                                            `topic` TEXT NOT NULL DEFAULT '',
                                            `snoozedUntilEpochMs` INTEGER,
                                            `dedupeKey` TEXT,
                                            `updateCount` INTEGER NOT NULL DEFAULT 0,
                                            `updatedAtEpochMs` INTEGER,
                                            `isResolved` INTEGER NOT NULL DEFAULT 0,
                                            `archived` INTEGER NOT NULL DEFAULT 0,
                                            `archivedAtEpochMs` INTEGER
                                        )
                                        """.trimIndent(),
                                    )
                                    db.execSQL(
                                        "CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)",
                                    )
                                    db.execSQL(
                                        "CREATE INDEX IF NOT EXISTS `index_alerts_archived` ON `alerts` (`archived`)",
                                    )
                                    db.execSQL(
                                        """
                                        CREATE TABLE IF NOT EXISTS `muted_sources` (
                                            `source` TEXT NOT NULL,
                                            `mutedUntilEpochMs` INTEGER,
                                            PRIMARY KEY(`source`)
                                        )
                                        """.trimIndent(),
                                    )
                                }

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

            helper.writableDatabase.use { v9Db ->
                v9Db.execSQL(
                    """
                    INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, `isRead`, `imageUrl`, `label`, `topic`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, `updatedAtEpochMs`, `isResolved`, `archived`, `archivedAtEpochMs`)
                    VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '', 'neo2', 'alerts', NULL, NULL, 0, NULL, 0, 0, NULL)
                    """.trimIndent(),
                )
            }
            helper.close()

            val migratedDb =
                Room
                    .databaseBuilder(context, TingDatabase::class.java, dbName)
                    .addMigrations(
                        TingDatabase.MIGRATION_1_2,
                        TingDatabase.MIGRATION_2_3,
                        TingDatabase.MIGRATION_3_4,
                        TingDatabase.MIGRATION_4_5,
                        TingDatabase.MIGRATION_5_6,
                        TingDatabase.MIGRATION_6_7,
                        TingDatabase.MIGRATION_7_8,
                        TingDatabase.MIGRATION_8_9,
                        TingDatabase.MIGRATION_9_10,
                    ).allowMainThreadQueries()
                    .build()

            try {
                val alert = migratedDb.alertDao().getById(1L)
                assertNotNull(alert)
                assertEquals("Disk Full", alert!!.title)
                assertEquals(1700000000000L, alert.receivedAtEpochMs)
                assertNull(alert.sentAtEpochMs)

                val insertedId =
                    migratedDb.alertDao().insert(
                        AlertEntity(
                            title = "Delayed Alert",
                            body = "Arrived late",
                            priority = "normal",
                            source = "gatus",
                            url = "",
                            receivedAtEpochMs = 1700003600000L,
                            sentAtEpochMs = 1700000000000L,
                        ),
                    )
                val inserted = migratedDb.alertDao().getById(insertedId)
                assertEquals(1700000000000L, inserted?.sentAtEpochMs)
            } finally {
                migratedDb.close()
            }
        }
}
