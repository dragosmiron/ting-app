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
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AlertTransitionsCoordinatorSnoozeTest {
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
    fun `snooze persists until marks alert unread dismisses notification and schedules one reminder`() =
        runTest {
            val id = insertAlert(title = "Read Alert", isRead = true)
            presenter.present(db.alertDao().getById(id)!!)

            val expectedUntil = now + 15 * 60_000L
            val until = coordinator().snooze(id, SnoozePreset.MINUTES_15)

            assertEquals(expectedUntil, until)
            val updated = db.alertDao().getById(id)!!
            assertFalse(updated.isRead)
            assertEquals(expectedUntil, updated.snoozedUntilEpochMs)
            assertEquals(listOf(id), presenter.cancelled)
            assertTrue(presenter.active.isEmpty())
            assertEquals(listOf(id to expectedUntil), scheduler.scheduled)
            assertEquals(1, scheduler.scheduled.size)
        }

    @Test
    fun `computes 15m 1h 3h and tomorrow 0900 presets accurately`() {
        val at = Instant.parse("2026-01-10T22:30:00Z").toEpochMilli()
        val zone = ZoneOffset.UTC

        assertEquals(at + 15 * 60_000L, SnoozePreset.MINUTES_15.computeUntilEpochMs(at, zone))
        assertEquals(at + 60 * 60_000L, SnoozePreset.HOURS_1.computeUntilEpochMs(at, zone))
        assertEquals(at + 3 * 60 * 60_000L, SnoozePreset.HOURS_3.computeUntilEpochMs(at, zone))
        assertEquals(
            Instant.parse("2026-01-11T09:00:00Z").toEpochMilli(),
            SnoozePreset.TOMORROW.computeUntilEpochMs(at, zone),
        )
    }

    @Test
    fun `cancelSnooze clears snooze state and cancels alarm without presenting notification`() =
        runTest {
            val id = insertAlert(snoozedUntilEpochMs = now + 60_000L)
            scheduler.schedule(id, now + 60_000L)

            coordinator().cancelSnooze(id)

            val updated = db.alertDao().getById(id)!!
            assertNull(updated.snoozedUntilEpochMs)
            assertFalse(updated.isRead)
            assertEquals(listOf(id), scheduler.cancelled)
            assertTrue(scheduler.pending.isEmpty())
            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `fireReminder clears snooze and presents notification when alert exists and is unread`() =
        runTest {
            val id = insertAlert(snoozedUntilEpochMs = now + 60_000L)
            coordinator().snooze(id, SnoozePreset.HOURS_1)

            coordinator().fireReminder(id)

            val after = db.alertDao().getById(id)
            assertNull(after?.snoozedUntilEpochMs)
            assertEquals(listOf(id), presenter.presented.map { it.id })
            assertNull(presenter.presented[0].snoozedUntilEpochMs)
        }

    @Test
    fun `marking alert read cancels scheduled reminder and skips firing`() =
        runTest {
            val id = insertAlert()
            val transitions = coordinator()
            transitions.snooze(id, SnoozePreset.HOURS_1)

            transitions.markRead(id)
            transitions.fireReminder(id)

            val after = db.alertDao().getById(id)!!
            assertTrue(after.isRead)
            assertNull(after.snoozedUntilEpochMs)
            assertTrue(scheduler.cancelled.contains(id))
            assertTrue(scheduler.pending.isEmpty())
            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `deleting alert cancels scheduled reminder and skips firing`() =
        runTest {
            val id = insertAlert()
            val transitions = coordinator()
            transitions.snooze(id, SnoozePreset.HOURS_3)

            transitions.delete(listOf(id))
            transitions.fireReminder(id)

            assertNull(db.alertDao().getById(id))
            assertTrue(scheduler.cancelled.contains(id))
            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `rescheduleAllPendingSnoozes schedules future reminders and fires overdue ones`() =
        runTest {
            val dao = db.alertDao()
            val futureId = insertAlert(title = "Future", snoozedUntilEpochMs = now + 60_000L)
            val overdueId = insertAlert(title = "Overdue", snoozedUntilEpochMs = now - 1_000L)
            val readId =
                insertAlert(
                    title = "Already Read",
                    isRead = true,
                    snoozedUntilEpochMs = now + 60_000L,
                )

            coordinator().rescheduleAllPendingSnoozes()

            assertEquals(listOf(futureId to (now + 60_000L)), scheduler.scheduled)
            assertEquals(listOf(overdueId), presenter.presented.map { it.id })
            assertNull(dao.getById(overdueId)?.snoozedUntilEpochMs)
            assertFalse(scheduler.scheduled.any { it.first == readId })
            assertFalse(presenter.presented.any { it.id == readId })
        }

    @Test
    fun `restoreAlerts re-arms future snoozed alerts and fires overdue ones`() =
        runTest {
            val futureAlert =
                AlertEntity(
                    id = 91L,
                    title = "Restored Future",
                    body = "Undo delete",
                    priority = "normal",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = now - 5_000L,
                    isRead = false,
                    snoozedUntilEpochMs = now + 60_000L,
                )
            val overdueAlert =
                AlertEntity(
                    id = 92L,
                    title = "Restored Overdue",
                    body = "Undo delete overdue",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = now - 10_000L,
                    isRead = false,
                    snoozedUntilEpochMs = now - 1_000L,
                )
            val readAlert =
                AlertEntity(
                    id = 93L,
                    title = "Restored Read",
                    body = "Do not notify",
                    priority = "normal",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = now - 15_000L,
                    isRead = true,
                    snoozedUntilEpochMs = now + 60_000L,
                )

            coordinator().restoreAlerts(listOf(futureAlert, overdueAlert, readAlert))

            assertEquals(futureAlert.title, db.alertDao().getById(91L)?.title)
            assertEquals(overdueAlert.title, db.alertDao().getById(92L)?.title)
            assertEquals(readAlert.title, db.alertDao().getById(93L)?.title)
            assertEquals(listOf(91L to (now + 60_000L)), scheduler.scheduled)
            assertEquals(listOf(92L), presenter.presented.map { it.id })
            assertNull(db.alertDao().getById(92L)?.snoozedUntilEpochMs)
            assertNull(db.alertDao().getById(93L)?.snoozedUntilEpochMs)
            assertFalse(scheduler.scheduled.any { it.first == 93L })
            assertFalse(presenter.presented.any { it.id == 93L })
        }

    @Test
    fun `fireReminder clears snooze and skips presenting when the alert is read`() =
        runTest {
            val id = insertAlert(isRead = true, snoozedUntilEpochMs = now + 60_000L)

            coordinator().fireReminder(id)

            val after = db.alertDao().getById(id)!!
            assertNull(after.snoozedUntilEpochMs)
            assertTrue(after.isRead)
            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `fireReminder presents an unread alert that has no snooze state`() =
        runTest {
            val id = insertAlert()

            coordinator().fireReminder(id)

            assertEquals(listOf(id), presenter.presented.map { it.id })
        }

    @Test
    fun `fireReminder for a muted source is suppressed`() =
        runTest {
            val id = insertAlert(source = "gatus")
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))

            coordinatorWith(policy()).fireReminder(id)

            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `fireReminder during quiet hours suppresses a high priority reminder`() =
        runTest {
            val at = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val quiet =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = false,
                    ),
                )
            val id = insertAlert(priority = "high")

            coordinatorWith(policy(quietHours = quiet, at = at)).fireReminder(id)

            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `fireReminder during quiet hours presents urgent when bypass is enabled`() =
        runTest {
            val at = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val quiet =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = true,
                    ),
                )
            val id = insertAlert(priority = "urgent")

            coordinatorWith(policy(quietHours = quiet, at = at, insistentUrgent = true)).fireReminder(id)

            assertEquals(listOf(id), presenter.presented.map { it.id })
        }

    @Test
    fun `fireReminder during quiet hours suppresses urgent when bypass is disabled`() =
        runTest {
            val at = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val quiet =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = false,
                    ),
                )
            val id = insertAlert(priority = "urgent")

            coordinatorWith(policy(quietHours = quiet, at = at)).fireReminder(id)

            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `fireReminder never presents an info priority reminder`() =
        runTest {
            val id = insertAlert(priority = "info")

            coordinatorWith(policy()).fireReminder(id)

            assertTrue(presenter.presented.isEmpty())
        }

    @Test
    fun `inbound ingestion and snooze reminder share the same mute policy decision`() =
        runTest {
            val sharedPolicy =
                NotificationPolicy(
                    mutedSourceDao = db.mutedSourceDao(),
                    quietHoursRepository = null,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                    clockEpochMs = { now },
                    zoneId = ZoneOffset.UTC,
                    notificationPolicy = sharedPolicy,
                )
            val ingestion =
                AlertIngestionCoordinator(
                    alertDao = db.alertDao(),
                    alertTransitions = transitions,
                    notificationPresenter = presenter,
                    mutedSourceDao = db.mutedSourceDao(),
                    quietHoursRepository = null,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                    notificationPolicy = sharedPolicy,
                )

            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))

            ingestion.ingest(mapOf("title" to "Inbound", "priority" to "high", "source" to "gatus"))
            val reminderId = insertAlert(source = "gatus")
            transitions.fireReminder(reminderId)

            assertTrue(presenter.presented.isEmpty())
        }

    private fun policy(
        quietHours: InMemoryQuietHoursRepository? = null,
        at: Long = now,
        insistentUrgent: Boolean = false,
    ): NotificationPolicy =
        NotificationPolicy(
            mutedSourceDao = db.mutedSourceDao(),
            quietHoursRepository = quietHours,
            zoneId = ZoneOffset.UTC,
            clockEpochMs = { at },
            insistentUrgentProvider = { insistentUrgent },
        )

    private fun coordinatorWith(policy: NotificationPolicy): AlertTransitionsCoordinator =
        AlertTransitionsCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = presenter,
            snoozeScheduler = scheduler,
            clockEpochMs = { now },
            zoneId = ZoneOffset.UTC,
            notificationPolicy = policy,
        )

    private fun coordinator(): AlertTransitionsCoordinator = transitionsCoordinator(db, presenter, scheduler, now)

    private suspend fun insertAlert(
        title: String = "Disk Full",
        isRead: Boolean = false,
        snoozedUntilEpochMs: Long? = null,
        priority: String = "high",
        source: String = "gatus",
    ): Long =
        db.alertDao().insert(
            AlertEntity(
                title = title,
                body = "95% used",
                priority = priority,
                source = source,
                url = "",
                receivedAtEpochMs = now - 60_000L,
                isRead = isRead,
                snoozedUntilEpochMs = snoozedUntilEpochMs,
            ),
        )
}
