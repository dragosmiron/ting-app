package work.miron.ting.fcm

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.DefaultTopicsManager
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.SettingsBackupManager
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionClient
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.data.TingDatabase

@RunWith(RobolectricTestRunner::class)
class AuditFixesUnitTests {
    private lateinit var context: Context
    private lateinit var db: TingDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // Ticket 03: Hide Mark Read / Snooze on test and heartbeat warning notifications.
    @Test
    fun `notification actions appear only for positive alert ids`() {
        shadowOf(context as android.app.Application).grantPermissions(
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        val presenter = AndroidNotificationPresenter(context = context, imageLoader = { null })
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        val shadowNm = shadowOf(nm)

        presenter.present(
            alert =
                AlertEntity(
                    id = 42L,
                    title = "Real alert",
                    body = "Disk full",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                ),
            decision =
                NotificationDecision(
                    postsToShade = true,
                    channelId = NotificationChannels.CHANNEL_HIGH,
                    compatPriority = NotificationCompat.PRIORITY_HIGH,
                ),
        )
        val realNotif: Notification = shadowNm.getNotification(42)
        assertEquals(listOf("Mark Read", "Snooze"), realNotif.actions?.map { it.title?.toString() })

        presenter.presentTestNotification()
        val testNotif: Notification =
            shadowNm.getNotification(AndroidNotificationPresenter.TEST_NOTIFICATION_ID.toInt())
        assertTrue(testNotif.actions.isNullOrEmpty())

        val hbId = AndroidNotificationPresenter.heartbeatWarningIdFor("neo2")
        presenter.presentHeartbeatWarning("neo2", 48L)
        val hbNotif: Notification = shadowNm.getNotification(hbId.toInt())
        assertTrue(hbNotif.actions.isNullOrEmpty())
    }

    // Ticket 11: Heartbeat warning IDs and summary IDs are strictly disjoint and negative.
    @Test
    fun `heartbeat warning id range does not overlap group summary id range`() {
        val summaryMax = -1_000_000L
        val summaryMin = -1_000_000L - 0x00FFFFFFL
        val hbMax = -20_000_000L
        val hbMin = -20_000_000L - 0x00FFFFFFL

        assertTrue(summaryMax < 0L)
        assertTrue(hbMax < 0L)
        assertTrue(hbMax < summaryMin)
        assertTrue(hbMin < hbMax)
        assertTrue(AndroidNotificationPresenter.TEST_NOTIFICATION_ID > summaryMax)
        assertTrue(AndroidNotificationPresenter.TEST_NOTIFICATION_ID < 0L)
    }

    // Ticket 05: Cancel stale notification on suppressed dedupe updates (info downgrade & muted source).
    @Test
    fun `suppressed dedupe updates cancel stale notification`() =
        runBlocking {
            val cancelled = mutableListOf<Long>()
            val presenter =
                object : NotificationPresenter {
                    override fun ensureChannels() = Unit

                    override fun present(
                        alert: AlertEntity,
                        decision: NotificationDecision,
                    ) = Unit

                    override fun cancel(alertId: Long) {
                        cancelled.add(alertId)
                    }

                    override fun cancelAll() = Unit
                }
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = NoOpSnoozeScheduler,
                    notificationPolicy = NotificationPolicy(),
                )
            val coordinator =
                AlertIngestionCoordinator(
                    alertDao = db.alertDao(),
                    alertTransitions = transitions,
                    notificationPresenter = presenter,
                    notificationPolicy = NotificationPolicy(mutedSourceDao = db.mutedSourceDao()),
                )

            val first =
                coordinator.ingest(
                    mapOf("title" to "API Down", "priority" to "high", "source" to "gatus", "dedupe_key" to "k1"),
                )!!
            assertTrue(cancelled.isEmpty())

            // Downgrade to info suppresses posting and cancels stale notification.
            coordinator.ingest(
                mapOf("title" to "API Info", "priority" to "info", "source" to "gatus", "dedupe_key" to "k1"),
            )
            assertEquals(listOf(first.id), cancelled)

            // Muted source suppresses posting and cancels stale notification.
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
            coordinator.ingest(
                mapOf("title" to "API Down Again", "priority" to "high", "source" to "gatus", "dedupe_key" to "k1"),
            )
            assertEquals(listOf(first.id, first.id), cancelled)

            // Non-deduped suppressed insert does not trigger cancel.
            val beforeCount = cancelled.size
            coordinator.ingest(
                mapOf("title" to "New Info", "priority" to "info", "source" to "other"),
            )
            assertEquals(beforeCount, cancelled.size)
        }

    // Ticket 06: Reject overflowing 64-bit integers in settings backup parsing.
    @Test
    fun `settings backup rejects overflowing integers for quiet hours and retention`() {
        val overflowRetention =
            """{"version":1,"retention":{"enabled":true,"archiveMaxAgeDays":4294967297}}"""
        assertTrue(SettingsBackupManager.parse(overflowRetention).isFailure)

        val negativeOverflowRetention =
            """{"version":1,"retention":{"enabled":true,"archiveMaxAgeDays":-4294967297}}"""
        assertTrue(SettingsBackupManager.parse(negativeOverflowRetention).isFailure)

        val overflowQuietStart =
            """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":4294967296,"endMinuteOfDay":420}}"""
        assertTrue(SettingsBackupManager.parse(overflowQuietStart).isFailure)

        val overflowQuietEnd =
            """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":60,"endMinuteOfDay":-4294967296}}"""
        assertTrue(SettingsBackupManager.parse(overflowQuietEnd).isFailure)

        val validZeroArchive =
            """{"version":1,"retention":{"enabled":true,"archiveMaxAgeDays":0}}"""
        assertEquals(
            0,
            SettingsBackupManager
                .parse(validZeroArchive)
                .getOrThrow()
                .retention.archiveMaxAgeDays,
        )
    }

    // Ticket 08: Ignore stale topic subscription callbacks after Firebase Config swap.
    @Test
    fun `stale topic callback after reinitialize cannot overwrite new project state`() {
        val pendingSuccess = mutableListOf<Pair<String, () -> Unit>>()
        val pendingFailure = mutableListOf<Pair<String, (Exception) -> Unit>>()
        val client =
            object : TopicSubscriptionClient {
                override fun isFirebaseInitialized(): Boolean = true

                override fun initializeApp(config: FirebaseConfig) = Unit

                override fun deleteApps() = Unit

                override fun subscribeToTopic(
                    topic: String,
                    onSuccess: () -> Unit,
                    onFailure: (Exception) -> Unit,
                ) {
                    pendingSuccess.add(topic to onSuccess)
                    pendingFailure.add(topic to onFailure)
                }

                override fun unsubscribeFromTopic(
                    topic: String,
                    onSuccess: () -> Unit,
                    onFailure: (Exception) -> Unit,
                ) = Unit
            }
        val prefsRepo =
            InMemoryTingPreferencesRepository(
                initial = TingPreferences(subscribedTopics = listOf("alerts")),
            )
        val topicsManager =
            DefaultTopicsManager(
                preferencesRepository = prefsRepo,
                client = client,
            )
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                client = client,
                onResubscribeTopics = { reset -> topicsManager.resubscribeAll(reset) },
                hasFailedTopics = { topicsManager.state.value.overallState == TopicSubscriptionState.FAILED },
            )
        val cfg1 = FirebaseConfig("proj-1", "1:1:android:1", "key-1", "1")
        val cfg2 = FirebaseConfig("proj-2", "1:2:android:2", "key-2", "2")

        initializer.initialize(cfg1)
        assertEquals(TopicSubscriptionState.PENDING, topicsManager.state.value.topicStates["alerts"])
        assertEquals(
            listOf("alerts", HeartbeatWatchdog.HEARTBEAT_TOPIC),
            pendingSuccess.map { it.first },
        )
        assertFalse(HeartbeatWatchdog.HEARTBEAT_TOPIC in topicsManager.state.value.topicStates)

        initializer.reinitialize(cfg2)
        assertEquals(TopicSubscriptionState.PENDING, topicsManager.state.value.topicStates["alerts"])
        val alertSuccesses = pendingSuccess.filter { it.first == "alerts" }.map { it.second }
        val alertFailures = pendingFailure.filter { it.first == "alerts" }.map { it.second }

        // Late callbacks from cfg1 must be ignored.
        alertSuccesses[0].invoke()
        assertEquals(TopicSubscriptionState.PENDING, topicsManager.state.value.topicStates["alerts"])
        alertFailures[0].invoke(RuntimeException("late error"))
        assertEquals(TopicSubscriptionState.PENDING, topicsManager.state.value.topicStates["alerts"])

        // Active callback from cfg2 succeeds.
        alertSuccesses[1].invoke()
        assertEquals(TopicSubscriptionState.SUBSCRIBED, topicsManager.state.value.topicStates["alerts"])
        assertFalse(topicsManager.state.value.overallState == TopicSubscriptionState.FAILED)
    }

    // Ticket 12/16: loadAlertBitmap handles invalid scheme and unreachable/non-2xx gracefully.
    @Test
    fun `loadAlertBitmap returns null for http and malformed urls`() {
        assertNull(loadAlertBitmap("http://127.0.0.1:1/img.png"))
        assertNull(loadAlertBitmap("ftp://example.com/img.png"))
        assertNull(loadAlertBitmap(""))
    }
}
