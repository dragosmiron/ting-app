package work.miron.ting.fcm

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class NotificationActionReceiverTest {
    private lateinit var app: Application
    private lateinit var db: TingDatabase
    private lateinit var scheduler: RecordingSnoozeScheduler
    private lateinit var presenter: AndroidNotificationPresenter
    private lateinit var transitions: AlertTransitionsCoordinator
    private lateinit var coordinator: SnoozeCoordinator

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        db =
            Room
                .inMemoryDatabaseBuilder(app, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        scheduler = RecordingSnoozeScheduler()
        presenter = AndroidNotificationPresenter(app)
        transitions =
            AlertTransitionsCoordinator(
                alertDao = db.alertDao(),
                notificationPresenter = presenter,
                snoozeScheduler = scheduler,
                clockEpochMs = { 1_000_000L },
                zoneId = ZoneOffset.UTC,
            )
        coordinator =
            SnoozeCoordinator(
                alertDao = db.alertDao(),
                notificationPresenter = presenter,
                snoozeScheduler = scheduler,
                clockEpochMs = { 1_000_000L },
                zoneId = ZoneOffset.UTC,
            )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `mark read action marks alert read in Room, dismisses notification, and cancels snooze without opening app`() =
        runTest {
            val alertId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "Disk Full",
                        body = "/var/log at 99%",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 500_000L,
                        isRead = false,
                    ),
                )
            val alert = db.alertDao().getById(alertId)!!
            presenter.present(alert)

            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val shadowManager = Shadows.shadowOf(manager)
            assertNotNull(shadowManager.getNotification(alertId.toInt()))

            NotificationActionReceiver.handleAction(
                alertTransitions = transitions,
                snoozeCoordinator = coordinator,
                action = NotificationActionReceiver.ACTION_MARK_READ,
                alertId = alertId,
            )

            val updated = db.alertDao().getById(alertId)!!
            assertTrue(updated.isRead)
            assertNull(updated.snoozedUntilEpochMs)
            assertNull(shadowManager.getNotification(alertId.toInt()))
            assertNull(
                shadowManager.getNotification(
                    AndroidNotificationPresenter.summaryIdFor(
                        AndroidNotificationPresenter.groupKeyFor("gatus"),
                    ),
                ),
            )
            assertEquals(listOf(alertId), scheduler.cancelledIds)
            assertNull(Shadows.shadowOf(app).nextStartedActivity)
        }

    @Test
    fun `snooze action schedules snooze in Room and dismisses notification without opening app`() =
        runTest {
            val alertId =
                db.alertDao().insert(
                    AlertEntity(
                        title = "High CPU",
                        body = "Load 12.4",
                        priority = "normal",
                        source = "cron",
                        url = "",
                        receivedAtEpochMs = 500_000L,
                        isRead = false,
                    ),
                )
            val alert = db.alertDao().getById(alertId)!!
            presenter.present(alert)

            val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val shadowManager = Shadows.shadowOf(manager)
            assertNotNull(shadowManager.getNotification(alertId.toInt()))

            NotificationActionReceiver.handleAction(
                alertTransitions = transitions,
                snoozeCoordinator = coordinator,
                action = NotificationActionReceiver.ACTION_SNOOZE,
                alertId = alertId,
            )

            val expectedUntil =
                NotificationActionReceiver.DEFAULT_SNOOZE_PRESET.computeUntilEpochMs(
                    nowEpochMs = 1_000_000L,
                    zoneId = ZoneOffset.UTC,
                )
            val updated = db.alertDao().getById(alertId)!!
            assertEquals(expectedUntil, updated.snoozedUntilEpochMs)
            assertNull(shadowManager.getNotification(alertId.toInt()))
            assertEquals(listOf(alertId to expectedUntil), scheduler.scheduled)
            assertNull(Shadows.shadowOf(app).nextStartedActivity)
        }

    @Test
    fun `receiver ignores missing alertId or unknown action`() {
        val receiver = NotificationActionReceiver()
        receiver.onReceive(
            app,
            Intent(NotificationActionReceiver.ACTION_MARK_READ),
        )
        receiver.onReceive(
            app,
            Intent("work.miron.ting.UNKNOWN").apply {
                putExtra(NotificationActionReceiver.EXTRA_ALERT_ID, 1L)
            },
        )
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    private class RecordingSnoozeScheduler : SnoozeScheduler {
        val scheduled = mutableListOf<Pair<Long, Long>>()
        val cancelledIds = mutableListOf<Long>()

        override fun schedule(
            alertId: Long,
            triggerAtEpochMs: Long,
        ) {
            scheduled += alertId to triggerAtEpochMs
        }

        override fun cancel(alertId: Long) {
            cancelledIds += alertId
        }
    }
}
