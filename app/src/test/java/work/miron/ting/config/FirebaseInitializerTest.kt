package work.miron.ting.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.fcm.HeartbeatWatchdog

@RunWith(RobolectricTestRunner::class)
class FirebaseInitializerTest {
    private val sampleConfig =
        FirebaseConfig(
            projectId = "proj-1",
            applicationId = "1:123:android:abc",
            apiKey = "key",
            gcmSenderId = "123",
        )

    @Test
    fun `initialize initializes firebase app resets topics and subscribes heartbeat`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val resubscribeCalls = mutableListOf<Boolean>()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                client = client,
                onResubscribeTopics = { reset -> resubscribeCalls.add(reset) },
                hasFailedTopics = { false },
            )

        initializer.initialize(sampleConfig)

        assertTrue(client.initialized)
        assertEquals(listOf(true), resubscribeCalls)
        assertEquals(listOf(HeartbeatWatchdog.HEARTBEAT_TOPIC), client.subscribeCalls)
    }

    @Test
    fun `reinitialize deletes existing apps and re-initializes with reset`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val resubscribeCalls = mutableListOf<Boolean>()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                client = client,
                onResubscribeTopics = { reset -> resubscribeCalls.add(reset) },
                hasFailedTopics = { false },
            )

        initializer.initialize(sampleConfig)
        initializer.reinitialize(sampleConfig.copy(projectId = "proj-2"))

        assertEquals(1, client.deleteCalls)
        assertEquals(listOf(true, true), resubscribeCalls)
        assertEquals(
            listOf(HeartbeatWatchdog.HEARTBEAT_TOPIC, HeartbeatWatchdog.HEARTBEAT_TOPIC),
            client.subscribeCalls,
        )
    }

    @Test
    fun `retryTopicSubscription skips when uninitialized and retries heartbeat until subscribed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val resubscribeCalls = mutableListOf<Boolean>()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                client = client,
                onResubscribeTopics = { reset -> resubscribeCalls.add(reset) },
                hasFailedTopics = { false },
            )

        initializer.retryTopicSubscription()
        assertTrue(resubscribeCalls.isEmpty())
        assertTrue(client.subscribeCalls.isEmpty())

        initializer.initialize(sampleConfig)
        resubscribeCalls.clear()
        client.subscribeCalls.clear()

        // Heartbeat hasn't succeeded yet, so retry attempts heartbeat again.
        initializer.retryTopicSubscription()
        assertEquals(listOf(false), resubscribeCalls)
        assertEquals(listOf(HeartbeatWatchdog.HEARTBEAT_TOPIC), client.subscribeCalls)

        // Once heartbeat succeeds, retry does not re-subscribe to it.
        client.completeSubscribe(HeartbeatWatchdog.HEARTBEAT_TOPIC, success = true)
        resubscribeCalls.clear()
        client.subscribeCalls.clear()

        initializer.retryTopicSubscription()
        assertEquals(listOf(false), resubscribeCalls)
        assertTrue(client.subscribeCalls.isEmpty())
    }

    @Test
    fun `retryFailedTopicSubscription delegates only when hasFailedTopics is true`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        var failed = false
        val resubscribeCalls = mutableListOf<Boolean>()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                client = client,
                onResubscribeTopics = { reset -> resubscribeCalls.add(reset) },
                hasFailedTopics = { failed },
            )

        initializer.initialize(sampleConfig)
        resubscribeCalls.clear()

        initializer.retryFailedTopicSubscription()
        assertTrue(resubscribeCalls.isEmpty())

        failed = true
        initializer.retryFailedTopicSubscription()
        assertEquals(listOf(false), resubscribeCalls)
    }

    @Test
    fun `stale topic callback after reinitialize cannot overwrite new project state`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
}
