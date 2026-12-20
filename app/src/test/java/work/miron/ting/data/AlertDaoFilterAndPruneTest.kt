package work.miron.ting.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertDaoFilterAndPruneTest {
    private lateinit var db: TingDatabase
    private lateinit var dao: AlertDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.alertDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `observeFilteredNewestFirst filters case-insensitively and composes with unread priority and source`() =
        runTest {
            dao.insert(
                AlertEntity(
                    title = "Disk Full on Neo2",
                    body = "Root volume at 95%",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 4_000L,
                    isRead = false,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Backup Complete",
                    body = "Synced neo2 snapshots",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Cert Renewed",
                    body = "TLS cert valid",
                    priority = "normal",
                    source = "Neo2-Certbot",
                    url = "",
                    receivedAtEpochMs = 2_000L,
                    isRead = false,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "CPU Spike",
                    body = "Load average 8.5",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                    isRead = true,
                ),
            )

            // Case-insensitive search across title, body, and source
            val neo2Matches =
                dao
                    .observeFilteredNewestFirst(
                        query = "NEO2",
                        unreadOnly = false,
                        priority = null,
                        source = null,
                    ).first()
            assertEquals(listOf("Disk Full on Neo2", "Backup Complete", "Cert Renewed"), neo2Matches.map { it.title })

            // Compose search + unreadOnly
            val unreadNeo2 =
                dao
                    .observeFilteredNewestFirst(
                        query = "neo2",
                        unreadOnly = true,
                        priority = null,
                        source = null,
                    ).first()
            assertEquals(listOf("Disk Full on Neo2", "Cert Renewed"), unreadNeo2.map { it.title })

            // Compose priority + source + unreadOnly
            val highGatusUnread =
                dao
                    .observeFilteredNewestFirst(
                        query = "",
                        unreadOnly = true,
                        priority = "high",
                        source = "gatus",
                    ).first()
            assertEquals(listOf("Disk Full on Neo2"), highGatusUnread.map { it.title })

            // Priority only (all read states)
            val highAll =
                dao
                    .observeFilteredNewestFirst(
                        query = "",
                        unreadOnly = false,
                        priority = "high",
                        source = null,
                    ).first()
            assertEquals(listOf("Disk Full on Neo2", "CPU Spike"), highAll.map { it.title })
        }

    @Test
    fun `pruneReadOlderThan deletes only read alerts older than cutoff and preserves unread alerts`() =
        runTest {
            dao.insert(
                AlertEntity(
                    title = "Old Read",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Old Unread",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                    isRead = false,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "New Read",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 5_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "New Unread",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 5_000L,
                    isRead = false,
                ),
            )

            val deleted = dao.pruneReadOlderThan(cutoffEpochMs = 3_000L)
            assertEquals(1, deleted)

            val remaining = dao.observeAllNewestFirst().first().map { it.title }
            assertEquals(listOf("New Read", "New Unread", "Old Unread"), remaining.sorted())
        }

    @Test
    fun `pruneReadExceedingTotalCount deletes oldest read alerts to cap total while never deleting unread alerts`() =
        runTest {
            dao.insert(
                AlertEntity(
                    title = "Read 1",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Read 2",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 2_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Unread 3",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                    isRead = false,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Read 4",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 4_000L,
                    isRead = true,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Unread 5",
                    body = "",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 5_000L,
                    isRead = false,
                ),
            )

            // Cap at 3 total alerts: 2 unread must remain, so only 1 newest read ("Read 4") is kept
            val deleted = dao.pruneReadExceedingTotalCount(maxTotalCount = 3)
            assertEquals(2, deleted)

            val remaining = dao.observeAllNewestFirst().first().map { it.title }
            assertEquals(listOf("Unread 5", "Read 4", "Unread 3"), remaining)

            // Cap at 1 total alert when 2 unread exist: deletes remaining read alert, keeps both unread
            val deletedAgain = dao.pruneReadExceedingTotalCount(maxTotalCount = 1)
            assertEquals(1, deletedAgain)

            val remainingAfter = dao.observeAllNewestFirst().first().map { it.title }
            assertEquals(listOf("Unread 5", "Unread 3"), remainingAfter)
        }

    @Test
    fun `observeFilteredNewestFirst problemsOnly hides info alerts`() =
        runTest {
            dao.insert(
                AlertEntity(
                    title = "Info Alert",
                    body = "",
                    priority = "info",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 4_000L,
                    isRead = false,
                ),
            )
            dao.insert(
                AlertEntity(
                    title = "Problem Alert",
                    body = "",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                    isRead = false,
                ),
            )

            val all =
                dao
                    .observeFilteredNewestFirst(
                        query = "",
                        unreadOnly = false,
                        priority = null,
                        source = null,
                    ).first()
            assertEquals(listOf("Info Alert", "Problem Alert"), all.map { it.title })

            val problemsOnly =
                dao
                    .observeFilteredNewestFirst(
                        query = "",
                        unreadOnly = false,
                        priority = null,
                        source = null,
                        problemsOnly = true,
                    ).first()
            assertEquals(listOf("Problem Alert"), problemsOnly.map { it.title })
        }

    @Test
    fun `observeFilteredNewestFirst problemsOnly with info priority filter is empty`() =
        runTest {
            dao.insert(
                AlertEntity(
                    title = "Info Alert",
                    body = "",
                    priority = "info",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 4_000L,
                ),
            )

            val infoOnly =
                dao
                    .observeFilteredNewestFirst(
                        query = "",
                        unreadOnly = false,
                        priority = AlertPriority.INFO.wireValue,
                        source = null,
                        problemsOnly = true,
                    ).first()
            assertTrue(infoOnly.isEmpty())
        }
}
