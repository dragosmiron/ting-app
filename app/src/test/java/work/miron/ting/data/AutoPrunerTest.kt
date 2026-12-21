package work.miron.ting.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.config.SharedPreferencesRetentionPreferencesRepository
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.NotificationPolicy
import work.miron.ting.fcm.TrackingNotificationPresenter
import work.miron.ting.fcm.TrackingSnoozeScheduler
import work.miron.ting.fcm.present
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AutoPrunerTest {
    private lateinit var db: TingDatabase
    private lateinit var dao: AlertDao
    private lateinit var repo: RetentionPreferencesRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.alertDao()
        val prefs = context.getSharedPreferences("test_retention_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        repo = SharedPreferencesRetentionPreferencesRepository(prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `SharedPreferencesRetentionPreferencesRepository round-trips settings`() {
        assertEquals(RetentionPreferences(), repo.load())

        val updated = RetentionPreferences(enabled = true, maxAgeDays = 14, maxCount = 200)
        repo.save(updated)
        assertEquals(updated, repo.load())

        val ageOnly = RetentionPreferences(enabled = true, maxAgeDays = 7, maxCount = null)
        repo.save(ageOnly)
        assertEquals(ageOnly, repo.load())
    }

    @Test
    fun `pruneIfEnabled does nothing when disabled`() =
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
            repo.save(RetentionPreferences(enabled = false, maxAgeDays = 1, maxCount = 0))

            val pruner = AutoPruner(dao, repo, clockEpochMs = { TimeUnit.DAYS.toMillis(10) })
            assertEquals(0, pruner.pruneIfEnabled())
            assertEquals(1, dao.observeFilteredNewestFirst("", false, emptyList(), null).first().size)
        }

    @Test
    fun `pruneIfEnabled applies both maxAgeDays and maxCount to read alerts only`() =
        runTest {
            val nowMs = TimeUnit.DAYS.toMillis(30)
            // 20 days old read (exceeds 10 day maxAge)
            val tooOldReadId =
                dao.insert(
                    AlertEntity(
                        title = "Too Old Read",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                    ),
                )
            // 20 days old unread (must NEVER be archived)
            val tooOldUnreadId =
                dao.insert(
                    AlertEntity(
                        title = "Too Old Unread",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = false,
                    ),
                )
            // 2 days old read (within maxAge)
            val recentRead1Id =
                dao.insert(
                    AlertEntity(
                        title = "Recent Read 1",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(2),
                        isRead = true,
                    ),
                )
            // 1 day old read (within maxAge)
            val recentRead2Id =
                dao.insert(
                    AlertEntity(
                        title = "Recent Read 2",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(1),
                        isRead = true,
                    ),
                )

            // maxAgeDays = 10 -> "Too Old Read" is archived. maxCount = 2 -> keeps 1 unread + 1 newest read
            // ("Recent Read 2"), so "Recent Read 1" is archived as well.
            repo.save(RetentionPreferences(enabled = true, maxAgeDays = 10, maxCount = 2))

            val pruner = AutoPruner(dao, repo, clockEpochMs = { nowMs })
            val pruned = pruner.pruneIfEnabled()
            assertEquals(2, pruned)

            assertTrue(dao.getById(tooOldReadId)?.archived == true)
            assertTrue(dao.getById(recentRead1Id)?.archived == true)
            assertFalse(dao.getById(tooOldUnreadId)?.archived == true)
            assertFalse(dao.getById(recentRead2Id)?.archived == true)

            val remaining = dao.observeFilteredNewestFirst("", false, emptyList(), null).first().map { it.title }
            assertEquals(listOf("Recent Read 2", "Too Old Unread"), remaining)
        }

    @Test
    fun `pruning read alerts leaves no pending snooze alarms or tray notifications behind`() =
        runTest {
            val nowMs = TimeUnit.DAYS.toMillis(30)
            val presenter = TrackingNotificationPresenter()
            val scheduler = TrackingSnoozeScheduler()
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = dao,
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { nowMs },
                    zoneId = ZoneOffset.UTC,
                    notificationPolicy = NotificationPolicy(clockEpochMs = { nowMs }, zoneId = ZoneOffset.UTC),
                )
            val oldReadId =
                dao.insert(
                    AlertEntity(
                        title = "Old Snoozed",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        snoozedUntilEpochMs = nowMs + 60_000L,
                    ),
                )
            presenter.present(dao.getById(oldReadId)!!)
            scheduler.schedule(oldReadId, nowMs + 60_000L)
            transitions.markRead(oldReadId)
            val oldUnreadId =
                dao.insert(
                    AlertEntity(
                        title = "Old Unread Snoozed",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        snoozedUntilEpochMs = nowMs + 120_000L,
                    ),
                )
            presenter.present(dao.getById(oldUnreadId)!!)
            scheduler.schedule(oldUnreadId, nowMs + 120_000L)
            repo.save(RetentionPreferences(enabled = true, maxAgeDays = 10, maxCount = null))

            val pruned = AutoPruner(dao, repo, clockEpochMs = { nowMs }).pruneIfEnabled()

            assertEquals(1, pruned)
            assertTrue(dao.getById(oldReadId)?.archived == true)
            assertFalse(presenter.active.contains(oldReadId))
            assertFalse(scheduler.pending.containsKey(oldReadId))
            assertNotNull(dao.getById(oldUnreadId))
            assertTrue(presenter.active.contains(oldUnreadId))
            assertTrue(scheduler.pending.containsKey(oldUnreadId))
        }

    @Test
    fun `archive retention deletes only archived rows older than the configured archive max age`() =
        runTest {
            val nowMs = TimeUnit.DAYS.toMillis(30)
            val oldArchivedId =
                dao.insert(
                    AlertEntity(
                        title = "Old Archived",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                    ),
                )
            val recentArchivedId =
                dao.insert(
                    AlertEntity(
                        title = "Recent Archived",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(5),
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(5),
                    ),
                )
            val activeReadId =
                dao.insert(
                    AlertEntity(
                        title = "Active Read",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                    ),
                )

            repo.save(RetentionPreferences(enabled = true, maxAgeDays = null, maxCount = null, archiveMaxAgeDays = 7))

            val pruned = AutoPruner(dao, repo, clockEpochMs = { nowMs }).pruneIfEnabled()
            assertEquals(1, pruned)

            assertNull(dao.getById(oldArchivedId))
            assertNotNull(dao.getById(recentArchivedId))
            assertNotNull(dao.getById(activeReadId))
        }

    @Test
    fun `archiveMaxAgeDays of zero disables archive retention pruning`() =
        runTest {
            val nowMs = TimeUnit.DAYS.toMillis(30)
            val oldArchivedId =
                dao.insert(
                    AlertEntity(
                        title = "Old Archived",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                    ),
                )

            repo.save(RetentionPreferences(enabled = true, maxAgeDays = null, maxCount = null, archiveMaxAgeDays = 0))

            val pruned = AutoPruner(dao, repo, clockEpochMs = { nowMs }).pruneIfEnabled()
            assertEquals(0, pruned)

            assertNotNull(dao.getById(oldArchivedId))
        }

    @Test
    fun `main prune never touches already archived rows`() =
        runTest {
            val nowMs = TimeUnit.DAYS.toMillis(30)
            val oldReadId =
                dao.insert(
                    AlertEntity(
                        title = "Old Read",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                    ),
                )
            val archivedRowId =
                dao.insert(
                    AlertEntity(
                        title = "Already Archived",
                        body = "",
                        priority = "normal",
                        source = "",
                        url = "",
                        receivedAtEpochMs = nowMs - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                        archived = true,
                    ),
                )

            repo.save(RetentionPreferences(enabled = true, maxAgeDays = 10, maxCount = null))

            val pruned = AutoPruner(dao, repo, clockEpochMs = { nowMs }).pruneIfEnabled()
            assertEquals(1, pruned)

            assertTrue(dao.getById(oldReadId)?.archived == true)
            val archivedRow = dao.getById(archivedRowId)!!
            assertTrue(archivedRow.archived)
            assertNull(archivedRow.archivedAtEpochMs)
        }
}
