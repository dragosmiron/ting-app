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
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class UrgentPriorityIngestionTest {
    private lateinit var db: TingDatabase
    private lateinit var fakePresenter: FakeNotificationPresenter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        fakePresenter = FakeNotificationPresenter()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `parses urgent priority`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 999L },
                )

            val saved = coordinator.ingest(mapOf("title" to "Critical", "priority" to "urgent"))

            assertEquals("urgent", saved!!.priority)
            assertEquals("urgent", saved.alertPriority.wireValue)
            assertEquals(listOf(saved), fakePresenter.presented)
        }

    @Test
    fun `allows urgent priority to bypass quiet hours only when bypass is enabled`() =
        runTest {
            val quietRepo =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowHighPriorityBypass = false,
                    ),
                )
            val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    quietHoursRepository = quietRepo,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "Suppressed urgent", "priority" to "urgent"))
            assertEquals(
                1,
                db
                    .alertDao()
                    .observeAllNewestFirst()
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

            quietRepo.save(quietRepo.load().copy(allowHighPriorityBypass = true))
            val bypassed = coordinator.ingest(mapOf("title" to "Bypassed urgent", "priority" to "urgent"))
            assertEquals(
                2,
                db
                    .alertDao()
                    .observeAllNewestFirst()
                    .first()
                    .size,
            )
            assertEquals(listOf(bypassed), fakePresenter.presented)
        }

    private fun ingestionCoordinator(
        alertDao: AlertDao,
        notificationPresenter: NotificationPresenter,
        quietHoursRepository: QuietHoursRepository? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        clockEpochMs: () -> Long = { System.currentTimeMillis() },
    ): AlertIngestionCoordinator {
        val transitions =
            AlertTransitionsCoordinator(
                alertDao = alertDao,
                notificationPresenter = notificationPresenter,
                snoozeScheduler = NoOpSnoozeScheduler,
                clockEpochMs = clockEpochMs,
                zoneId = zoneId,
            )
        return AlertIngestionCoordinator(
            alertDao = alertDao,
            alertTransitions = transitions,
            notificationPresenter = notificationPresenter,
            quietHoursRepository = quietHoursRepository,
            zoneId = zoneId,
            clockEpochMs = clockEpochMs,
        )
    }
}
