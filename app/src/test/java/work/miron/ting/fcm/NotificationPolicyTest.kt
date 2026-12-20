package work.miron.ting.fcm

import android.content.Context
import androidx.core.app.NotificationCompat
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
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class NotificationPolicyTest {
    private lateinit var db: TingDatabase
    private lateinit var quietHours: InMemoryQuietHoursRepository

    private val daytime = Instant.parse("2026-01-10T14:00:00Z").toEpochMilli()
    private val overnight = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        quietHours = InMemoryQuietHoursRepository()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun policy(
        at: Long = daytime,
        insistentUrgent: Boolean = false,
        zone: ZoneId = ZoneOffset.UTC,
    ): NotificationPolicy =
        NotificationPolicy(
            mutedSourceDao = db.mutedSourceDao(),
            quietHoursRepository = quietHours,
            zoneId = zone,
            clockEpochMs = { at },
            insistentUrgentProvider = { insistentUrgent },
        )

    private fun alert(
        priority: String = "high",
        source: String = "gatus",
        at: Long = daytime,
    ): AlertEntity =
        AlertEntity(
            title = "Test",
            body = "body",
            priority = priority,
            source = source,
            url = "",
            receivedAtEpochMs = at,
        )

    @Test
    fun `info alert is stored without posting to the shade`() =
        runTest {
            val decision = policy().evaluate(alert(priority = "info"))

            assertFalse(decision.postsToShade)
            assertEquals("info", decision.suppressReason)
        }

    @Test
    fun `indefinitely muted source suppresses notification`() =
        runTest {
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))

            val decision = policy().evaluate(alert())

            assertFalse(decision.postsToShade)
            assertEquals("muted", decision.suppressReason)
        }

    @Test
    fun `active timed mute suppresses notification`() =
        runTest {
            db.mutedSourceDao().upsert(
                MutedSourceEntity(source = "gatus", mutedUntilEpochMs = daytime + 3_600_000L),
            )

            val decision = policy(at = daytime).evaluate(alert(at = daytime))

            assertFalse(decision.postsToShade)
            assertEquals("muted", decision.suppressReason)
        }

    @Test
    fun `expired timed mute is lazily removed and the alert posts`() =
        runTest {
            db.mutedSourceDao().upsert(
                MutedSourceEntity(source = "gatus", mutedUntilEpochMs = daytime - 1_000L),
            )

            val decision = policy(at = daytime).evaluate(alert(at = daytime))

            assertTrue(decision.postsToShade)
            assertNull(decision.suppressReason)
            assertNull(db.mutedSourceDao().getBySource("gatus"))
        }

    @Test
    fun `unmuted source posts`() =
        runTest {
            val decision = policy().evaluate(alert())

            assertTrue(decision.postsToShade)
            assertNull(decision.suppressReason)
        }

    @Test
    fun `quiet hours suppress high priority when urgent bypass is disabled`() =
        runTest {
            quietHours.save(
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 22 * 60,
                    endMinuteOfDay = 7 * 60,
                    allowUrgentBypass = false,
                ),
            )

            val decision = policy(at = overnight).evaluate(alert(priority = "high", at = overnight))

            assertFalse(decision.postsToShade)
            assertEquals("quietHours", decision.suppressReason)
        }

    @Test
    fun `quiet hours suppress low and normal priority overnight`() =
        runTest {
            quietHours.save(
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 22 * 60,
                    endMinuteOfDay = 7 * 60,
                    allowUrgentBypass = true,
                ),
            )

            val low = policy(at = overnight).evaluate(alert(priority = "low", at = overnight))
            val normal = policy(at = overnight).evaluate(alert(priority = "normal", at = overnight))

            assertFalse(low.postsToShade)
            assertFalse(normal.postsToShade)
        }

    @Test
    fun `urgent bypass posts an urgent alert during quiet hours when enabled`() =
        runTest {
            quietHours.save(
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 22 * 60,
                    endMinuteOfDay = 7 * 60,
                    allowUrgentBypass = true,
                ),
            )

            val decision =
                policy(at = overnight, insistentUrgent = true)
                    .evaluate(alert(priority = "urgent", at = overnight))

            assertTrue(decision.postsToShade)
            assertTrue(decision.insistent)
        }

    @Test
    fun `urgent alert is suppressed during quiet hours when bypass is disabled`() =
        runTest {
            quietHours.save(
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 22 * 60,
                    endMinuteOfDay = 7 * 60,
                    allowUrgentBypass = false,
                ),
            )

            val decision = policy(at = overnight).evaluate(alert(priority = "urgent", at = overnight))

            assertFalse(decision.postsToShade)
            assertEquals("quietHours", decision.suppressReason)
        }

    @Test
    fun `high priority does not bypass quiet hours even when urgent bypass is enabled`() =
        runTest {
            quietHours.save(
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 22 * 60,
                    endMinuteOfDay = 7 * 60,
                    allowUrgentBypass = true,
                ),
            )

            val decision = policy(at = overnight).evaluate(alert(priority = "high", at = overnight))

            assertFalse(decision.postsToShade)
        }

    @Test
    fun `only urgent is insistent and only when the setting is enabled`() =
        runTest {
            val urgentOn = policy(insistentUrgent = true).evaluate(alert(priority = "urgent"))
            val urgentOff = policy(insistentUrgent = false).evaluate(alert(priority = "urgent"))
            val highOn = policy(insistentUrgent = true).evaluate(alert(priority = "high"))
            val normalOn = policy(insistentUrgent = true).evaluate(alert(priority = "normal"))

            assertTrue(urgentOn.postsToShade)
            assertTrue(urgentOn.insistent)
            assertFalse(urgentOff.insistent)
            assertFalse(highOn.insistent)
            assertFalse(normalOn.insistent)
        }

    @Test
    fun `suppressed alerts are never insistent`() =
        runTest {
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))

            val decision = policy(insistentUrgent = true).evaluate(alert(priority = "urgent"))

            assertFalse(decision.postsToShade)
            assertFalse(decision.insistent)
            assertNull(decision.channelId)
            assertNull(decision.compatPriority)
        }

    @Test
    fun `posted decisions include channel and compat priority for each tier`() =
        runTest {
            val low = policy().evaluate(alert(priority = "low"))
            val normal = policy().evaluate(alert(priority = "normal"))
            val high = policy().evaluate(alert(priority = "high"))
            val urgent = policy().evaluate(alert(priority = "urgent"))

            assertEquals(AndroidNotificationPresenter.CHANNEL_LOW, low.channelId)
            assertEquals(NotificationCompat.PRIORITY_LOW, low.compatPriority)
            assertEquals(AndroidNotificationPresenter.CHANNEL_NORMAL, normal.channelId)
            assertEquals(NotificationCompat.PRIORITY_DEFAULT, normal.compatPriority)
            assertEquals(AndroidNotificationPresenter.CHANNEL_HIGH, high.channelId)
            assertEquals(NotificationCompat.PRIORITY_HIGH, high.compatPriority)
            assertEquals(AndroidNotificationPresenter.CHANNEL_URGENT, urgent.channelId)
            assertEquals(NotificationCompat.PRIORITY_MAX, urgent.compatPriority)
        }
}
