package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.TingDatabase

@RunWith(RobolectricTestRunner::class)
class TopicIngestionTest {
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
    fun `stores topic from FCM sender and updates it on dedupe, clear leaves it`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                AlertIngestionCoordinator(
                    alertDao = db.alertDao(),
                    alertTransitions = transitionsCoordinator(db, fakePresenter, NoOpSnoozeScheduler, now),
                    notificationPresenter = fakePresenter,
                    notificationPolicy = NotificationPolicy(clockEpochMs = { now }),
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf("title" to "First", "dedupe_key" to "topic-key"),
                    from = "/topics/alerts",
                )!!
            assertEquals("alerts", initial.topic)

            now += 1_000L
            val updated =
                coordinator.ingest(
                    mapOf("title" to "Second", "dedupe_key" to "topic-key"),
                    from = "/topics/test",
                )!!
            assertEquals("test", updated.topic)

            now += 1_000L
            val cleared =
                coordinator.ingest(
                    mapOf("dedupe_key" to "topic-key", "clear" to "true"),
                    from = "/topics/other",
                )!!
            assertEquals("test", cleared.topic)
            assertTrue(cleared.isResolved)
        }

    @Test
    fun `ignores non-topic FCM sender`() =
        runTest {
            val coordinator =
                AlertIngestionCoordinator(
                    alertDao = db.alertDao(),
                    alertTransitions =
                        transitionsCoordinator(db, fakePresenter, NoOpSnoozeScheduler, 1_700_000_000_000L),
                    notificationPresenter = fakePresenter,
                    notificationPolicy = NotificationPolicy(clockEpochMs = { 1_700_000_000_000L }),
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val saved =
                coordinator.ingest(
                    mapOf("title" to "Direct"),
                    from = "1234567890",
                )!!

            assertEquals("", saved.topic)
        }
}
