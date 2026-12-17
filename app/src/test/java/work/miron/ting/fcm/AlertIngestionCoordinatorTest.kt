package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.TingDatabase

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
