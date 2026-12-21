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

private val ALL_MIGRATIONS =
    arrayOf(
        TingDatabase.MIGRATION_1_2,
        TingDatabase.MIGRATION_2_3,
        TingDatabase.MIGRATION_3_4,
        TingDatabase.MIGRATION_4_5,
        TingDatabase.MIGRATION_5_6,
        TingDatabase.MIGRATION_6_7,
        TingDatabase.MIGRATION_7_8,
        TingDatabase.MIGRATION_8_9,
        TingDatabase.MIGRATION_9_10,
    )

private const val CREATE_MUTED_SOURCES =
    "CREATE TABLE IF NOT EXISTS `muted_sources` " +
        "(`source` TEXT NOT NULL, `mutedUntilEpochMs` INTEGER, PRIMARY KEY(`source`))"

private const val CREATE_DEDUPE_INDEX =
    "CREATE INDEX IF NOT EXISTS `index_alerts_dedupeKey` ON `alerts` (`dedupeKey`)"

private const val BASE_ALERT_COLUMNS =
    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
        "`title` TEXT NOT NULL, " +
        "`body` TEXT NOT NULL, " +
        "`priority` TEXT NOT NULL, " +
        "`source` TEXT NOT NULL, " +
        "`url` TEXT NOT NULL, " +
        "`receivedAtEpochMs` INTEGER NOT NULL"

@RunWith(RobolectricTestRunner::class)
class TingDatabaseMigrationTest {
    private val dbName = "ting_migration_test.db"

    @After
    fun tearDown() {
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase(dbName)
    }

    private fun migrateFrom(
        version: Int,
        setupSql: List<String>,
        insertSql: String,
        verify: suspend (TingDatabase) -> Unit,
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)
        val helper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(dbName)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(version) {
                            override fun onCreate(db: SupportSQLiteDatabase) {
                                setupSql.forEach(db::execSQL)
                            }

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        helper.writableDatabase.use { it.execSQL(insertSql) }
        helper.close()

        val migratedDb =
            Room
                .databaseBuilder(context, TingDatabase::class.java, dbName)
                .addMigrations(*ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
        try {
            verify(migratedDb)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `migrates v1 alerts to v2 preserving existing rows as unread`() =
        migrateFrom(
            version = 1,
            setupSql = listOf("CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS)"),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`) " +
                    "VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', " +
                    "'https://gatus.miron.work', 1700000000000)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertFalse(alert.isRead)
            assertEquals(1, db.alertDao().observeUnreadCount().first())
            assertFalse(alert.archived)
            assertNull(alert.archivedAtEpochMs)

            db.alertDao().markRead(1L)
            assertTrue(db.alertDao().getById(1L)!!.isRead)
            assertEquals(0, db.alertDao().observeUnreadCount().first())
        }

    @Test
    fun `migrates v2 alerts to v3 preserving rows with empty imageUrl and enabling muted_sources`() =
        migrateFrom(
            version = 2,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, `isRead` INTEGER NOT NULL DEFAULT 0)",
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, " +
                    "`receivedAtEpochMs`, `isRead`) VALUES (1, 'Disk Full', '95% used on neo2', 'high', " +
                    "'gatus', 'https://gatus.miron.work', 1700000000000, 1)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertTrue(alert.isRead)
            assertEquals("", alert.imageUrl)
            assertNull(alert.snoozedUntilEpochMs)

            val mutedSource = MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null)
            db.mutedSourceDao().upsert(mutedSource)
            assertEquals(mutedSource, db.mutedSourceDao().getBySource("gatus"))
            assertEquals(listOf(mutedSource), db.mutedSourceDao().observeAll().first())
            db.mutedSourceDao().deleteBySource("gatus")
            assertEquals(emptyList<MutedSourceEntity>(), db.mutedSourceDao().observeAll().first())

            val insertedId =
                db.alertDao().insert(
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
            assertEquals(
                "https://frigate.example.com/events/1/snapshot.jpg",
                db.alertDao().getById(insertedId)?.imageUrl,
            )
        }

    @Test
    fun `migrates v3 alerts to v4 preserving existing rows with null snoozedUntilEpochMs`() =
        migrateFrom(
            version = 3,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, " +
                        "`isRead` INTEGER NOT NULL DEFAULT 0, `imageUrl` TEXT NOT NULL DEFAULT '')",
                    CREATE_MUTED_SOURCES,
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, " +
                    "`receivedAtEpochMs`, `isRead`, `imageUrl`) VALUES (1, 'Disk Full', '95% used on neo2', " +
                    "'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '')",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertFalse(alert.isRead)
            assertNull(alert.snoozedUntilEpochMs)

            db.alertDao().setSnoozedUntil(1L, 1700000900000L)
            assertEquals(1700000900000L, db.alertDao().getById(1L)?.snoozedUntilEpochMs)
            db.alertDao().markRead(1L)
            val afterRead = db.alertDao().getById(1L)
            assertTrue(afterRead!!.isRead)
            assertNull(afterRead.snoozedUntilEpochMs)
        }

    @Test
    fun `migrates v4 alerts to v5 preserving existing rows and adding dedupe columns`() =
        migrateFrom(
            version = 4,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, `isRead` INTEGER NOT NULL DEFAULT 0, " +
                        "`imageUrl` TEXT NOT NULL DEFAULT '', `snoozedUntilEpochMs` INTEGER)",
                    CREATE_MUTED_SOURCES,
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, " +
                    "`receivedAtEpochMs`, `isRead`, `imageUrl`, `snoozedUntilEpochMs`) VALUES (1, 'Disk Full', " +
                    "'95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', 1700000000000, 0, '', NULL)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertNull(alert.dedupeKey)
            assertEquals(0, alert.updateCount)
            assertNull(alert.updatedAtEpochMs)

            val insertedId =
                db.alertDao().insert(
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
            val lookedUp = db.alertDao().getLatestByDedupeKey("cpu-neo2")
            assertNotNull(lookedUp)
            assertEquals(insertedId, lookedUp!!.id)
            assertEquals(2, lookedUp.updateCount)
            assertEquals(1700000010000L, lookedUp.updatedAtEpochMs)
        }

    @Test
    fun `migrates v5 alerts to v6 preserving existing rows and adding isResolved column`() =
        migrateFrom(
            version = 5,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, " +
                        "`isRead` INTEGER NOT NULL DEFAULT 0, `imageUrl` TEXT NOT NULL DEFAULT '', " +
                        "`snoozedUntilEpochMs` INTEGER, `dedupeKey` TEXT, " +
                        "`updateCount` INTEGER NOT NULL DEFAULT 0, `updatedAtEpochMs` INTEGER)",
                    CREATE_DEDUPE_INDEX,
                    CREATE_MUTED_SOURCES,
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, " +
                    "`isRead`, `imageUrl`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, `updatedAtEpochMs`) " +
                    "VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', " +
                    "1700000000000, 1, '', NULL, 'disk-neo2', 1, 1700000005000)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertTrue(alert.isRead)
            assertFalse(alert.isResolved)
            assertEquals("disk-neo2", alert.dedupeKey)
            assertEquals(1, alert.updateCount)
        }

    @Test
    fun `migrates v6 alerts to v7 preserving existing rows with empty label`() =
        migrateFrom(
            version = 6,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, " +
                        "`isRead` INTEGER NOT NULL DEFAULT 0, `imageUrl` TEXT NOT NULL DEFAULT '', " +
                        "`snoozedUntilEpochMs` INTEGER, `dedupeKey` TEXT, " +
                        "`updateCount` INTEGER NOT NULL DEFAULT 0, `updatedAtEpochMs` INTEGER, " +
                        "`isResolved` INTEGER NOT NULL DEFAULT 0)",
                    CREATE_DEDUPE_INDEX,
                    CREATE_MUTED_SOURCES,
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, " +
                    "`isRead`, `imageUrl`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, " +
                    "`updatedAtEpochMs`, `isResolved`) VALUES (1, 'Disk Full', '95% used on neo2', 'high', " +
                    "'gatus', 'https://gatus.miron.work', 1700000000000, 0, '', NULL, 'disk-neo2', 1, " +
                    "1700000005000, 0)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertEquals("disk-neo2", alert.dedupeKey)
            assertEquals("", alert.label)
        }

    @Test
    fun `migrates v9 alerts to v10 preserving existing rows with null sentAtEpochMs`() =
        migrateFrom(
            version = 9,
            setupSql =
                listOf(
                    "CREATE TABLE IF NOT EXISTS `alerts` ($BASE_ALERT_COLUMNS, " +
                        "`isRead` INTEGER NOT NULL DEFAULT 0, `imageUrl` TEXT NOT NULL DEFAULT '', " +
                        "`label` TEXT NOT NULL DEFAULT '', `topic` TEXT NOT NULL DEFAULT '', " +
                        "`snoozedUntilEpochMs` INTEGER, `dedupeKey` TEXT, " +
                        "`updateCount` INTEGER NOT NULL DEFAULT 0, `updatedAtEpochMs` INTEGER, " +
                        "`isResolved` INTEGER NOT NULL DEFAULT 0, `archived` INTEGER NOT NULL DEFAULT 0, " +
                        "`archivedAtEpochMs` INTEGER)",
                    CREATE_DEDUPE_INDEX,
                    "CREATE INDEX IF NOT EXISTS `index_alerts_archived` ON `alerts` (`archived`)",
                    CREATE_MUTED_SOURCES,
                ),
            insertSql =
                "INSERT INTO `alerts` (`id`, `title`, `body`, `priority`, `source`, `url`, `receivedAtEpochMs`, " +
                    "`isRead`, `imageUrl`, `label`, `topic`, `snoozedUntilEpochMs`, `dedupeKey`, `updateCount`, " +
                    "`updatedAtEpochMs`, `isResolved`, `archived`, `archivedAtEpochMs`) " +
                    "VALUES (1, 'Disk Full', '95% used on neo2', 'high', 'gatus', 'https://gatus.miron.work', " +
                    "1700000000000, 0, '', 'neo2', 'alerts', NULL, NULL, 0, NULL, 0, 0, NULL)",
        ) { db ->
            val alert = db.alertDao().getById(1L)
            assertNotNull(alert)
            assertEquals("Disk Full", alert!!.title)
            assertEquals(1700000000000L, alert.receivedAtEpochMs)
            assertNull(alert.sentAtEpochMs)

            val insertedId =
                db.alertDao().insert(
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
            assertEquals(1700000000000L, db.alertDao().getById(insertedId)?.sentAtEpochMs)
        }
}
