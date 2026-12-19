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
class AlertTransitionsCoordinatorInboundTest {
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
    fun `apply incoming inserts a new unread unresolved alert without side effects`() =
        runTest {
            val saved =
                coordinator().applyIncoming(
                    existing = null,
                    incoming = incomingDraft(title = "New Incident", dedupeKey = "incident-1"),
                )

            assertTrue(saved.id > 0L)
            assertEquals("New Incident", saved.title)
            assertEquals("incident-1", saved.dedupeKey)
            assertFalse(saved.isRead)
            assertFalse(saved.isResolved)
            assertEquals(0, saved.updateCount)
            assertNull(saved.updatedAtEpochMs)
            assertNull(saved.snoozedUntilEpochMs)
            assertEquals(saved, db.alertDao().getById(saved.id))
            assertTrue(presenter.active.isEmpty())
            assertTrue(scheduler.pending.isEmpty())
        }

    @Test
    fun `apply incoming replaces a dedupe match preserving id and key and cancels its snooze alarm`() =
        runTest {
            val initial =
                incomingDraft(
                    title = "Disk 90%",
                    body = "Warning",
                    priority = "normal",
                    dedupeKey = "disk-neo2",
                )
            val stored = coordinator().applyIncoming(existing = null, incoming = initial)
            val snoozedUntil = coordinator().snooze(stored.id, SnoozePreset.HOURS_1)
            presenter.present(db.alertDao().getById(stored.id)!!)

            val updated =
                coordinator().applyIncoming(
                    existing = db.alertDao().getById(stored.id)!!,
                    incoming =
                        incomingDraft(
                            title = "Disk 98%",
                            body = "Critical",
                            priority = "urgent",
                            url = "https://gatus.miron.work/2",
                            imageUrl = "https://gatus.miron.work/graph.png",
                            label = "neo2",
                            dedupeKey = "disk-neo2",
                        ),
                )

            val persisted = db.alertDao().getById(stored.id)!!
            assertEquals(stored.id, updated.id)
            assertEquals(stored.id, persisted.id)
            assertEquals("disk-neo2", persisted.dedupeKey)
            assertEquals("Disk 98%", persisted.title)
            assertEquals("Critical", persisted.body)
            assertEquals("urgent", persisted.priority)
            assertEquals("https://gatus.miron.work/2", persisted.url)
            assertEquals("https://gatus.miron.work/graph.png", persisted.imageUrl)
            assertEquals("neo2", persisted.label)
            assertEquals(1, persisted.updateCount)
            assertEquals(now, persisted.updatedAtEpochMs)
            assertFalse(persisted.isRead)
            assertFalse(persisted.isResolved)
            assertNull(persisted.snoozedUntilEpochMs)
            assertEquals(listOf(stored.id), scheduler.cancelled)
            assertFalse(scheduler.pending.containsKey(stored.id))
            assertEquals(snoozedUntil, now + 3_600_000L)
        }

    @Test
    fun `apply incoming replacement without a snooze does not cancel unrelated alarms`() =
        runTest {
            val stored =
                coordinator().applyIncoming(
                    existing = null,
                    incoming = incomingDraft(dedupeKey = "cpu-neo2"),
                )
            val other =
                coordinator().applyIncoming(
                    existing = null,
                    incoming = incomingDraft(title = "Other", dedupeKey = "other"),
                )
            val otherId = other.id
            coordinator().snooze(otherId, SnoozePreset.MINUTES_15)

            coordinator().applyIncoming(
                existing = db.alertDao().getById(stored.id)!!,
                incoming = incomingDraft(title = "CPU 99%", dedupeKey = "cpu-neo2"),
            )

            assertEquals(emptyList<Long>(), scheduler.cancelled)
            assertTrue(scheduler.pending.containsKey(otherId))
        }

    @Test
    fun `resolve incoming clear marks read and resolved and cancels tray notification and alarm`() =
        runTest {
            val stored =
                coordinator().applyIncoming(
                    existing = null,
                    incoming = incomingDraft(title = "Disk 95%", dedupeKey = "disk-neo2"),
                )
            coordinator().snooze(stored.id, SnoozePreset.HOURS_1)
            presenter.cancelled.clear()
            scheduler.cancelled.clear()
            presenter.present(db.alertDao().getById(stored.id)!!)
            val beforeClear = db.alertDao().getById(stored.id)!!

            val cleared = coordinator().resolveIncomingClear(beforeClear)

            val persisted = db.alertDao().getById(stored.id)!!
            assertEquals(stored.id, cleared.id)
            assertEquals(cleared, persisted)
            assertTrue(persisted.isRead)
            assertTrue(persisted.isResolved)
            assertNull(persisted.snoozedUntilEpochMs)
            assertEquals(now, persisted.updatedAtEpochMs)
            assertEquals(0, persisted.updateCount)
            assertEquals(listOf(stored.id), presenter.cancelled)
            assertFalse(presenter.active.contains(stored.id))
            assertEquals(listOf(stored.id), scheduler.cancelled)
            assertFalse(scheduler.pending.containsKey(stored.id))
        }

    private fun coordinator(): AlertTransitionsCoordinator =
        AlertTransitionsCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = presenter,
            snoozeScheduler = scheduler,
            clockEpochMs = { now },
            zoneId = ZoneOffset.UTC,
        )

    @Suppress("LongParameterList")
    private fun incomingDraft(
        title: String = "Disk 95%",
        body: String = "Warning",
        priority: String = "normal",
        source: String = "gatus",
        url: String = "",
        imageUrl: String = "",
        label: String = "",
        dedupeKey: String? = null,
    ): AlertEntity =
        AlertEntity(
            title = title,
            body = body,
            priority = priority,
            source = source,
            url = url,
            receivedAtEpochMs = now - 30_000L,
            imageUrl = imageUrl,
            label = label,
            dedupeKey = dedupeKey,
        )

    private class TrackingNotificationPresenter : NotificationPresenter {
        val active = linkedSetOf<Long>()
        val cancelled = mutableListOf<Long>()

        override fun ensureChannels() = Unit

        override fun present(alert: AlertEntity) {
            active.add(alert.id)
        }

        override fun cancel(alertId: Long) {
            cancelled.add(alertId)
            active.remove(alertId)
        }

        override fun cancelAll() {
            active.clear()
        }
    }

    private class TrackingSnoozeScheduler : SnoozeScheduler {
        val pending = mutableMapOf<Long, Long>()
        val cancelled = mutableListOf<Long>()

        override fun schedule(
            alertId: Long,
            triggerAtEpochMs: Long,
        ) {
            pending[alertId] = triggerAtEpochMs
        }

        override fun cancel(alertId: Long) {
            pending.remove(alertId)
            cancelled.add(alertId)
        }
    }
}
