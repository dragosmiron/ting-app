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
    fun `initialize subscribes to all persisted topics including default alerts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val topics = mutableListOf("alerts", "proxmox")
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { topics },
                client = client,
            )

        initializer.initialize(sampleConfig)
        assertEquals(
            listOf("alerts", "proxmox", HeartbeatWatchdog.HEARTBEAT_TOPIC),
            client.subscribeCalls,
        )
        assertEquals(TopicSubscriptionState.PENDING, initializer.subscriptionState.value)

        client.completeSubscribe("alerts", success = true)
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.topicSubscriptionStates.value["alerts"])
        assertEquals(TopicSubscriptionState.PENDING, initializer.subscriptionState.value)

        client.completeSubscribe("proxmox", success = true)
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.topicSubscriptionStates.value["proxmox"])
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.subscriptionState.value)
    }

    @Test
    fun `partial failure surfaces as FAILED and retry only retries failed topics`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val topics = mutableListOf("alerts", "proxmox")
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { topics },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe(HeartbeatWatchdog.HEARTBEAT_TOPIC, success = true)
        client.completeSubscribe("alerts", success = true)
        client.completeSubscribe("proxmox", success = false)

        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.topicSubscriptionStates.value["alerts"])
        assertEquals(TopicSubscriptionState.FAILED, initializer.topicSubscriptionStates.value["proxmox"])
        assertEquals(TopicSubscriptionState.FAILED, initializer.subscriptionState.value)

        client.subscribeCalls.clear()
        initializer.retryTopicSubscription()
        assertEquals(listOf("proxmox"), client.subscribeCalls)
        assertEquals(TopicSubscriptionState.PENDING, initializer.subscriptionState.value)

        client.completeSubscribe("proxmox", success = true)
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.topicSubscriptionStates.value["proxmox"])
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.subscriptionState.value)
    }

    @Test
    fun `retryFailedTopicSubscription retries only when overall state is failed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val topics = mutableListOf("alerts")
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { topics },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe(HeartbeatWatchdog.HEARTBEAT_TOPIC, success = true)
        client.completeSubscribe("alerts", success = true)
        client.subscribeCalls.clear()

        initializer.retryFailedTopicSubscription()
        assertTrue(client.subscribeCalls.isEmpty())

        topics.add("proxmox")
        initializer.syncTopics(listOf("alerts", "proxmox"))
        client.completeSubscribe("proxmox", success = false)
        assertEquals(TopicSubscriptionState.FAILED, initializer.subscriptionState.value)
        client.subscribeCalls.clear()

        initializer.retryFailedTopicSubscription()
        assertEquals(listOf("proxmox"), client.subscribeCalls)
    }

    @Test
    fun `subscribeTopic and unsubscribeTopic sync with client and update per-topic status`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val topics = mutableListOf("alerts")
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { topics },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe("alerts", success = true)

        topics.add("backups")
        initializer.subscribeTopic("backups")
        assertTrue(client.subscribeCalls.contains("backups"))
        client.completeSubscribe("backups", success = false)
        assertEquals(TopicSubscriptionState.FAILED, initializer.subscriptionState.value)

        // Removing the failed topic clears overall FAILED status and calls unsubscribeFromTopic
        topics.remove("backups")
        initializer.unsubscribeTopic("backups")
        assertEquals(listOf("backups"), client.unsubscribeCalls)
        assertEquals(
            mapOf("alerts" to TopicSubscriptionState.SUBSCRIBED),
            initializer.topicSubscriptionStates.value,
        )
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.subscriptionState.value)
    }

    @Test
    fun `in-flight subscribe callback for removed topic does not resurrect it`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { listOf("alerts") },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe("alerts", success = true)

        initializer.subscribeTopic("ephemeral")
        initializer.unsubscribeTopic("ephemeral")
        client.completeSubscribe("ephemeral", success = true)

        assertEquals(
            mapOf("alerts" to TopicSubscriptionState.SUBSCRIBED),
            initializer.topicSubscriptionStates.value,
        )
    }

    @Test
    fun `syncTopics unsubscribes removed topics and subscribes added topics`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { listOf("alerts") },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe("alerts", success = true)

        initializer.syncTopics(listOf("proxmox", "backups"))
        assertEquals(listOf("alerts"), client.unsubscribeCalls)
        assertEquals(
            listOf("alerts", HeartbeatWatchdog.HEARTBEAT_TOPIC, "proxmox", "backups"),
            client.subscribeCalls,
        )
        client.completeSubscribe("proxmox", success = true)
        client.completeSubscribe("backups", success = true)

        assertEquals(
            mapOf(
                "proxmox" to TopicSubscriptionState.SUBSCRIBED,
                "backups" to TopicSubscriptionState.SUBSCRIBED,
            ),
            initializer.topicSubscriptionStates.value,
        )
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.subscriptionState.value)
    }

    @Test
    fun `re-calling initialize clears stale topic states`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = FakeTopicSubscriptionClient()
        var topics = listOf("alerts", "old-topic")
        val initializer =
            AndroidFirebaseInitializer(
                context = context,
                topicsProvider = { topics },
                client = client,
            )

        initializer.initialize(sampleConfig)
        client.completeSubscribe("alerts", success = true)
        client.completeSubscribe("old-topic", success = false)
        assertEquals(TopicSubscriptionState.FAILED, initializer.subscriptionState.value)

        topics = listOf("alerts")
        initializer.initialize(sampleConfig)
        client.completeSubscribe("alerts", success = true)

        assertEquals(
            mapOf("alerts" to TopicSubscriptionState.SUBSCRIBED),
            initializer.topicSubscriptionStates.value,
        )
        assertEquals(TopicSubscriptionState.SUBSCRIBED, initializer.subscriptionState.value)
    }

    private class FakeTopicSubscriptionClient : TopicSubscriptionClient {
        var initialized = false
        val subscribeCalls = mutableListOf<String>()
        val unsubscribeCalls = mutableListOf<String>()
        private val pendingSubscribes = mutableMapOf<String, Pair<() -> Unit, (Exception) -> Unit>>()

        override fun isFirebaseInitialized(): Boolean = initialized

        override fun initializeApp(config: FirebaseConfig) {
            initialized = true
        }

        override fun deleteApps() {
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
            unsubscribeCalls.add(topic)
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
