package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AlertIngestionCoordinatorTest {

    private lateinit var db: TingDatabase
    private lateinit var fakePresenter: FakeNotificationPresenter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakePresenter = FakeNotificationPresenter()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `ingests data payload into Room and presents matching priority notification`() = runTest {
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            clockEpochMs = { 1_700_000_000_000L }
        )

        val saved = coordinator.ingest(
            mapOf(
                "title" to "Disk full on neo2",
                "body" to "/var/lib/docker is at 95%",
                "priority" to "high",
                "source" to "gatus",
                "url" to "https://status.miron.work"
            )
        )

        val stored = db.alertDao().observeAllNewestFirst().first()
        assertEquals(1, stored.size)
        assertEquals("Disk full on neo2", stored[0].title)
        assertEquals("/var/lib/docker is at 95%", stored[0].body)
        assertEquals(AlertPriority.HIGH, stored[0].alertPriority)
        assertEquals("gatus", stored[0].source)
        assertEquals("https://status.miron.work", stored[0].url)
        assertEquals(1_700_000_000_000L, stored[0].receivedAtEpochMs)

        assertEquals(listOf(saved), fakePresenter.presented)
    }

    @Test
    fun `defaults unknown priority to normal and parses ISO timestamp`() = runTest {
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            clockEpochMs = { 999L }
        )

        val saved = coordinator.ingest(
            mapOf(
                "title" to "Backup finished",
                "body" to "Snapshot complete",
                "priority" to "urgent",
                "timestamp" to "2026-01-01T00:00:00Z"
            )
        )

        assertEquals(AlertPriority.NORMAL, saved.alertPriority)
        assertEquals(1_767_225_600_000L, saved.receivedAtEpochMs)
    }

    @Test
    fun `suppresses notification when source is muted indefinitely but persists alert to Room`() = runTest {
        db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            mutedSourceDao = db.mutedSourceDao(),
            clockEpochMs = { 1_700_000_000_000L }
        )

        val saved = coordinator.ingest(
            mapOf(
                "title" to "Noisy check",
                "body" to "Flapping",
                "priority" to "high",
                "source" to "gatus"
            )
        )

        val stored = db.alertDao().observeAllNewestFirst().first()
        assertEquals(listOf(saved), stored)
        assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
    }

    @Test
    fun `suppresses notification while timed mute is active and resumes presenting after mute expires`() = runTest {
        var now = 1_700_000_000_000L
        db.mutedSourceDao().upsert(
            MutedSourceEntity(source = "gatus", mutedUntilEpochMs = now + 3_600_000L)
        )
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            mutedSourceDao = db.mutedSourceDao(),
            clockEpochMs = { now }
        )

        coordinator.ingest(mapOf("title" to "During mute", "source" to "gatus"))
        assertEquals(1, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

        // Advance past expiration
        now += 3_600_000L
        val afterExpiry = coordinator.ingest(mapOf("title" to "After mute", "source" to "gatus"))
        assertEquals(2, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(listOf(afterExpiry), fakePresenter.presented)
        assertEquals(null, db.mutedSourceDao().getBySource("gatus"))
    }

    @Test
    fun `suppresses low and normal priority during overnight quiet hours wrapping midnight while persisting to Room`() = runTest {
        val quietRepo = InMemoryQuietHoursRepository(
            QuietHoursConfig(
                enabled = true,
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 7 * 60,
                allowHighPriorityBypass = false
            )
        )
        var now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            quietHoursRepository = quietRepo,
            zoneId = ZoneOffset.UTC,
            clockEpochMs = { now }
        )

        coordinator.ingest(mapOf("title" to "Late low", "priority" to "low"))
        now = Instant.parse("2026-01-11T03:15:00Z").toEpochMilli()
        coordinator.ingest(mapOf("title" to "Night normal", "priority" to "normal"))
        assertEquals(2, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

        // End boundary (07:00) is exclusive -> should present
        now = Instant.parse("2026-01-11T07:00:00Z").toEpochMilli()
        val morning = coordinator.ingest(mapOf("title" to "Morning normal", "priority" to "normal"))
        assertEquals(listOf(morning), fakePresenter.presented)

        // Just before start (21:59) -> should present
        now = Instant.parse("2026-01-11T21:59:00Z").toEpochMilli()
        val evening = coordinator.ingest(mapOf("title" to "Evening normal", "priority" to "normal"))
        assertEquals(listOf(morning, evening), fakePresenter.presented)
    }

    @Test
    fun `allows high priority to bypass quiet hours only when bypass is enabled`() = runTest {
        val quietRepo = InMemoryQuietHoursRepository(
            QuietHoursConfig(
                enabled = true,
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 7 * 60,
                allowHighPriorityBypass = false
            )
        )
        val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            quietHoursRepository = quietRepo,
            zoneId = ZoneOffset.UTC,
            clockEpochMs = { now }
        )

        coordinator.ingest(mapOf("title" to "Suppressed high", "priority" to "high"))
        assertEquals(1, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

        quietRepo.save(quietRepo.load().copy(allowHighPriorityBypass = true))
        val bypassed = coordinator.ingest(mapOf("title" to "Urgent high", "priority" to "high"))
        assertEquals(2, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(listOf(bypassed), fakePresenter.presented)
    }

    @Test
    fun `source mute still suppresses high priority alert even when quiet hours bypass is enabled`() = runTest {
        val quietRepo = InMemoryQuietHoursRepository(
            QuietHoursConfig(
                enabled = true,
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 7 * 60,
                allowHighPriorityBypass = true
            )
        )
        db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
        val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = fakePresenter,
            mutedSourceDao = db.mutedSourceDao(),
            quietHoursRepository = quietRepo,
            zoneId = ZoneOffset.UTC,
            clockEpochMs = { now }
        )

        coordinator.ingest(mapOf("title" to "Muted high", "priority" to "high", "source" to "gatus"))
        assertEquals(1, db.alertDao().observeAllNewestFirst().first().size)
        assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
    }

    private class InMemoryQuietHoursRepository(
        initial: QuietHoursConfig = QuietHoursConfig()
    ) : QuietHoursRepository {
        private val state = MutableStateFlow(initial)
        override val config: StateFlow<QuietHoursConfig> = state
        override fun load(): QuietHoursConfig = state.value
        override fun save(config: QuietHoursConfig) {
            state.value = config
        }
    }

    @Test
    fun `persists imageUrl immediately regardless of presenter outcome`() = runTest {
        val dbSnapshotBeforePresent = mutableListOf<AlertEntity>()
        val recordingPresenter = object : NotificationPresenter {
            override fun ensureChannels() {}
            override fun present(alert: AlertEntity) {
                dbSnapshotBeforePresent.addAll(
                    kotlinx.coroutines.runBlocking { db.alertDao().observeAllNewestFirst().first() }
                )
            }
            override fun cancel(alertId: Long) {}
            override fun cancelAll() {}
        }

        val coordinator = AlertIngestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = recordingPresenter,
            clockEpochMs = { 1_700_000_000_000L }
        )

        val saved = coordinator.ingest(
            mapOf(
                "title" to "Front Door",
                "body" to "Motion detected",
                "image" to "  https://cam.example.com/snap.jpg  "
            )
        )

        assertEquals("https://cam.example.com/snap.jpg", saved.imageUrl)
        assertEquals(1, dbSnapshotBeforePresent.size)
        assertEquals("https://cam.example.com/snap.jpg", dbSnapshotBeforePresent[0].imageUrl)
    }

    private class FakeNotificationPresenter : NotificationPresenter {
        val presented = mutableListOf<AlertEntity>()
        override fun ensureChannels() {}
        override fun present(alert: AlertEntity) {
            presented.add(alert)
        }
        override fun cancel(alertId: Long) {}
        override fun cancelAll() {}
    }
}
