package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SnoozeCoordinatorTest {
    private lateinit var db: TingDatabase
    private lateinit var presenter: FakeNotificationPresenter
    private lateinit var scheduler: FakeSnoozeScheduler

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        presenter = FakeNotificationPresenter()
        scheduler = FakeSnoozeScheduler()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `snooze persists snoozedUntilEpochMs dismisses active notification and schedules reminder`() =
        runTest {
            val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()
            val id =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Disk Full",
                        body = "95% used",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 60_000L,
                    ),
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )

            val expectedUntil = now + 15 * 60_000L
            val until = coordinator.snooze(id, SnoozePreset.MINUTES_15)

            assertEquals(expectedUntil, until)
            assertEquals(expectedUntil, db.alertDao().getById(id)?.snoozedUntilEpochMs)
            assertEquals(listOf(id), presenter.cancelled)
            assertEquals(listOf(id to expectedUntil), scheduler.scheduled)
        }

    @Test
    fun `computes 15m 1h 3h and tomorrow 0900 presets accurately`() {
        val now = Instant.parse("2026-01-10T22:30:00Z").toEpochMilli()
        val zone = ZoneOffset.UTC

        assertEquals(now + 15 * 60_000L, SnoozePreset.MINUTES_15.computeUntilEpochMs(now, zone))
        assertEquals(now + 60 * 60_000L, SnoozePreset.HOURS_1.computeUntilEpochMs(now, zone))
        assertEquals(now + 3 * 60 * 60_000L, SnoozePreset.HOURS_3.computeUntilEpochMs(now, zone))
        assertEquals(
            Instant.parse("2026-01-11T09:00:00Z").toEpochMilli(),
            SnoozePreset.TOMORROW.computeUntilEpochMs(now, zone),
        )
    }

    @Test
    fun `fireReminder re-presents notification and clears snooze state when alert is unread`() =
        runTest {
            val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()
            val id =
                db.alertDao().insert(
                    AlertEntity(
                        title = "CPU High",
                        body = "Load 12.0",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 60_000L,
                    ),
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )

            coordinator.snooze(id, SnoozePreset.HOURS_1)
            coordinator.fireReminder(id)

            val after = db.alertDao().getById(id)
            assertNull(after?.snoozedUntilEpochMs)
            assertEquals(1, presenter.presented.size)
            assertEquals(id, presenter.presented[0].id)
            assertNull(presenter.presented[0].snoozedUntilEpochMs)
        }

    @Test
    fun `marking alert read cancels scheduled reminder and skips firing`() =
        runTest {
            val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()
            val id =
                db.alertDao().insert(
                    AlertEntity(
                        title = "CPU High",
                        body = "Load 12.0",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 60_000L,
                    ),
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )

            coordinator.snooze(id, SnoozePreset.HOURS_1)
            transitions.markRead(id)
            coordinator.fireReminder(id)

            val after = db.alertDao().getById(id)
            assertTrue(after!!.isRead)
            assertNull(after.snoozedUntilEpochMs)
            assertTrue(scheduler.cancelled.contains(id))
            assertEquals(emptyList<AlertEntity>(), presenter.presented)
        }

    @Test
    fun `deleting alert cancels scheduled reminder and skips firing`() =
        runTest {
            val now = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()
            val id =
                db.alertDao().insert(
                    AlertEntity(
                        title = "CPU High",
                        body = "Load 12.0",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 60_000L,
                    ),
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                )

            coordinator.snooze(id, SnoozePreset.HOURS_3)
            transitions.delete(listOf(id))
            coordinator.fireReminder(id)

            assertNull(db.alertDao().getById(id))
            assertTrue(scheduler.cancelled.contains(id))
            assertEquals(emptyList<AlertEntity>(), presenter.presented)
        }

    @Test
    fun `rescheduleAllPendingSnoozes schedules future reminders and fires overdue ones`() =
        runTest {
            val dao = db.alertDao()
            val now = 1_700_000_000_000L
            val futureId =
                dao.insert(
                    AlertEntity(
                        title = "Future",
                        body = "Later",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 10_000L,
                        snoozedUntilEpochMs = now + 60_000L,
                    ),
                )
            val overdueId =
                dao.insert(
                    AlertEntity(
                        title = "Overdue",
                        body = "Now",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 20_000L,
                        snoozedUntilEpochMs = now - 1_000L,
                    ),
                )
            val readId =
                dao.insert(
                    AlertEntity(
                        title = "Already Read",
                        body = "Skip",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 30_000L,
                        isRead = true,
                        snoozedUntilEpochMs = now + 60_000L,
                    ),
                )

            val coordinator =
                SnoozeCoordinator(
                    alertDao = dao,
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                )

            coordinator.rescheduleAllPendingSnoozes()

            assertEquals(listOf(futureId to (now + 60_000L)), scheduler.scheduled)
            assertEquals(listOf(overdueId), presenter.presented.map { it.id })
            assertEquals(null, dao.getById(overdueId)?.snoozedUntilEpochMs)
            assertFalse(scheduler.scheduled.any { it.first == readId })
        }

    @Test
    fun `snoozing an already-read alert marks it unread so fireReminder presents it`() =
        runTest {
            val now = 1_700_000_000_000L
            val id =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Read Alert",
                        body = "Opened in detail then snoozed",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now - 10_000L,
                        isRead = true,
                    ),
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                )

            coordinator.snooze(id, SnoozePreset.MINUTES_15)
            val snoozed = db.alertDao().getById(id)
            assertEquals(false, snoozed?.isRead)

            coordinator.fireReminder(id)
            assertEquals(listOf(id), presenter.presented.map { it.id })
        }

    @Test
    fun `restoreAlerts reschedules active snoozed alerts`() =
        runTest {
            val now = 1_700_000_000_000L
            val futureAlert =
                AlertEntity(
                    id = 91L,
                    title = "Restored Snoozed",
                    body = "Undo delete",
                    priority = "normal",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = now - 5_000L,
                    isRead = false,
                    snoozedUntilEpochMs = now + 60_000L,
                )
            val coordinator =
                SnoozeCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                )

            coordinator.restoreAlerts(listOf(futureAlert))

            assertEquals(listOf(91L to (now + 60_000L)), scheduler.scheduled)
            assertEquals(futureAlert.title, db.alertDao().getById(91L)?.title)
        }

    private class FakeNotificationPresenter : NotificationPresenter {
        val presented = mutableListOf<AlertEntity>()
        val cancelled = mutableListOf<Long>()
        var cancelledAllCount = 0

        override fun ensureChannels() = Unit

        override fun present(alert: AlertEntity) {
            presented.add(alert)
        }

        override fun cancel(alertId: Long) {
            cancelled.add(alertId)
        }

        override fun cancelAll() {
            cancelledAllCount++
        }
    }

    private class FakeSnoozeScheduler : SnoozeScheduler {
        val scheduled = mutableListOf<Pair<Long, Long>>()
        val cancelled = mutableListOf<Long>()

        override fun schedule(
            alertId: Long,
            triggerAtEpochMs: Long,
        ) {
            scheduled.add(alertId to triggerAtEpochMs)
        }

        override fun cancel(alertId: Long) {
            cancelled.add(alertId)
        }
    }
}
