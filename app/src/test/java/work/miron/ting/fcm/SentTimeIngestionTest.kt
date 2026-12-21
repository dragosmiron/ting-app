package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.TingDatabase

@RunWith(RobolectricTestRunner::class)
class SentTimeIngestionTest {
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
    fun `stores sent instant from FCM metadata and ignores non-positive values`() =
        runTest {
            val clock = 1_700_000_100_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val withSent =
                coordinator.ingest(
                    data = mapOf("title" to "From FCM"),
                    from = "/topics/alerts",
                    fcmSentAtEpochMs = 1_700_000_000_000L,
                )!!
            val withZero =
                coordinator.ingest(
                    data = mapOf("title" to "Zero sent"),
                    fcmSentAtEpochMs = 0L,
                )!!
            val withNegative =
                coordinator.ingest(
                    data = mapOf("title" to "Negative sent"),
                    fcmSentAtEpochMs = -42L,
                )!!
            val withAbsent =
                coordinator.ingest(
                    data = mapOf("title" to "Absent sent"),
                )!!

            assertEquals(1_700_000_000_000L, withSent.sentAtEpochMs)
            assertEquals(clock, withSent.receivedAtEpochMs)
            assertNull(withZero.sentAtEpochMs)
            assertNull(withNegative.sentAtEpochMs)
            assertNull(withAbsent.sentAtEpochMs)
        }

    @Test
    fun `timestamp payload overrides FCM metadata in epoch seconds epoch millis and ISO-8601`() =
        runTest {
            val clock = 1_770_000_000_000L
            val fcmSent = 1_769_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val fromSeconds =
                coordinator.ingest(
                    data = mapOf("title" to "Seconds", "timestamp" to "1767225600"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val fromMillis =
                coordinator.ingest(
                    data = mapOf("title" to "Millis", "timestamp" to "1767225600123"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val fromIso =
                coordinator.ingest(
                    data = mapOf("title" to "ISO", "timestamp" to "2026-01-01T00:00:00Z"),
                    fcmSentAtEpochMs = fcmSent,
                )!!

            assertEquals(1_767_225_600_000L, fromSeconds.sentAtEpochMs)
            assertEquals(1_767_225_600_123L, fromMillis.sentAtEpochMs)
            assertEquals(1_767_225_600_000L, fromIso.sentAtEpochMs)
            assertEquals(clock, fromSeconds.receivedAtEpochMs)
            assertEquals(clock, fromMillis.receivedAtEpochMs)
            assertEquals(clock, fromIso.receivedAtEpochMs)
        }

    @Test
    fun `malformed timestamp falls back to FCM metadata rather than device clock`() =
        runTest {
            val clock = 1_770_000_000_000L
            val fcmSent = 1_769_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val withMetadata =
                coordinator.ingest(
                    data = mapOf("title" to "Bad ts with fcm", "timestamp" to "not-a-timestamp"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val withoutMetadata =
                coordinator.ingest(
                    data = mapOf("title" to "Bad ts no fcm", "timestamp" to "not-a-timestamp"),
                    fcmSentAtEpochMs = null,
                )!!

            assertEquals(fcmSent, withMetadata.sentAtEpochMs)
            assertEquals(clock, withMetadata.receivedAtEpochMs)
            assertNull(withoutMetadata.sentAtEpochMs)
            assertEquals(clock, withoutMetadata.receivedAtEpochMs)

            val zeroTs =
                coordinator.ingest(
                    data = mapOf("title" to "Zero ts", "timestamp" to "0"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val negativeTs =
                coordinator.ingest(
                    data = mapOf("title" to "Negative ts", "timestamp" to "-5"),
                    fcmSentAtEpochMs = null,
                )!!
            assertEquals(fcmSent, zeroTs.sentAtEpochMs)
            assertNull(negativeTs.sentAtEpochMs)
        }

    @Test
    fun `receivedAtEpochMs is always device clock regardless of payload fields`() =
        runTest {
            val clock = 1_770_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val saved =
                coordinator.ingest(
                    data =
                        mapOf(
                            "title" to "Spoofed fields",
                            "timestamp" to "1700000000",
                            "received_at" to "1600000000000",
                            "receivedAtEpochMs" to "1600000000000",
                            "sent_at" to "1500000000000",
                        ),
                    fcmSentAtEpochMs = 1_700_000_005_000L,
                )!!

            assertEquals(clock, saved.receivedAtEpochMs)
            assertEquals(1_700_000_000_000L, saved.sentAtEpochMs)
        }
}
