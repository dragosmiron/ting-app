package work.miron.ting.fcm

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AlertTransitionsCoordinatorArchiveTest {
    private lateinit var db: TingDatabase
    private lateinit var presenter: TrackingNotificationPresenter
    private lateinit var scheduler: TrackingSnoozeScheduler

    private val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        presenter = TrackingNotificationPresenter()
        scheduler = TrackingSnoozeScheduler()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `archive archives targeted alerts marks them read and cancels side effects for them`() =
        runTest {
            val first = insertAlert(title = "First")
            val second = insertAlert(title = "Second")
            presenter.present(db.alertDao().getById(first)!!)
            presenter.present(db.alertDao().getById(second)!!)

            val transitions = coordinator()
            transitions.archive(listOf(first))

            val firstAfter = db.alertDao().getById(first)!!
            assertTrue(firstAfter.archived)
            assertEquals(now, firstAfter.archivedAtEpochMs)
            assertTrue(firstAfter.isRead)
            assertNull(firstAfter.snoozedUntilEpochMs)
            val secondAfter = db.alertDao().getById(second)!!
            assertFalse(secondAfter.archived)
            assertFalse(secondAfter.isRead)
            assertEquals(listOf(first), presenter.cancelled)
            assertEquals(setOf(second), presenter.active)
            assertEquals(listOf(first), scheduler.cancelled)
        }

    @Test
    fun `archiveAll archives every non-archived alert and cancels all notifications`() =
        runTest {
            val first = insertAlert(title = "First")
            val second = insertAlert(title = "Second")
            presenter.present(db.alertDao().getById(first)!!)
            presenter.present(db.alertDao().getById(second)!!)

            coordinator().archiveAll()

            assertTrue(db.alertDao().getById(first)!!.archived)
            assertTrue(db.alertDao().getById(second)!!.archived)
            assertEquals(1, presenter.cancelAllCount)
            assertTrue(presenter.active.isEmpty())
        }

    @Test
    fun `restoreArchived brings archived alerts back as unread without re-posting notifications`() =
        runTest {
            val id = insertAlert(title = "Archived Alert", priority = "info")
            db.alertDao().archiveByIds(listOf(id), now)

            val transitions = coordinator()
            transitions.restoreArchived(listOf(id))

            val restored = db.alertDao().getById(id)!!
            assertFalse(restored.archived)
            assertNull(restored.archivedAtEpochMs)
            assertFalse(restored.isRead)
            assertTrue(presenter.presented.isEmpty())
            assertTrue(presenter.cancelled.isEmpty())
        }

    @Test
    fun `deleteArchived removes only targeted archived rows`() =
        runTest {
            val first = insertAlert(title = "First")
            val second = insertAlert(title = "Second")
            val transitions = coordinator()
            transitions.archive(listOf(first, second))

            transitions.deleteArchived(listOf(first))

            assertNull(db.alertDao().getById(first))
            assertNotNull(db.alertDao().getById(second))
            assertTrue(db.alertDao().getById(second)!!.archived)
        }

    @Test
    fun `deleteAllArchived removes archived rows without cancelling live notifications of main inbox alerts`() =
        runTest {
            val mainId = insertAlert(title = "Main")
            val archivedId = insertAlert(title = "Archived")
            db.alertDao().archiveByIds(listOf(archivedId), now)
            presenter.present(db.alertDao().getById(mainId)!!)
            presenter.present(db.alertDao().getById(archivedId)!!)

            coordinator().deleteAllArchived()

            assertNull(db.alertDao().getById(archivedId))
            val mainAfter = db.alertDao().getById(mainId)!!
            assertFalse(mainAfter.archived)
            assertEquals(setOf(mainId), presenter.active)
            assertEquals(0, presenter.cancelAllCount)
            assertEquals(emptyList<Long>(), presenter.cancelled)
        }

    @Test
    fun `pruneByRetention moves expired read alerts to archive and deletes only expired archived rows`() =
        runTest {
            val activeUnreadId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Active Unread",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - TimeUnit.DAYS.toMillis(20),
                        isRead = false,
                    ),
                )
            val oldReadId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Old Read",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - TimeUnit.DAYS.toMillis(20),
                        isRead = true,
                    ),
                )
            val expiredArchivedId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Expired Archived",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - TimeUnit.DAYS.toMillis(40),
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = now - TimeUnit.DAYS.toMillis(15),
                    ),
                )
            val recentArchivedId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Recent Archived",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - TimeUnit.DAYS.toMillis(40),
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = now - TimeUnit.DAYS.toMillis(2),
                    ),
                )
            presenter.present(db.alertDao().getById(activeUnreadId)!!)

            val transitioned =
                coordinator().pruneByRetention(
                    RetentionPreferences(
                        enabled = true,
                        maxAgeDays = 10,
                        maxCount = null,
                        archiveMaxAgeDays = 7,
                    ),
                )

            assertEquals(2, transitioned)
            assertFalse(db.alertDao().getById(activeUnreadId)!!.archived)
            val oldReadAfter = db.alertDao().getById(oldReadId)!!
            assertTrue(oldReadAfter.archived)
            assertEquals(now, oldReadAfter.archivedAtEpochMs)
            assertNull(db.alertDao().getById(expiredArchivedId))
            val recentArchivedAfter = db.alertDao().getById(recentArchivedId)!!
            assertTrue(recentArchivedAfter.archived)
            assertEquals(now - TimeUnit.DAYS.toMillis(2), recentArchivedAfter.archivedAtEpochMs)
            assertEquals(setOf(activeUnreadId), presenter.active)
            assertEquals(0, presenter.cancelAllCount)
            assertEquals(emptyList<Long>(), presenter.cancelled)
        }

    private suspend fun insertAlert(
        title: String,
        priority: String = "normal",
    ): Long =
        db.alertDao().insert(
            AlertEntity(
                title = title,
                body = "Body",
                priority = priority,
                source = "gatus",
                url = "",
                receivedAtEpochMs = now - 30_000L,
            ),
        )

    private fun coordinator(): AlertTransitionsCoordinator = transitionsCoordinator(db, presenter, scheduler, now)
}
