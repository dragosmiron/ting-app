package work.miron.ting.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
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

    private class FakeTopicSubscriptionClient : TopicSubscriptionClient {
        var initialized = false
        var deleteCalls = 0
        val subscribeCalls = mutableListOf<String>()
        private val pendingSubscribes = mutableMapOf<String, Pair<() -> Unit, (Exception) -> Unit>>()

        override fun isFirebaseInitialized(): Boolean = initialized

        override fun initializeApp(config: FirebaseConfig) {
            initialized = true
        }

        override fun deleteApps() {
            deleteCalls++
            initialized = false
        }

        override fun subscribeToTopic(
            topic: String,
            onSuccess: () -> Unit,
            onFailure: (Exception) -> Unit,
        ) {
            subscribeCalls.add(topic)
            pendingSubscribes[topic] = onSuccess to onFailure
        }

        override fun unsubscribeFromTopic(
            topic: String,
            onSuccess: () -> Unit,
            onFailure: (Exception) -> Unit,
        ) {
            onSuccess()
        }

        fun completeSubscribe(
            topic: String,
            success: Boolean,
        ) {
            val callbacks = pendingSubscribes.remove(topic) ?: return
            if (success) {
                callbacks.first()
            } else {
                callbacks.second(RuntimeException("network error"))
            }
        }
    }
}
