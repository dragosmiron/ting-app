package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class AlertTransitionsCoordinatorTest {
    private lateinit var db: TingDatabase
    private lateinit var presenter: TrackingNotificationPresenter
    private lateinit var scheduler: TrackingSnoozeScheduler

    private val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
    fun `marking an alert read clears snooze cancels its tray notification and alarm`() =
        runTest {
            val id = insertSnoozedUnreadAlert()
            presenter.present(db.alertDao().getById(id)!!)
            scheduler.schedule(id, now + 60_000L)

            coordinator().markRead(id)

            val updated = db.alertDao().getById(id)!!
            assertTrue(updated.isRead)
            assertNull(updated.snoozedUntilEpochMs)
            assertEquals(listOf(id), presenter.cancelled)
            assertEquals(emptySet<Long>(), presenter.active)
            assertEquals(listOf(id), scheduler.cancelled)
            assertFalse(scheduler.pending.containsKey(id))
        }

    @Test
    fun `marking alerts read in bulk updates each row and cancels every tray notification and alarm`() =
        runTest {
            val first = insertSnoozedUnreadAlert(title = "One")
            val second = insertSnoozedUnreadAlert(title = "Two")
            val untouched = insertSnoozedUnreadAlert(title = "Three", snoozeOffsetMs = 240_000L)
            val alerts =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .associateBy { it.id }
            presenter.present(alerts.getValue(first))
            presenter.present(alerts.getValue(second))
            presenter.present(alerts.getValue(untouched))
            scheduler.schedule(first, now + 60_000L)
            scheduler.schedule(second, now + 60_000L)
            scheduler.schedule(untouched, now + 240_000L)

            coordinator().markRead(listOf(first, second))

            val firstAfter = db.alertDao().getById(first)!!
            val secondAfter = db.alertDao().getById(second)!!
            val untouchedAfter = db.alertDao().getById(untouched)!!
            assertTrue(firstAfter.isRead)
            assertNull(firstAfter.snoozedUntilEpochMs)
            assertTrue(secondAfter.isRead)
            assertNull(secondAfter.snoozedUntilEpochMs)
            assertFalse(untouchedAfter.isRead)
            assertEquals(now + 240_000L, untouchedAfter.snoozedUntilEpochMs)
            assertEquals(listOf(first, second), presenter.cancelled)
            assertEquals(setOf(untouched), presenter.active)
            assertEquals(listOf(first, second), scheduler.cancelled)
            assertEquals(setOf(untouched), scheduler.pending.keys)
        }

    @Test
    fun `marking an empty id list read is a no-op`() =
        runTest {
            val id = insertSnoozedUnreadAlert()
            presenter.present(db.alertDao().getById(id)!!)
            scheduler.schedule(id, now + 60_000L)

            coordinator().markRead(emptyList())

            val unchanged = db.alertDao().getById(id)!!
            assertFalse(unchanged.isRead)
            assertEquals(now + 60_000L, unchanged.snoozedUntilEpochMs)
            assertEquals(emptyList<Long>(), presenter.cancelled)
            assertEquals(setOf(id), presenter.active)
            assertEquals(emptyList<Long>(), scheduler.cancelled)
            assertEquals(setOf(id), scheduler.pending.keys)
        }

    @Test
    fun `marking an alert unread changes only its read state without cancelling side effects`() =
        runTest {
            val id = insertUnreadAlert(title = "Read Alert", isRead = true)

            coordinator().markUnread(id)

            val updated = db.alertDao().getById(id)!!
            assertFalse(updated.isRead)
            assertEquals(emptyList<Long>(), presenter.cancelled)
            assertEquals(0, presenter.cancelAllCount)
            assertEquals(emptyList<Long>(), scheduler.cancelled)
        }

    @Test
    fun `marking alerts unread in bulk flips only the selected rows without side effects`() =
        runTest {
            val first = insertUnreadAlert(title = "First", isRead = true)
            val second = insertUnreadAlert(title = "Second", isRead = true)
            val untouched = insertUnreadAlert(title = "Untouched", isRead = true)

            coordinator().markUnread(listOf(first, second))

            assertFalse(db.alertDao().getById(first)!!.isRead)
            assertFalse(db.alertDao().getById(second)!!.isRead)
            assertTrue(db.alertDao().getById(untouched)!!.isRead)
            assertEquals(emptyList<Long>(), presenter.cancelled)
            assertEquals(emptyList<Long>(), scheduler.cancelled)
        }

    @Test
    fun `marking an empty id list unread is a no-op`() =
        runTest {
            val id = insertUnreadAlert(title = "Read Alert", isRead = true)

            coordinator().markUnread(emptyList())

            assertTrue(db.alertDao().getById(id)!!.isRead)
            assertEquals(emptyList<Long>(), presenter.cancelled)
            assertEquals(emptyList<Long>(), scheduler.cancelled)
        }

    @Test
    fun `bulk mark read and unread across the SQLite chunk boundary updates every alert and cancels side effects`() =
        runTest {
            val count = 1_001
            db.alertDao().insertAll(
                (1..count).map { index ->
                    AlertEntity(
                        title = "Alert $index",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now + index,
                        snoozedUntilEpochMs = now + 60_000L,
                    )
                },
            )
            val ids =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .map { it.id }

            coordinator().markRead(ids)

            val stored = db.alertDao().observeFilteredNewestFirst("", false, null, null).first()
            assertEquals(count, stored.size)
            assertTrue(stored.all { it.isRead && it.snoozedUntilEpochMs == null })
            assertEquals(ids.toSet(), presenter.cancelled.toSet())
            assertEquals(count, presenter.cancelled.size)
            assertEquals(ids.toSet(), scheduler.cancelled.toSet())
            assertTrue(scheduler.pending.isEmpty())

            coordinator().markUnread(ids)

            assertTrue(
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .all { !it.isRead },
            )
            assertEquals(count, presenter.cancelled.size)
            assertEquals(count, scheduler.cancelled.size)
        }

    @Test
    fun `marking all read marks unread alerts read cancels all notifications and snoozed alarms`() =
        runTest {
            val snoozed = insertSnoozedUnreadAlert(title = "Snoozed")
            val plain = insertUnreadAlert(title = "Plain")
            val alreadyRead = insertUnreadAlert(title = "Already Read", isRead = true)
            val alerts =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .associateBy { it.id }
            presenter.present(alerts.getValue(snoozed))
            presenter.present(alerts.getValue(plain))
            scheduler.schedule(snoozed, now + 60_000L)

            coordinator().markAllRead()

            assertTrue(db.alertDao().getById(snoozed)!!.isRead)
            assertNull(db.alertDao().getById(snoozed)!!.snoozedUntilEpochMs)
            assertTrue(db.alertDao().getById(plain)!!.isRead)
            assertTrue(db.alertDao().getById(alreadyRead)!!.isRead)
            assertEquals(1, presenter.cancelAllCount)
            assertTrue(presenter.active.isEmpty())
            assertEquals(listOf(snoozed), scheduler.cancelled)
            assertTrue(scheduler.pending.isEmpty())
        }

    @Test
    fun `deleting alerts removes rows and cancels tray notification and alarm per alert`() =
        runTest {
            val first = insertSnoozedUnreadAlert(title = "One")
            val second = insertSnoozedUnreadAlert(title = "Two", snoozeOffsetMs = 240_000L)
            val untouched = insertUnreadAlert(title = "Keep")
            val alerts =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .associateBy { it.id }
            presenter.present(alerts.getValue(first))
            presenter.present(alerts.getValue(second))
            presenter.present(alerts.getValue(untouched))
            scheduler.schedule(first, now + 60_000L)
            scheduler.schedule(second, now + 240_000L)
            scheduler.schedule(untouched, now + 300_000L)

            coordinator().archive(listOf(first, second))

            assertTrue(db.alertDao().getById(first)!!.archived)
            assertTrue(db.alertDao().getById(second)!!.archived)
            assertFalse(db.alertDao().getById(untouched)!!.archived)
            assertEquals(listOf(first, second), presenter.cancelled)
            assertEquals(setOf(untouched), presenter.active)
            assertEquals(listOf(first, second), scheduler.cancelled)
            assertEquals(setOf(untouched), scheduler.pending.keys)
        }

    @Test
    fun `deleting an empty id list is a no-op`() =
        runTest {
            val id = insertSnoozedUnreadAlert()
            presenter.present(db.alertDao().getById(id)!!)
            scheduler.schedule(id, now + 60_000L)

            coordinator().archive(emptyList())

            assertTrue(db.alertDao().getById(id) != null)
            assertEquals(emptyList<Long>(), presenter.cancelled)
            assertEquals(setOf(id), presenter.active)
            assertEquals(emptyList<Long>(), scheduler.cancelled)
            assertEquals(setOf(id), scheduler.pending.keys)
        }

    @Test
    fun `bulk delete across the SQLite chunk boundary removes every alert and cancels side effects`() =
        runTest {
            val count = 1_001
            db.alertDao().insertAll(
                (1..count).map { index ->
                    AlertEntity(
                        title = "Alert $index",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now + index,
                        snoozedUntilEpochMs = now + 60_000L,
                    )
                },
            )
            val ids =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .map { it.id }
            ids.forEach { scheduler.schedule(it, now + 60_000L) }

            coordinator().archive(ids)

            assertTrue(
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .isEmpty(),
            )
            assertEquals(ids.toSet(), presenter.cancelled.toSet())
            assertEquals(count, presenter.cancelled.size)
            assertEquals(ids.toSet(), scheduler.cancelled.toSet())
            assertTrue(scheduler.pending.isEmpty())
        }

    @Test
    fun `clearing all removes every alert cancels all notifications and snoozed alarms`() =
        runTest {
            val snoozed = insertSnoozedUnreadAlert(title = "Snoozed")
            val plain = insertUnreadAlert(title = "Plain")
            val alerts =
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .associateBy { it.id }
            presenter.present(alerts.getValue(snoozed))
            presenter.present(alerts.getValue(plain))
            scheduler.schedule(snoozed, now + 60_000L)

            coordinator().archiveAll()

            assertTrue(
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, null, null)
                    .first()
                    .isEmpty(),
            )
            assertEquals(1, presenter.cancelAllCount)
            assertTrue(presenter.active.isEmpty())
            assertEquals(listOf(snoozed), scheduler.cancelled)
            assertTrue(scheduler.pending.isEmpty())
        }

    @Test
    fun `no transition leaves a read alert with a live tray notification or pending snooze alarm`() =
        runTest {
            val single = insertSnoozedUnreadAlert(title = "Single")
            val bulkFirst = insertSnoozedUnreadAlert(title = "Bulk First", snoozeOffsetMs = 120_000L)
            val bulkSecond = insertSnoozedUnreadAlert(title = "Bulk Second", snoozeOffsetMs = 180_000L)
            val allRead = insertSnoozedUnreadAlert(title = "All Read", snoozeOffsetMs = 240_000L)
            val deleted = insertSnoozedUnreadAlert(title = "Deleted", snoozeOffsetMs = 300_000L)
            listOf(single, bulkFirst, bulkSecond, allRead, deleted).forEach { id ->
                presenter.present(db.alertDao().getById(id)!!)
                scheduler.schedule(id, now + 60_000L)
            }
            val transitions = coordinator()

            transitions.markRead(single)
            assertReadAlertsHaveNoLiveSideEffects()

            transitions.markRead(listOf(bulkFirst, bulkSecond))
            assertReadAlertsHaveNoLiveSideEffects()

            transitions.markAllRead()
            assertReadAlertsHaveNoLiveSideEffects()

            transitions.archive(listOf(deleted))
            assertReadAlertsHaveNoLiveSideEffects()
        }

    private suspend fun assertReadAlertsHaveNoLiveSideEffects() {
        val readIds =
            db
                .alertDao()
                .observeFilteredNewestFirst("", false, null, null)
                .first()
                .filter { it.isRead }
                .map { it.id }
        assertTrue(readIds.isNotEmpty())
        readIds.forEach { id ->
            assertNull(db.alertDao().getById(id)!!.snoozedUntilEpochMs)
            assertFalse("live tray notification for read alert $id", presenter.active.contains(id))
            assertFalse("pending snooze alarm for read alert $id", scheduler.pending.containsKey(id))
        }
    }

    private fun coordinator(): AlertTransitionsCoordinator = transitionsCoordinator(db, presenter, scheduler, now)

    private suspend fun insertUnreadAlert(
        title: String,
        isRead: Boolean = false,
    ): Long =
        db.alertDao().insert(
            AlertEntity(
                title = title,
                body = "Body",
                priority = "normal",
                source = "gatus",
                url = "",
                receivedAtEpochMs = now - 30_000L,
                isRead = isRead,
            ),
        )

    private suspend fun insertSnoozedUnreadAlert(
        title: String = "Disk Full",
        snoozeOffsetMs: Long = 60_000L,
    ): Long =
        db.alertDao().insert(
            AlertEntity(
                title = title,
                body = "95% used",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = now - 60_000L,
                snoozedUntilEpochMs = now + snoozeOffsetMs,
            ),
        )
}
